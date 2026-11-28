use std::sync::Arc;
use std::time::Duration;

use base64::{Engine as _, engine::general_purpose::STANDARD as BASE64};
use reqwest::{Client, multipart};
use serde::{Deserialize, Serialize};
use tracing::info;

use crate::config::Config;
use crate::watsonx::auth::{AuthError, TokenManager};

// ── Public entry point ───────────────────────────────────────────────────────

/// Full pipeline: PDF bytes → Orchestrate Orquestador → extracted result.
pub async fn analyze_pdf(
    pdf_bytes: Vec<u8>,
    config:    Arc<Config>,
    tokens:    Arc<TokenManager>,
    client:    Client,
) -> Result<AnalysisResult, ExtractionError> {
    let bearer = tokens.bearer_token().await?;
    info!("Sending PDF to Orchestrate ({} bytes)", pdf_bytes.len());
    call_orchestrate(&pdf_bytes, &bearer, &config, &client).await
}

// ── Orchestrate Runs API flow ─────────────────────────────────────────────────
//
// The ADK uses three endpoints (not /v1/chat):
//   1. POST /upload-to-s3   — upload the PDF, get a file URL back
//   2. POST /runs           — create a run with the agent + file attachment
//   3. GET  /runs/{id}      — poll until status == "completed" | "failed"
//   4. GET  /threads/{id}/messages — fetch the assistant reply
//
async fn call_orchestrate(
    pdf_bytes: &[u8],
    bearer:    &str,
    config:    &Config,
    client:    &Client,
) -> Result<AnalysisResult, ExtractionError> {

    let base = config.orchestrate_api_base();

    // ── Step 1: Upload the PDF to S3 storage ─────────────────────────────────
    let file_urls = upload_pdf(pdf_bytes, bearer, &base, client).await?;

    // ── Step 2: Create a run ──────────────────────────────────────────────────
    let prompt = "Trabaja con el PDF adjunto. \
Analiza el documento médico y devuelve ÚNICAMENTE un objeto JSON válido con esta estructura exacta, \
sin explicaciones ni texto adicional:\n\
{\n\
  \"medicines\": [\n\
    { \"name\": string, \"dose\": string|null, \"frequency\": string|null, \
\"duration\": string|null, \"route\": string|null }\n\
  ],\n\
  \"treatments\": [\n\
    { \"name\": string, \"area\": string|null, \"sessions\": string|null, \
\"notes\": string|null }\n\
  ]\n\
}";

    let context_data = serde_json::json!([
        {
            "id": uuid::Uuid::new_v4().to_string(),
            "response_type": "text",
            "text": prompt
        },
        {
            "id": uuid::Uuid::new_v4().to_string(),
            "files": file_urls,
            "response_type": "file_download"
        }
    ]);

    let run_body = serde_json::json!({
        "agent_id": config.orchestrate_agent_id,
        "message": {
            "role": "user",
            "content": prompt
        },
        "context": {
            "data": context_data,
            "source": "TOOL"
        },
        "additional_properties": {},
        "capture_logs": false
    });

    #[derive(Deserialize)]
    struct RunResponse {
        thread_id: String,
        run_id:    String,
    }

    let run_resp = client
        .post(format!("{}/runs", base))
        .bearer_auth(bearer)
        .json(&run_body)
        .send()
        .await
        .map_err(|e| ExtractionError::OrchestrateRequest(e.to_string()))?;

    if !run_resp.status().is_success() {
        let status = run_resp.status().as_u16();
        let body   = run_resp.text().await.unwrap_or_default();
        return Err(ExtractionError::OrchestrateApi { status, body });
    }

    let run: RunResponse = run_resp
        .json()
        .await
        .map_err(|e| ExtractionError::Parse(e.to_string()))?;

    info!("Run created: {} (thread: {})", run.run_id, run.thread_id);

    // ── Step 3: Poll until the run completes ──────────────────────────────────
    poll_run_completion(&run.run_id, bearer, &base, client).await?;

    // ── Step 4: Fetch the last assistant message ──────────────────────────────
    let raw = fetch_last_assistant_message(&run.thread_id, bearer, &base, client).await?;

    // Strip markdown fences if the agent wraps output in ```json ... ```
    let clean = raw
        .trim()
        .trim_start_matches("```json")
        .trim_start_matches("```")
        .trim_end_matches("```")
        .trim();

    // Try to parse as structured JSON first.
    if let Ok(result) = serde_json::from_str::<AnalysisResult>(clean) {
        return Ok(result);
    }

    // Best-effort fallback: extract from free-form Spanish text.
    Ok(extract_from_text(clean))
}

