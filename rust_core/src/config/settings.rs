use serde::{Deserialize, Serialize};
use std::fs;
use std::path::Path;
use crate::error::{NyshixError, NyshixResult};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub enum ThemeMode {
    System,
    Light,
    Dark,
}

impl Default for ThemeMode {
    fn default() -> Self {
        ThemeMode::System
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub enum AdbStartMethod {
    WirelessDebugging,
    UsbAdb,
    Root,
    SamsungSystemUid,
}

impl Default for AdbStartMethod {
    fn default() -> Self {
        AdbStartMethod::WirelessDebugging
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AppSettings {
    // Appearance
    pub theme_mode: ThemeMode,
    pub dynamic_color: bool,
    pub custom_accent_color: Option<String>,
    pub font_scale: f32,
    pub reduce_motion: bool,

    // Startup & Lifecycle
    pub auto_start_on_boot: bool,
    pub start_after_unlock: bool,
    pub start_when_wireless_ready: bool,
    pub auto_restart_on_crash: bool,
    pub watchdog_enabled: bool,
    pub watchdog_interval_secs: u64,
    pub watchdog_max_retries: u32,
    pub watchdog_timeout_secs: u64,

    // ADB Connection
    pub default_start_method: AdbStartMethod,
    pub wireless_host: String,
    pub wireless_port: u16,
    pub wireless_pairing_port: u16,
    pub connection_timeout_secs: u64,
    pub auto_reconnect: bool,
    pub reconnect_interval_secs: u64,

    // Server
    pub server_version: String,
    pub persistent_notification: bool,
    pub log_level: String,

    // Security
    pub require_confirmation_for_dangerous_commands: bool,
    pub enforce_manager_caller_check: bool,
    pub trusted_modules_only: bool,
    pub allow_one_time_grants: bool,
}

impl Default for AppSettings {
    fn default() -> Self {
        Self {
            theme_mode: ThemeMode::System,
            dynamic_color: true,
            custom_accent_color: None,
            font_scale: 1.0,
            reduce_motion: false,

            auto_start_on_boot: false,
            start_after_unlock: true,
            start_when_wireless_ready: true,
            auto_restart_on_crash: true,
            watchdog_enabled: true,
            watchdog_interval_secs: 5,
            watchdog_max_retries: 5,
            watchdog_timeout_secs: 60,

            default_start_method: AdbStartMethod::WirelessDebugging,
            wireless_host: "127.0.0.1".to_string(),
            wireless_port: 5555,
            wireless_pairing_port: 0,
            connection_timeout_secs: 15,
            auto_reconnect: true,
            reconnect_interval_secs: 5,

            server_version: "1.0.0".to_string(),
            persistent_notification: true,
            log_level: "info".to_string(),

            require_confirmation_for_dangerous_commands: true,
            enforce_manager_caller_check: true,
            trusted_modules_only: true,
            allow_one_time_grants: true,
        }
    }
}

impl AppSettings {
    pub fn load_from_file<P: AsRef<Path>>(path: P) -> NyshixResult<Self> {
        let content = fs::read_to_string(path)?;
        let settings = serde_json::from_str(&content)?;
        Ok(settings)
    }

    pub fn save_to_file<P: AsRef<Path>>(&self, path: P) -> NyshixResult<()> {
        let content = serde_json::to_string_pretty(self)?;
        if let Some(parent) = path.as_ref().parent() {
            fs::create_dir_all(parent)?;
        }
        fs::write(path, content)?;
        Ok(())
    }

    pub fn to_json(&self) -> NyshixResult<String> {
        serde_json::to_string_pretty(self).map_err(NyshixError::from)
    }

    pub fn from_json(json_str: &str) -> NyshixResult<Self> {
        serde_json::from_str(json_str).map_err(NyshixError::from)
    }
}
