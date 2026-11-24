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

/// Thread-safe IAM bearer token manager.
/// Fetches a new token on first use and refreshes it automatically
/// 5 minutes before it expires (IBM IAM tokens last 3600 s).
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

        info!("Fetching new IAM bearer token");
        let token = self.fetch_token().await?;
        *guard = Some(token);
        Ok(guard.as_ref().unwrap().access_token.clone())
    }

    /// True if the token is expired or will expire within 5 minutes.
    fn needs_refresh(expires_at: &DateTime<Utc>) -> bool {
        Utc::now() + Duration::minutes(5) >= *expires_at
    }

    /// Call the IBM IAM endpoint and exchange the API key for a bearer token.
    async fn fetch_token(&self) -> Result<CachedToken, AuthError> {
        #[derive(Deserialize)]
        struct IamResponse {
            access_token: String,
            expires_in:   i64,
        }

        let response = self
            .client
            .post("https://iam.cloud.ibm.com/identity/token")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .body(format!(
                "grant_type=urn:ibm:params:oauth:grant-type:apikey&apikey={}",
                self.config.watsonx_api_key.as_str()
            ))
            .send()
            .await
            .map_err(|e| AuthError::Request(e.to_string()))?;

        if !response.status().is_success() {
            let status = response.status();
            warn!("IAM token request failed with status {}", status);
            return Err(AuthError::IamError(status.as_u16()));
        }

        let iam: IamResponse = response
            .json()
            .await
            .map_err(|e| AuthError::Parse(e.to_string()))?;

        Ok(CachedToken {
            access_token: iam.access_token,
            expires_at:   Utc::now() + Duration::seconds(iam.expires_in),
        })
    }
}

// ── Error type ───────────────────────────────────────────────────────────────

#[derive(Debug, thiserror::Error)]
pub enum AuthError {
    #[error("IAM request failed: {0}")]
    Request(String),

    #[error("IAM returned HTTP {0}")]
    IamError(u16),

    #[error("Failed to parse IAM response: {0}")]
    Parse(String),
}
