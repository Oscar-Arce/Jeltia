use std::sync::Arc;

use reqwest::Client;
use serde::{Deserialize, Serialize};
use tracing::{debug, info};

use crate::config::Config;
use crate::watsonx::auth::{AuthError, TokenManager};

// ── Public entry point ───────────────────────────────────────────────────────

/// Full pipeline: PDF bytes → extracted medicines & treatments.
pub async fn analyze_pdf(
    pdf_bytes: Vec<u8>,
    config:    Arc<Config>,
    tokens:    Arc<TokenManager>,
    client:    Client,
) -> Result<AnalysisResult, ExtractionError> {
    let bearer = tokens.bearer_token().await?;

    // Step 1 — convert PDF to plain text via watsonx.ai Document Understanding.
    info!("Starting text extraction ({} bytes)", pdf_bytes.len());
    let text = extract_text(&pdf_bytes, &bearer, &config, &client).await?;
    debug!("Extracted {} characters of text", text.len());

    // Step 2 — run the agent prompt to identify medicines and treatments.
    info!("Running medicine/treatment extraction agent");
    let result = run_agent(&text, &bearer, &config, &client).await?;

    Ok(result)
}

// ── Step 1: Text Extraction ──────────────────────────────────────────────────

async fn extract_text(
    pdf_bytes: &[u8],
    bearer:    &str,
    config:    &Config,
    client:    &Client,
) -> Result<String, ExtractionError> {
    // The watsonx.ai text extraction API accepts the document as a
    // multipart/form-data upload alongside a JSON parameters part.
    let params = serde_json::json!({
        "project_id": config.watsonx_project_id,
        "parameters": {
            "requested_outputs": ["plain_text"],
            "ocr_mode": "enabled",   // OCR for scanned pages, direct parse otherwise
            "mode": "standard",
            "languages": ["en", "es"]
        }
    });

    let form = reqwest::multipart::Form::new()
        .part(
            "document",
            reqwest::multipart::Part::bytes(pdf_bytes.to_vec())
                .file_name("upload.pdf")
                .mime_str("application/pdf")
                .map_err(|e| ExtractionError::Internal(e.to_string()))?,
        )
        .part(
            "params",
            reqwest::multipart::Part::text(params.to_string())
                .mime_str("application/json")
                .map_err(|e| ExtractionError::Internal(e.to_string()))?,
        );

    let url = format!(
        "{}/ml/v1/text/extractions_inline?version=2024-10-18",
        config.watsonx_base_url()
    );

    let response = client
        .post(&url)
        .bearer_auth(bearer)
        .multipart(form)
        .send()
        .await
        .map_err(|e| ExtractionError::WatsonxRequest(e.to_string()))?;

    if !response.status().is_success() {
        let status = response.status().as_u16();
        let body   = response.text().await.unwrap_or_default();
        return Err(ExtractionError::WatsonxApi { status, body });
    }

    #[derive(Deserialize)]
    struct ExtractionResponse {
        results: Option<ExtractionResults>,
    }
    #[derive(Deserialize)]
    struct ExtractionResults {
        plain_text: Option<String>,
    }

    let parsed: ExtractionResponse = response
        .json()
        .await
        .map_err(|e| ExtractionError::Parse(e.to_string()))?;

    parsed
        .results
        .and_then(|r| r.plain_text)
        .filter(|t| !t.trim().is_empty())
        .ok_or(ExtractionError::EmptyDocument)
}

// ── Step 2: Agent (Chat API with structured output) ──────────────────────────

async fn run_agent(
    text:   &str,
    bearer: &str,
    config: &Config,
    client: &Client,
) -> Result<AnalysisResult, ExtractionError> {
    let system_prompt = "\
You are a precise medical data extraction assistant. \
You read medical documents and extract every medicine and every treatment mentioned. \
You NEVER invent data. If a field is not present in the document, use null. \
You respond ONLY with a valid JSON object — no explanation, no markdown fences.";

    let user_prompt = format!(
        "Extract all medicines and treatments from the following medical document text.\n\
         Return a JSON object with this exact structure:\n\
         {{\n\
           \"medicines\": [\n\
             {{ \"name\": string, \"dose\": string|null, \"frequency\": string|null, \"duration\": string|null, \"route\": string|null }}\n\
           ],\n\
           \"treatments\": [\n\
             {{ \"name\": string, \"area\": string|null, \"sessions\": string|null, \"notes\": string|null }}\n\
           ]\n\
         }}\n\n\
         Document text:\n---\n{}\n---",
        // Limit text to 12 000 chars to stay within model context window.
        &text[..text.len().min(12_000)]
    );

    let request_body = serde_json::json!({
        "model_id": "mistralai/mistral-large",
        "project_id": config.watsonx_project_id,
        "messages": [
            { "role": "system", "content": system_prompt },
            { "role": "user",   "content": user_prompt   }
        ],
        "parameters": {
            "max_new_tokens": 2048,
            "temperature":    0.0   // deterministic — no creative output for medical data
        }
    });

    let url = format!(
        "{}/ml/v1/text/chat?version=2024-10-18",
        config.watsonx_base_url()
    );

    let response = client
        .post(&url)
        .bearer_auth(bearer)
        .json(&request_body)
        .send()
        .await
        .map_err(|e| ExtractionError::WatsonxRequest(e.to_string()))?;

    if !response.status().is_success() {
        let status = response.status().as_u16();
        let body   = response.text().await.unwrap_or_default();
        return Err(ExtractionError::WatsonxApi { status, body });
    }

    #[derive(Deserialize)]
    struct ChatResponse {
        choices: Vec<ChatChoice>,
    }
    #[derive(Deserialize)]
    struct ChatChoice {
        message: ChatMessage,
    }
    #[derive(Deserialize)]
    struct ChatMessage {
        content: String,
    }

    let chat: ChatResponse = response
        .json()
        .await
        .map_err(|e| ExtractionError::Parse(e.to_string()))?;

    let raw_json = chat
        .choices
        .into_iter()
        .next()
        .map(|c| c.message.content)
        .ok_or(ExtractionError::EmptyAgentResponse)?;

    serde_json::from_str::<AnalysisResult>(&raw_json)
        .map_err(|e| ExtractionError::AgentOutputMalformed(e.to_string()))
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

    #[error("HTTP request to watsonx.ai failed: {0}")]
    WatsonxRequest(String),

    #[error("watsonx.ai returned HTTP {status}: {body}")]
    WatsonxApi { status: u16, body: String },

    #[error("Failed to parse watsonx.ai response: {0}")]
    Parse(String),

    #[error("Document contained no extractable text")]
    EmptyDocument,

    #[error("Agent returned an empty response")]
    EmptyAgentResponse,

    #[error("Agent response was not valid JSON: {0}")]
    AgentOutputMalformed(String),

    #[error("Internal error: {0}")]
    Internal(String),
}