// ── Step 1 helper: upload PDF ─────────────────────────────────────────────────

async fn upload_pdf(
    pdf_bytes: &[u8],
    bearer:    &str,
    base:      &str,
    client:    &Client,
) -> Result<serde_json::Value, ExtractionError> {

    let pdf_b64 = BASE64.encode(pdf_bytes);
    // Reconstruct raw bytes from base64 for the multipart upload
    let raw = base64::engine::general_purpose::STANDARD
        .decode(&pdf_b64)
        .map_err(|e| ExtractionError::OrchestrateRequest(e.to_string()))?;

    use uuid::Uuid;
    let file_id   = Uuid::new_v4().to_string();
    let file_name = "document.pdf".to_string();

    let file_metadata = serde_json::json!([{
        "fileName":     file_name,
        "invalid":      false,
        "id":           file_id,
        "statusCode":   200,
        "uploadStatus": "uploading",
        "url":          ""
    }]);

    let part = multipart::Part::bytes(raw)
        .file_name("document.pdf")
        .mime_str("application/pdf")
        .map_err(|e| ExtractionError::OrchestrateRequest(e.to_string()))?;

    let form = multipart::Form::new()
        .text("text", "")
        .text("fileMetaData", file_metadata.to_string())
        .part("files", part);

    let upload_resp = client
        .post(format!("{}/upload-to-s3", base))
        .bearer_auth(bearer)
        .multipart(form)
        .send()
        .await
        .map_err(|e| ExtractionError::OrchestrateRequest(e.to_string()))?;

    if !upload_resp.status().is_success() {
        let status = upload_resp.status().as_u16();
        let body   = upload_resp.text().await.unwrap_or_default();
        return Err(ExtractionError::OrchestrateApi { status, body });
    }

    let file_urls: serde_json::Value = upload_resp
        .json()
        .await
        .map_err(|e| ExtractionError::Parse(e.to_string()))?;

    info!("PDF uploaded to S3 successfully");
    // Return the raw list from S3; the caller wraps it in the context.data entry.
    if file_urls.is_array() {
        Ok(file_urls)
    } else {
        Ok(serde_json::json!([file_urls]))
    }
}

// ── Step 3 helper: poll run status ───────────────────────────────────────────

async fn poll_run_completion(
    run_id: &str,
    bearer: &str,
    base:   &str,
    client: &Client,
) -> Result<(), ExtractionError> {

    for attempt in 0..60u32 {
        tokio::time::sleep(Duration::from_secs(3)).await;

        let resp = client
            .get(format!("{}/runs/{}", base, run_id))
            .bearer_auth(bearer)
            .send()
            .await
            .map_err(|e| ExtractionError::OrchestrateRequest(e.to_string()))?;

        if !resp.status().is_success() {
            let status = resp.status().as_u16();
            let body   = resp.text().await.unwrap_or_default();
            return Err(ExtractionError::OrchestrateApi { status, body });
        }

        #[derive(Deserialize)]
        struct RunStatus { status: String }

        let run_status: RunStatus = resp
            .json()
            .await
            .map_err(|e| ExtractionError::Parse(e.to_string()))?;

        let s = run_status.status.to_lowercase();
        info!("Run poll attempt {}: status = {}", attempt + 1, s);

        if s == "completed" {
            return Ok(());
        } else if s == "failed" || s == "cancelled" {
            return Err(ExtractionError::OrchestrateApi {
                status: 500,
                body:   format!("Run ended with status: {}", s),
            });
        }
    }

    Err(ExtractionError::OrchestrateRequest(
        "Run did not complete within 180 seconds".to_string(),
    ))
}

// ── Step 4 helper: fetch last assistant message ───────────────────────────────

