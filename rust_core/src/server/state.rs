use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum ServerStatus {
    Stopped,
    Starting,
    Running,
    Stopping,
    WaitingForPairing,
    PermissionRequired,
    Error(String),
}

impl Default for ServerStatus {
    fn default() -> Self {
        ServerStatus::Stopped
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum StartMethod {
    WirelessDebugging,
    UsbAdb,
    Root,
    SamsungSystemUid,
}

impl Default for StartMethod {
    fn default() -> Self {
        StartMethod::WirelessDebugging
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ServerInfo {
    pub status: ServerStatus,
    pub start_method: StartMethod,
    pub uid: Option<u32>,
    pub pid: Option<u32>,
    pub version: String,
    pub patch_version: u32,
    pub se_context: Option<String>,
    pub uptime_secs: u64,
    pub started_at: Option<DateTime<Utc>>,
    pub active_clients_count: usize,
    pub is_root: bool,
    pub error_message: Option<String>,
}

impl Default for ServerInfo {
    fn default() -> Self {
        Self {
            status: ServerStatus::Stopped,
            start_method: StartMethod::WirelessDebugging,
            uid: None,
            pid: None,
            version: "1.0.0".to_string(),
            patch_version: 1,
            se_context: None,
            uptime_secs: 0,
            started_at: None,
            active_clients_count: 0,
            is_root: false,
            error_message: None,
        }
    }
}

impl ServerInfo {
    pub fn is_running(&self) -> bool {
        matches!(self.status, ServerStatus::Running)
    }

    pub fn update_uptime(&mut self) {
        if let Some(started) = self.started_at {
            let now = Utc::now();
            if let Ok(duration) = (now - started).to_std() {
                self.uptime_secs = duration.as_secs();
            }
        }
    }
}
