use std::sync::Arc;

use axum::{
    body::Bytes,
    extract::{Multipart, State},
    http::{HeaderMap, StatusCode},
    response::Json,
};
use serde_json::{json, Value};
use tracing::{info, warn};

use crate::{
    config::Config,
    watsonx::{
        auth::TokenManager,
        extraction::{analyze_pdf, ExtractionError},
    },
};

// ── Shared application state ─────────────────────────────────────────────────

#[derive(Clone)]
pub struct AppState {
    pub config:  Arc<Config>,
    pub tokens:  Arc<TokenManager>,
    pub client:  reqwest::Client,
}

// ── POST /analyze-pdf ─────────────────────────────────────────────────────────

/// Accepts a multipart upload with a single field named "pdf".
/// Returns JSON: { "medicines": [...], "treatments": [...] }
///
/// Required header: X-App-Token: <APP_SECRET_KEY from .env>
pub async fn analyze_handler(
    State(state): State<AppState>,
    headers: HeaderMap,
    mut multipart: Multipart,
) -> (StatusCode, Json<Value>) {
    // ── 1. Authenticate the request ──────────────────────────────────────────
    if let Err(resp) = authenticate(&headers, &state.config) {
        return resp;
    }

    // ── 2. Extract the PDF field from the multipart body ─────────────────────
    let pdf_bytes = match read_pdf_field(&mut multipart, state.config.max_pdf_bytes).await {
        Ok(b)  => b,
        Err(e) => return e,
    };

    // ── 3. Validate it is actually a PDF (magic bytes check) ─────────────────
    if !is_pdf(&pdf_bytes) {
        warn!("Rejected upload: file does not start with PDF magic bytes");
        return (
            StatusCode::UNPROCESSABLE_ENTITY,
            Json(json!({ "error": "Uploaded file is not a valid PDF." })),
        );
    }

    info!("Processing PDF ({} bytes)", pdf_bytes.len());

    // ── 4. Run the watsonx.ai pipeline ───────────────────────────────────────
    match analyze_pdf(
        pdf_bytes,
        Arc::clone(&state.config),
        Arc::clone(&state.tokens),
        state.client.clone(),
    )
    .await
    {
        Ok(result) => {
            info!(
                "Analysis complete: {} medicines, {} treatments",
                result.medicines.len(),
                result.treatments.len()
            );
            (
                StatusCode::OK,
                Json(serde_json::to_value(result).unwrap_or(json!({}))),
            )
        }
        Err(ExtractionError::EmptyDocument) => (
            StatusCode::UNPROCESSABLE_ENTITY,
            Json(json!({ "error": "No readable text found in the PDF." })),
        ),
        Err(ExtractionError::Auth(e)) => {
            warn!("Authentication with IBM IAM failed: {}", e);
            (
                StatusCode::BAD_GATEWAY,
                Json(json!({ "error": "Failed to authenticate with AI service." })),
            )
        }
        Err(e) => {
            warn!("Analysis failed: {}", e);
            (
                StatusCode::BAD_GATEWAY,
                Json(json!({ "error": "AI analysis failed. Please try again." })),
            )
        }
    }
}

// ── GET /health ───────────────────────────────────────────────────────────────

pub async fn health_handler() -> (StatusCode, Json<Value>) {
    (StatusCode::OK, Json(json!({ "status": "ok" })))
}

// ── Helpers ───────────────────────────────────────────────────────────────────

/// Constant-time comparison to prevent timing attacks on the token check.
fn authenticate(
    headers: &HeaderMap,
    config:  &Config,
) -> Result<(), (StatusCode, Json<Value>)> {
    let provided = headers
        .get("x-app-token")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("");

    // Use constant-time equality to prevent timing attacks.
    if !constant_time_eq(provided.as_bytes(), config.app_secret_key.as_str().as_bytes()) {
        warn!("Rejected request: invalid or missing X-App-Token");
        return Err((
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Unauthorized." })),
        ));
    }
    Ok(())
}

/// Read the "pdf" multipart field, enforcing the maximum size.
async fn read_pdf_field(
    multipart:     &mut Multipart,
    max_pdf_bytes: usize,
) -> Result<Vec<u8>, (StatusCode, Json<Value>)> {
    while let Some(field) = multipart.next_field().await.map_err(|_| {
        (
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "Malformed multipart body." })),
        )
    })? {
        if field.name() == Some("pdf") {
            let data: Bytes = field
                .bytes()
                .await
                .map_err(|_| (
                    StatusCode::BAD_REQUEST,
                    Json(json!({ "error": "Failed to read file data." })),
                ))?;

            if data.len() > max_pdf_bytes {
                return Err((
                    StatusCode::PAYLOAD_TOO_LARGE,
                    Json(json!({
                        "error": format!(
                            "File exceeds the {} MB limit.",
                            max_pdf_bytes / 1024 / 1024
                        )
                    })),
                ));
            }
            return Ok(data.to_vec());
        }
    }

    Err((
        StatusCode::BAD_REQUEST,
        Json(json!({ "error": "Missing 'pdf' field in multipart body." })),
    ))
}

/// PDF magic bytes: every valid PDF starts with "%PDF-"
fn is_pdf(bytes: &[u8]) -> bool {
    bytes.starts_with(b"%PDF-")
}

/// Constant-time byte slice comparison (prevents timing side-channels).
fn constant_time_eq(a: &[u8], b: &[u8]) -> bool {
    if a.len() != b.len() {
        return false;
    }
    a.iter().zip(b.iter()).fold(0u8, |acc, (x, y)| acc | (x ^ y)) == 0
}
