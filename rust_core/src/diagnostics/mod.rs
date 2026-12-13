use serde::{Deserialize, Serialize};
use std::fs;
use std::path::{Path, PathBuf};
use crate::error::NyshixResult;

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct DeviceInfo {
    pub manufacturer: String,
    pub model: String,
    pub brand: String,
    pub device: String,
    pub android_version: String,
    pub sdk_int: u32,
    pub security_patch: String,
    pub kernel_version: String,
    pub build_fingerprint: String,
    pub supported_abis: Vec<String>,
    pub selinux_status: String,
    pub is_rooted: bool,
    pub oem_rom_name: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct SystemStats {
    pub total_ram_mb: u64,
    pub free_ram_mb: u64,
    pub total_storage_mb: u64,
    pub free_storage_mb: u64,
    pub cpu_cores: usize,
    pub battery_percent: u32,
    pub is_battery_charging: bool,
    pub battery_temperature_c: f32,
}

#[derive(Debug)]
pub struct DiagnosticsCollector {
    log_dir: PathBuf,
}

impl DiagnosticsCollector {
    pub fn new<P: AsRef<Path>>(data_dir: P) -> Self {
        let log_dir = data_dir.as_ref().join("logs");
        let _ = fs::create_dir_all(&log_dir);
        Self { log_dir }
    }

    pub fn export_diagnostics_report(
        &self,
        device_info: &DeviceInfo,
        stats: &SystemStats,
        server_log: &str,
    ) -> NyshixResult<String> {
        let timestamp = chrono::Utc::now().to_rfc3339();
        let report = format!(
            "=== NYSHIX SYSTEM DIAGNOSTICS REPORT ===\n\
            Generated At: {}\n\n\
            [Device Information]\n\
            Manufacturer: {}\n\
            Model: {}\n\
            Brand: {}\n\
            Android Version: {} (API {})\n\
            Security Patch: {}\n\
            Kernel: {}\n\
            SELinux: {}\n\
            Rooted: {}\n\
            ABIs: {}\n\n\
            [System Stats]\n\
            RAM: {} MB free / {} MB total\n\
            Storage: {} MB free / {} MB total\n\
            CPU Cores: {}\n\
            Battery: {}% (Charging: {})\n\n\
            [Recent Server Logs]\n\
            {}\n",
            timestamp,
            device_info.manufacturer,
            device_info.model,
            device_info.brand,
            device_info.android_version,
            device_info.sdk_int,
            device_info.security_patch,
            device_info.kernel_version,
            device_info.selinux_status,
            device_info.is_rooted,
            device_info.supported_abis.join(", "),
            stats.free_ram_mb,
            stats.total_ram_mb,
            stats.free_storage_mb,
            stats.total_storage_mb,
            stats.cpu_cores,
            stats.battery_percent,
            stats.is_battery_charging,
            server_log
        );

        let report_file = self
            .log_dir
            .join(format!("report_{}.txt", chrono::Utc::now().format("%Y%m%d_%H%M%S")));
        fs::write(&report_file, &report)?;

        Ok(report)
    }
}
