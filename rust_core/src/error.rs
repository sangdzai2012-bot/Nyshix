use thiserror::Error;

/// Central error type for the Nyshix core library.
#[derive(Error, Debug)]
pub enum NyshixError {
    // ── ADB ──
    #[error("ADB connection failed: {0}")]
    AdbConnectionFailed(String),

    #[error("ADB command failed: {0}")]
    AdbCommandFailed(String),

    #[error("ADB protocol error: {0}")]
    AdbProtocolError(String),

    #[error("ADB not connected")]
    AdbNotConnected,

    #[error("Wireless pairing failed: {0}")]
    WirelessPairingFailed(String),

    // ── Server ──
    #[error("Server start failed: {0}")]
    ServerStartFailed(String),

    #[error("Server stop failed: {0}")]
    ServerStopFailed(String),

    #[error("Invalid server state transition: {from:?} -> {to:?}")]
    InvalidStateTransition {
        from: String,
        to: String,
    },

    // ── Permission ──
    #[error("Permission error: {0}")]
    PermissionError(String),

    // ── Config ──
    #[error("Configuration error: {0}")]
    ConfigError(String),

    // ── Shell ──
    #[error("Shell execution error: {0}")]
    ShellError(String),

    #[error("Dangerous command blocked: {0}")]
    DangerousCommandBlocked(String),

    // ── Module ──
    #[error("Module error: {0}")]
    ModuleError(String),

    // ── Automation ──
    #[error("Automation error: {0}")]
    AutomationError(String),

    // ── IO / Serde ──
    #[error("IO error: {0}")]
    Io(#[from] std::io::Error),

    #[error("JSON error: {0}")]
    Json(#[from] serde_json::Error),

    // ── Generic ──
    #[error("{0}")]
    Other(String),
}

/// Convenience result alias.
pub type NyshixResult<T> = std::result::Result<T, NyshixError>;
