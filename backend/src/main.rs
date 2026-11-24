use std::sync::Arc;

use axum::{routing::{get, post}, Router};
use tower::ServiceBuilder;
use tower_http::{
    limit::RequestBodyLimitLayer,
    trace::TraceLayer,
};
use tracing::info;
use tracing_subscriber::{layer::SubscriberExt, util::SubscriberInitExt, EnvFilter};

mod config;
mod routes;
mod watsonx;

use config::Config;
use routes::analyze::{analyze_handler, health_handler, AppState};
use watsonx::auth::TokenManager;

#[tokio::main]
async fn main() {
    // ── Load .env (if present) before anything else ───────────────────────
    // In production the systemd unit supplies vars directly; .env is for dev.
    let _ = dotenvy::dotenv();

    // ── Initialise structured logging ─────────────────────────────────────
    tracing_subscriber::registry()
        .with(EnvFilter::try_from_default_env().unwrap_or_else(|_| "info".into()))
        .with(tracing_subscriber::fmt::layer().json())   // JSON logs for systemd / journald
        .init();

    // ── Load and validate all configuration ───────────────────────────────
    let config = Arc::new(Config::from_env());
    info!(bind_addr = %config.bind_addr, "Configuration loaded");

    // ── Build a single shared HTTP client (connection pool) ───────────────
    // rustls is used — no OpenSSL.
    let client = reqwest::ClientBuilder::new()
        .use_rustls_tls()
        .timeout(std::time::Duration::from_secs(120))   // watsonx calls can be slow
        .build()
        .expect("Failed to build HTTP client");

    // ── Initialise the IAM token manager ─────────────────────────────────
    let tokens = Arc::new(TokenManager::new(client.clone(), Arc::clone(&config)));

    // ── Build shared state ────────────────────────────────────────────────
    let state = AppState {
        config:  Arc::clone(&config),
        tokens,
        client,
    };

    // ── Define routes ─────────────────────────────────────────────────────
    let app = Router::new()
        .route("/health",      get(health_handler))
        .route("/analyze-pdf", post(analyze_handler))
        .with_state(state)
        .layer(
            ServiceBuilder::new()
                // Hard cap on the entire request body — defence in depth
                // (Nginx also enforces this, but we do it here too).
                .layer(RequestBodyLimitLayer::new(
                    config.max_pdf_bytes + 4096, // +4 KB for multipart overhead
                ))
                .layer(TraceLayer::new_for_http()),
        );

    // ── Start the server ──────────────────────────────────────────────────
    let listener = tokio::net::TcpListener::bind(&config.bind_addr)
        .await
        .unwrap_or_else(|e| panic!("Failed to bind to {}: {}", config.bind_addr, e));

    info!(addr = %config.bind_addr, "Server listening");

    axum::serve(listener, app)
        .with_graceful_shutdown(shutdown_signal())
        .await
        .expect("Server error");
}

/// Wait for SIGTERM or SIGINT and trigger graceful shutdown.
async fn shutdown_signal() {
    use tokio::signal::unix::{signal, SignalKind};
    let mut sigterm = signal(SignalKind::terminate()).expect("Failed to register SIGTERM handler");
    let mut sigint  = signal(SignalKind::interrupt()).expect("Failed to register SIGINT handler");

    tokio::select! {
        _ = sigterm.recv() => { info!("Received SIGTERM — shutting down") }
        _ = sigint.recv()  => { info!("Received SIGINT — shutting down")  }
    }
}
