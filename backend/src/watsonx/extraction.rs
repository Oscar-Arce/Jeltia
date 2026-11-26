use std::sync::Arc;

use base64::{Engine as _, engine::general_purpose::STANDARD as BASE64};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use tracing::info;

use crate::config::Config;
use crate::watsonx::auth::{AuthError, TokenManager};

// ── Public entry point ───────────────────────────────────────────────────────

/// Full pipeline: PDF bytes → extracted medicines & treatments.
/// Sends the PDF as base64 directly to the watsonx.ai Chat API — no separate
/// text extraction step required.
pub async fn analyze_pdf(
    pdf_bytes: Vec<u8>,
    config:    Arc<Config>,
    tokens:    Arc<TokenManager>,
    client:    Client,
) -> Result<AnalysisResult, ExtractionError> {
    let bearer = tokens.bearer_token().await?;
    info!("Running medicine/treatment extraction ({} bytes)", pdf_bytes.len());
    run_agent(&pdf_bytes, &bearer, &config, &client).await
}

// ── Chat API with base64 PDF input ───────────────────────────────────────────

async fn run_agent(
    pdf_bytes: &[u8],
    bearer:    &str,
    config:    &Config,
    client:    &Client,
) -> Result<AnalysisResult, ExtractionError> {

    let pdf_b64 = BASE64.encode(pdf_bytes);

    let system_prompt = "\
You are a precise medical data extraction assistant. \
You read medical documents and extract every medicine and every treatment mentioned. \
You NEVER invent data. If a field is not present in the document, use null. \
You respond ONLY with a valid JSON object — no explanation, no markdown fences.";

    let user_text = "Extract all medicines and treatments from this medical document.\n\
Return a JSON object with this exact structure:\n\
{\n\
  \"medicines\": [\n\
    { \"name\": string, \"dose\": string|null, \"frequency\": string|null, \"duration\": string|null, \"route\": string|null }\n\
  ],\n\
  \"treatments\": [\n\
    { \"name\": string, \"area\": string|null, \"sessions\": string|null, \"notes\": string|null }\n\
  ]\n\
}";

    let request_body = serde_json::json!({
        "model_id": "mistralai/mistral-large",
        "project_id": config.watsonx_project_id,
        "messages": [
            {
                "role": "system",
                "content": system_prompt
            },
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
        ],
        "parameters": {
            "max_new_tokens": 2048,
            "temperature":    0.0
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
    struct ChatResponse { choices: Vec<ChatChoice> }
    #[derive(Deserialize)]
    struct ChatChoice   { message: ChatMessage }
    #[derive(Deserialize)]
    struct ChatMessage  { content: String }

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

    // Strip markdown fences if the model wraps output in ```json ... ```
    let clean = raw_json
        .trim()
        .trim_start_matches("```json")
        .trim_start_matches("```")
        .trim_end_matches("```")
        .trim();

    serde_json::from_str::<AnalysisResult>(clean)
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
