use std::sync::Arc;

use base64::{Engine as _, engine::general_purpose::STANDARD as BASE64};
use reqwest::Client;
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

// ── Orchestrate Chat API call ─────────────────────────────────────────────────

async fn call_orchestrate(
    pdf_bytes: &[u8],
    bearer:    &str,
    config:    &Config,
    client:    &Client,
) -> Result<AnalysisResult, ExtractionError> {

    let pdf_b64 = BASE64.encode(pdf_bytes);

    // Prompt instructs the Orquestador to return structured JSON only.
    let user_text = "Analiza este documento médico y devuelve ÚNICAMENTE un objeto JSON \
válido con esta estructura exacta, sin explicaciones ni texto adicional:\n\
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

    let request_body = serde_json::json!({
        "agent_id": config.orchestrate_agent_id,
        "messages": [
            {
                "role": "user",
                "content": [
                    {
                        "type": "text",
                        "text": user_text
                    },
                    {
                        "type": "image_url",
                        "image_url": {
                            "url": format!("data:application/pdf;base64,{}", pdf_b64)
                        }
                    }
                ]
            }
        ]
    });

    let url = format!(
        "{}/v1/chat",
        config.orchestrate_base_url()
    );

    let response = client
        .post(&url)
        .bearer_auth(bearer)
        .json(&request_body)
        .send()
        .await
        .map_err(|e| ExtractionError::OrchestrateRequest(e.to_string()))?;

    if !response.status().is_success() {
        let status = response.status().as_u16();
        let body   = response.text().await.unwrap_or_default();
        return Err(ExtractionError::OrchestrateApi { status, body });
    }

    #[derive(Deserialize)]
    struct ChatResponse { choices: Vec<ChatChoice> }
    #[derive(Deserialize)]
    struct ChatChoice   { message: ChatMessage }
    #[derive(Deserialize)]
    struct ChatMessage  { content: String }

    let chat: ChatResponse = response
        .json()
        .await
        .map_err(|e| ExtractionError::Parse(e.to_string()))?;

    let raw = chat
        .choices
        .into_iter()
        .next()
        .map(|c| c.message.content)
        .ok_or(ExtractionError::EmptyAgentResponse)?;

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

    // If the agent returned a human-readable response (e.g. the full analysis
    // text instead of JSON), extract medicines/treatments from free text as a
    // best-effort fallback so the app always gets a usable response.
    Ok(extract_from_text(clean))
}

/// Best-effort extraction from free-form text when the agent does not return JSON.
/// Looks for medicine names near keywords like "medicamento", "fármaco", "toma".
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
