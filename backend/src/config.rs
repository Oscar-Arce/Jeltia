use std::env;
use zeroize::Zeroize;

/// All configuration loaded once at startup.
/// The server refuses to start if any required variable is missing.
#[derive(Debug, Clone)]
pub struct Config {
    /// IBM Cloud API key — used only to exchange for a bearer token.
    /// Stored as a ZeroizingString so it is wiped from memory on drop.
    pub watsonx_api_key: ZeroizingString,

    /// watsonx.ai project ID.
    pub watsonx_project_id: String,

    /// watsonx.ai region (e.g. "us-south").
    pub watsonx_region: String,

    /// Socket address the HTTP server binds to (e.g. "127.0.0.1:3000").
    pub bind_addr: String,

    /// Maximum accepted PDF size in bytes.
    pub max_pdf_bytes: usize,

    /// Shared secret the Android app sends in X-App-Token.
    pub app_secret_key: ZeroizingString,
}

impl Config {
    /// Load and validate all required environment variables.
    /// Panics at startup with a clear message if anything is missing.
    pub fn from_env() -> Self {
        Self {
            watsonx_api_key: ZeroizingString::new(require("WATSONX_API_KEY")),
            watsonx_project_id: require("WATSONX_PROJECT_ID"),
            watsonx_region: require("WATSONX_REGION"),
            bind_addr: env::var("BIND_ADDR")
                .unwrap_or_else(|_| "127.0.0.1:3000".to_string()),
            max_pdf_bytes: env::var("MAX_PDF_BYTES")
                .ok()
                .and_then(|v| v.parse().ok())
                .unwrap_or(10 * 1024 * 1024), // 10 MB default
            app_secret_key: ZeroizingString::new(require("APP_SECRET_KEY")),
        }
    }

    /// Base URL for all watsonx.ai REST calls.
    pub fn watsonx_base_url(&self) -> String {
        format!(
            "https://{}.ml.cloud.ibm.com",
            self.watsonx_region
        )
    }
}

fn require(key: &str) -> String {
    env::var(key).unwrap_or_else(|_| {
        panic!(
            "Required environment variable `{}` is not set. \
             Copy .env.example to .env and fill in all values.",
            key
        )
    })
}

// ── Secure string wrapper ────────────────────────────────────────────────────

/// A `String` that is zeroed in memory when dropped.
#[derive(Clone)]
pub struct ZeroizingString(String);

impl ZeroizingString {
    pub fn new(s: String) -> Self {
        Self(s)
    }

    pub fn as_str(&self) -> &str {
        &self.0
    }
}

impl Drop for ZeroizingString {
    fn drop(&mut self) {
        // Safety: zeroing our own String's bytes before deallocation.
        unsafe {
            let bytes = self.0.as_bytes_mut();
            bytes.zeroize();
        }
    }
}

// Never print secrets in logs.
impl std::fmt::Debug for ZeroizingString {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "[REDACTED]")
    }
}