async fn fetch_last_assistant_message(
    thread_id: &str,
    bearer:    &str,
    base:      &str,
    client:    &Client,
) -> Result<String, ExtractionError> {

    let resp = client
        .get(format!("{}/threads/{}/messages", base, thread_id))
        .bearer_auth(bearer)
        .send()
        .await
        .map_err(|e| ExtractionError::OrchestrateRequest(e.to_string()))?;

    if !resp.status().is_success() {
        let status = resp.status().as_u16();
        let body   = resp.text().await.unwrap_or_default();
        return Err(ExtractionError::OrchestrateApi { status, body });
    }

    let messages: serde_json::Value = resp
        .json()
        .await
        .map_err(|e| ExtractionError::Parse(e.to_string()))?;

    // Messages may be a JSON array or {"data": [...]}
    let list = if let Some(arr) = messages.as_array() {
        arr.clone()
    } else if let Some(arr) = messages.get("data").and_then(|d| d.as_array()) {
        arr.clone()
    } else {
        return Err(ExtractionError::EmptyAgentResponse);
    };

    // Walk in reverse to find the last assistant message
    for msg in list.iter().rev() {
        if msg.get("role").and_then(|r| r.as_str()) == Some("assistant") {
            let content = msg.get("content");
            // Content can be a plain string or an array of objects
            if let Some(text) = content.and_then(|c| c.as_str()) {
                return Ok(text.to_string());
            }
            if let Some(arr) = content.and_then(|c| c.as_array()) {
                let parts: Vec<&str> = arr.iter().filter_map(|item| {
                    item.get("text").and_then(|t| t.as_str())
                }).collect();
                if !parts.is_empty() {
                    return Ok(parts.join("\n"));
                }
            }
        }
    }

    Err(ExtractionError::EmptyAgentResponse)
}

// ── Free-text fallback ───────────────────────────────────────────────────────

/// Best-effort extraction from free-form text when the agent does not return JSON.
fn extract_from_text(text: &str) -> AnalysisResult {
    let lower = text.to_lowercase();
    let mut medicines  = Vec::new();
    let mut treatments = Vec::new();

    for line in text.lines() {
        let l = line.to_lowercase();
        if l.contains("medicamento") || l.contains("fármaco") || l.contains("toma")
            || l.contains("mg") || l.contains("comprimido") || l.contains("cápsula")
        {
            let name = line.trim().trim_start_matches('-').trim().to_string();
            if !name.is_empty() {
                medicines.push(Medicine {
                    name,
                    dose:      None,
                    frequency: None,
                    duration:  None,
                    route:     None,
                });
            }
        }
        if l.contains("tratamiento") || l.contains("terapia") || l.contains("sesión")
            || l.contains("rehabilitación") || l.contains("procedimiento")
        {
            let name = line.trim().trim_start_matches('-').trim().to_string();
            if !name.is_empty() {
                treatments.push(Treatment {
                    name,
                    area:     None,
                    sessions: None,
                    notes:    Some(lower.clone()),
                });
            }
        }
    }

    AnalysisResult { medicines, treatments }
}

// ── Public result types ──────────────────────────────────────────────────────

#[derive(Debug, Serialize, Deserialize)]
pub struct AnalysisResult {
    pub medicines:  Vec<Medicine>,
    pub treatments: Vec<Treatment>,
}

#[derive(Debug, Serialize, Deserialize)]
pub struct Medicine {
    pub name:      String,
    pub dose:      Option<String>,
    pub frequency: Option<String>,
    pub duration:  Option<String>,
    pub route:     Option<String>,
}

#[derive(Debug, Serialize, Deserialize)]
pub struct Treatment {
    pub name:     String,
    pub area:     Option<String>,
    pub sessions: Option<String>,
    pub notes:    Option<String>,
}

// ── Error type ───────────────────────────────────────────────────────────────

#[derive(Debug, thiserror::Error)]
pub enum ExtractionError {
    #[error("Authentication error: {0}")]
    Auth(#[from] AuthError),

    #[error("HTTP request to Orchestrate failed: {0}")]
    OrchestrateRequest(String),

    #[error("Orchestrate returned HTTP {status}: {body}")]
    OrchestrateApi { status: u16, body: String },

    #[error("Failed to parse Orchestrate response: {0}")]
    Parse(String),

    #[error("Document contained no extractable text")]
    EmptyDocument,

    #[error("Agent returned an empty response")]
    EmptyAgentResponse,

    #[error("Agent response was not valid JSON: {0}")]
    AgentOutputMalformed(String),
}
