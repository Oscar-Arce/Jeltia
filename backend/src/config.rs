use std::env;
use zeroize::Zeroize;

/// All configuration loaded once at startup.
/// The server refuses to start if any required variable is missing.
#[derive(Debug, Clone)]
pub struct Config {
    /// Orchestrate MCSP v2 API key — used to obtain a bearer token.
    /// Stored as ZeroizingString so it is wiped from memory on drop.
    pub orchestrate_api_key: ZeroizingString,

    /// Full Orchestrate instance URL.
    /// e.g. https://api.ap-south-1.dl.watson-orchestrate.ibm.com/instances/<id>
    pub orchestrate_instance_url: String,

    /// MCSP v2 token endpoint URL — varies by cloud provider and region.
    /// AWS ap-south-1: https://ap-south-1.aws.data.ibm.com/api/rest/mcsp/apikeys/token
    /// IBM Cloud:      <orchestrate_instance_url>/v1/auth/mcspApikey
    pub orchestrate_token_url: String,

    /// Orchestrate agent ID for jeltia_orquestador.
    pub orchestrate_agent_id: String,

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
            orchestrate_api_key:      ZeroizingString::new(require("ORCHESTRATE_API_KEY")),
            orchestrate_instance_url: require("ORCHESTRATE_INSTANCE_URL"),
            orchestrate_token_url:    env::var("ORCHESTRATE_TOKEN_URL")
                .unwrap_or_else(|_| "https://ap-south-1.aws.data.ibm.com/api/rest/mcsp/apikeys/token".to_string()),
            orchestrate_agent_id:     require("ORCHESTRATE_AGENT_ID"),
            bind_addr: env::var("BIND_ADDR")
                .unwrap_or_else(|_| "127.0.0.1:3000".to_string()),
            max_pdf_bytes: env::var("MAX_PDF_BYTES")
                .ok()
                .and_then(|v| v.parse().ok())
                .unwrap_or(10 * 1024 * 1024), // 10 MB default
            app_secret_key: ZeroizingString::new(require("APP_SECRET_KEY")),
        }
    }

    /// Base URL for Orchestrate API calls (instance URL without trailing slash).
    /// Used only for the token exchange and agent ID reference.
    pub fn orchestrate_base_url(&self) -> &str {
        self.orchestrate_instance_url.trim_end_matches('/')
    }

    /// Root API base for Runs/Threads/Upload endpoints.
    /// Strips the /instances/<id> suffix and appends /v1/orchestrate.
    /// e.g. https://api.ap-south-1.dl.watson-orchestrate.ibm.com/instances/abc
    ///   -> https://api.ap-south-1.dl.watson-orchestrate.ibm.com/v1/orchestrate
    pub fn orchestrate_api_base(&self) -> String {
        let url = self.orchestrate_instance_url.trim_end_matches('/');
        // Strip /instances/<anything> suffix if present
        let root = if let Some(pos) = url.find("/instances/") {
            &url[..pos]
        } else {
            url
        };
        format!("{}/v1/orchestrate", root)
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
