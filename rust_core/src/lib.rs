// Nyshix Core Library
// Core Rust library for the Nyshix Android system manager.

pub mod adb;
pub mod automation;
pub mod config;
pub mod diagnostics;
pub mod error;
pub mod ffi;
pub mod module_mgr;
pub mod permission;
pub mod server;
pub mod shell;
pub mod shizuku;
pub mod watchdog;

pub use error::NyshixError;

use std::sync::Arc;
use tokio::sync::RwLock;

/// Top-level Nyshix engine that owns all subsystems.
/// Flutter/Dart FFI calls go through functions that operate on a global instance.
#[derive(Debug)]
pub struct NyshixEngine {
    pub adb_client: Arc<RwLock<adb::client::AdbClient>>,
    pub server_manager: Arc<RwLock<server::lifecycle::ServerManager>>,
    pub permission_manager: Arc<RwLock<permission::manager::PermissionManager>>,
    pub config: Arc<RwLock<config::settings::AppSettings>>,
    pub watchdog: Arc<RwLock<watchdog::Watchdog>>,
    pub shell: Arc<RwLock<shell::ShellExecutor>>,
    pub diagnostics: Arc<RwLock<diagnostics::DiagnosticsCollector>>,
    pub automation: Arc<RwLock<automation::AutomationEngine>>,
    pub module_manager: Arc<RwLock<module_mgr::ModuleManager>>,
    /// Shizuku-compatible client registry / permission policy used by the shell starter.
    pub shizuku: Arc<RwLock<shizuku::ShizukuServer>>,
    /// Shared Tokio runtime — created once and reused across all JNI calls.
    pub rt: tokio::runtime::Runtime,
}

impl NyshixEngine {
    /// Create a new NyshixEngine with the given data directory for persistence.
    pub fn new(data_dir: String) -> Self {
        let config = config::settings::AppSettings::default();
        let watchdog_cfg = watchdog::WatchdogConfig {
            enabled: config.watchdog_enabled,
            check_interval_secs: config.watchdog_interval_secs,
            max_retries: config.watchdog_max_retries,
            base_backoff_secs: 2,
            max_backoff_secs: 300,
        };

        let rt = tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .thread_name("nyshix-worker")
            .worker_threads(2)
            .build()
            .expect("failed to create Tokio runtime");

        Self {
            adb_client: Arc::new(RwLock::new(adb::client::AdbClient::new())),
            server_manager: Arc::new(RwLock::new(server::lifecycle::ServerManager::new())),
            permission_manager: Arc::new(RwLock::new(
                permission::manager::PermissionManager::new(data_dir.clone()),
            )),
            config: Arc::new(RwLock::new(config)),
            watchdog: Arc::new(RwLock::new(watchdog::Watchdog::new(watchdog_cfg))),
            shell: Arc::new(RwLock::new(shell::ShellExecutor::new(1000))),
            diagnostics: Arc::new(RwLock::new(diagnostics::DiagnosticsCollector::new(
                data_dir.clone(),
            ))),
            automation: Arc::new(RwLock::new(automation::AutomationEngine::new())),
            module_manager: Arc::new(RwLock::new(module_mgr::ModuleManager::new(data_dir))),
            shizuku: Arc::new(RwLock::new(shizuku::ShizukuServer::new())),
            rt,
        }
    }
}

// ── FFI-facing functions (called from Flutter via flutter_rust_bridge or raw C FFI) ──

/// Initialize tracing/logging. Call once at startup.
pub fn init_logging(level: &str) {
    use tracing_subscriber::EnvFilter;
    let filter = EnvFilter::try_new(level).unwrap_or_else(|_| EnvFilter::new("info"));
    let _ = tracing_subscriber::fmt()
        .with_env_filter(filter)
        .try_init();
    tracing::info!("Nyshix Core logging initialised at level={}", level);
}

/// Build a new Tokio runtime suitable for Android.
/// Kept for backward compatibility but prefer engine.rt for JNI calls.
pub fn build_runtime() -> tokio::runtime::Runtime {
    tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .thread_name("nyshix-worker")
        .worker_threads(2)
        .build()
        .expect("failed to create Tokio runtime")
}
