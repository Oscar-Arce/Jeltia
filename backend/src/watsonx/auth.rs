use std::sync::Arc;
use tokio::sync::RwLock;

use chrono::{DateTime, Duration, Utc};
use reqwest::Client;
use serde::Deserialize;
use tracing::{info, warn};

use crate::config::Config;

// ── Token cache ──────────────────────────────────────────────────────────────

#[derive(Debug)]
struct CachedToken {
    access_token: String,
    /// Wall-clock time at which the token expires.
    expires_at: DateTime<Utc>,
}

/// Thread-safe MCSP v2 bearer token manager for watsonx Orchestrate.
/// Fetches a new token on first use and refreshes it automatically
/// 5 minutes before expiry.
#[derive(Clone, Debug)]
pub struct TokenManager {
    cache:  Arc<RwLock<Option<CachedToken>>>,
    client: Client,
    config: Arc<Config>,
}

impl TokenManager {
    pub fn new(client: Client, config: Arc<Config>) -> Self {
        Self {
            cache:  Arc::new(RwLock::new(None)),
            client,
            config,
        }
    }

    /// Return a valid bearer token, refreshing if necessary.
    pub async fn bearer_token(&self) -> Result<String, AuthError> {
        // Fast path — read lock only.
        {
            let guard = self.cache.read().await;
            if let Some(ref cached) = *guard {
                if !Self::needs_refresh(&cached.expires_at) {
                    return Ok(cached.access_token.clone());
                }
            }
        }

        // Slow path — acquire write lock and fetch a new token.
        let mut guard = self.cache.write().await;

        // Double-check: another task may have refreshed while we waited.
        if let Some(ref cached) = *guard {
            if !Self::needs_refresh(&cached.expires_at) {
                return Ok(cached.access_token.clone());
            }
        }

        info!("Fetching new MCSP v2 bearer token for Orchestrate");
        let token = self.fetch_token().await?;
        *guard = Some(token);
        Ok(guard.as_ref().unwrap().access_token.clone())
    }

    /// True if the token is expired or will expire within 5 minutes.
    fn needs_refresh(expires_at: &DateTime<Utc>) -> bool {
        Utc::now() + Duration::minutes(5) >= *expires_at
    }

    /// Call the MCSP v2 token endpoint and exchange the API key for a bearer token.
    /// Endpoint: POST <instance_url>/v1/auth/mcspApikey
    async fn fetch_token(&self) -> Result<CachedToken, AuthError> {
        #[derive(Deserialize)]
        struct McspResponse {
            token:      String,
            #[serde(rename = "tokenExpiry")]
            token_expiry: Option<i64>,  // seconds until expiry, if present
        }

        let url = format!(
            "{}/v1/auth/mcspApikey",
            self.config.orchestrate_base_url()
        );

        let response = self
            .client
            .post(&url)
            .header("Content-Type", "application/json")
            .json(&serde_json::json!({
                "apikey": self.config.orchestrate_api_key.as_str()
            }))
            .send()
            .await
            .map_err(|e| AuthError::Request(e.to_string()))?;

        if !response.status().is_success() {
            let status = response.status();
            warn!("MCSP token request failed with status {}", status);
            return Err(AuthError::McspError(status.as_u16()));
        }

        let mcsp: McspResponse = response
            .json()
            .await
            .map_err(|e| AuthError::Parse(e.to_string()))?;

        // Default to 2 hours if expiry not provided in response.
        let expires_in = mcsp.token_expiry.unwrap_or(7200);

        Ok(CachedToken {
            access_token: mcsp.token,
            expires_at:   Utc::now() + Duration::seconds(expires_in),
        })
    }
}

// ── Error type ───────────────────────────────────────────────────────────────

#[derive(Debug, thiserror::Error)]
pub enum AuthError {
    #[error("MCSP token request failed: {0}")]
    Request(String),

    #[error("MCSP token endpoint returned HTTP {0}")]
    McspError(u16),

    #[error("Failed to parse MCSP token response: {0}")]
    Parse(String),
}
