use chrono::Utc;
use std::sync::Arc;
use tokio::sync::RwLock;
use tracing::{error, info, warn};

use super::state::{ServerInfo, ServerStatus, StartMethod};
use crate::error::{NyshixError, NyshixResult};

#[derive(Debug)]
pub struct ServerManager {
    info: Arc<RwLock<ServerInfo>>,
    manager_package: String,
    starter_dex_path: String,
}

impl ServerManager {
    pub fn new() -> Self {
        Self {
            info: Arc::new(RwLock::new(ServerInfo::default())),
            manager_package: "moe.shizuku.privileged.api".to_string(),
            starter_dex_path: "/data/local/tmp/nyshix_starter.dex".to_string(),
        }
    }

    pub fn set_package_info(&mut self, package: String, dex_path: String) {
        self.manager_package = package;
        self.starter_dex_path = dex_path;
    }

    pub async fn get_info(&self) -> ServerInfo {
        let mut info = self.info.read().await.clone();
        info.update_uptime();
        info
    }

    /// Flat JSON for the Android bridge. Enum variants stay as plain strings.
    pub async fn status_json(&self) -> String {
        let info = self.get_info().await;
        let status = match &info.status {
            ServerStatus::Stopped => "Stopped",
            ServerStatus::Starting => "Starting",
            ServerStatus::Running => "Running",
            ServerStatus::Stopping => "Stopping",
            ServerStatus::WaitingForPairing => "WaitingForPairing",
            ServerStatus::PermissionRequired => "PermissionRequired",
            ServerStatus::Error(_) => "Error",
        };
        let start_method = match info.start_method {
            StartMethod::WirelessDebugging => "Wireless Debugging",
            StartMethod::UsbAdb => "USB ADB",
            StartMethod::Root => "Root",
            StartMethod::SamsungSystemUid => "Samsung System UID",
        };
        let error_message = info.error_message.clone().or_else(|| match &info.status {
            ServerStatus::Error(message) => Some(message.clone()),
            _ => None,
        });
        serde_json::json!({
            "status": status,
            "startMethod": start_method,
            "uid": info.uid,
            "pid": info.pid,
            "version": info.version,
            "uptimeSecs": info.uptime_secs,
            "seContext": info.se_context,
            "errorMessage": error_message,
            "isRoot": info.is_root,
        })
        .to_string()
    }

    pub async fn update_status(&self, status: ServerStatus) {
        let mut info = self.info.write().await;
        info.status = status;
        if matches!(info.status, ServerStatus::Running) && info.started_at.is_none() {
            info.started_at = Some(Utc::now());
        } else if matches!(info.status, ServerStatus::Stopped | ServerStatus::Error(_)) {
            info.started_at = None;
            info.uptime_secs = 0;
        }
    }

    /// Build the app_process command to start the Nyshix daemon server
    pub fn build_starter_command(&self, pkg: &str, is_root: bool) -> String {
        let nice_name = "nyshix_server";
        if is_root {
            format!(
                "su -c 'CLASSPATH={dex} app_process /system/bin --nice-name={name} {pkg}.starter.ServiceStarter &'",
                dex = self.starter_dex_path,
                name = nice_name,
                pkg = pkg
            )
        } else {
            format!(
                "CLASSPATH={dex} app_process /system/bin --nice-name={name} {pkg}.starter.ServiceStarter &",
                dex = self.starter_dex_path,
                name = nice_name,
                pkg = pkg
            )
        }
    }

    /// Build the starter command for Samsung System UID (FOTA Agent method)
    pub fn build_samsung_uid_command(&self, pkg: &str) -> String {
        format!(
            "am start-foreground-service -a com.samsung.fotaagent.ACTION_START_UPDATE --es cmd 'CLASSPATH={dex} app_process /system/bin {pkg}.starter.ServiceStarter'",
            dex = self.starter_dex_path,
            pkg = pkg
        )
    }

    /// Probe whether an ADB transport is listening on the preferred port, the local
    /// adb server port (5037) or the legacy wireless port (5555).
    fn probe_adb_transport(preferred_port: u16) -> Option<u16> {
        let mut ports: Vec<u16> = Vec::new();
        if preferred_port > 0 {
            ports.push(preferred_port);
        }
        for port in [5037u16, 5555u16] {
            if !ports.contains(&port) {
                ports.push(port);
            }
        }

        for port in ports {
            let addr = match format!("127.0.0.1:{}", port).parse() {
                Ok(addr) => addr,
                Err(_) => continue,
            };
            if std::net::TcpStream::connect_timeout(&addr, std::time::Duration::from_millis(400)).is_ok() {
                return Some(port);
            }
        }
        None
    }

    /// Start the server with the specified method.
    ///
    /// Two-phase start: this validates the prerequisites of the chosen transport and
    /// moves the state machine to `Starting`. The state only becomes `Running` once
    /// [`ServerManager::on_server_attached`] confirms the daemon published a live Binder
    /// with its real UID/PID/SELinux context — the Rust side stays authoritative.
    pub async fn start(&self, method: StartMethod, adb_port: u16) -> NyshixResult<()> {
        let current_status = self.info.read().await.status.clone();
        if matches!(current_status, ServerStatus::Running | ServerStatus::Starting) {
            warn!("Server is already in state: {:?}", current_status);
            return Ok(());
        }

        info!(
            "Starting Nyshix server via method: {:?} (adb_port={})",
            method, adb_port
        );
        {
            let mut info = self.info.write().await;
            info.status = ServerStatus::Starting;
            info.start_method = method.clone();
            info.error_message = None;
            info.started_at = None;
            info.uptime_secs = 0;
        }

        match method {
            StartMethod::WirelessDebugging => {
                if Self::probe_adb_transport(adb_port).is_none() {
                    warn!("Wireless debugging start requested without an active ADB transport");
                    let msg = "Wireless Debugging chưa được ghép nối hoặc chưa có ADB transport hoạt động.";
                    let mut info = self.info.write().await;
                    info.status = ServerStatus::WaitingForPairing;
                    info.error_message = Some(msg.to_string());
                    return Err(NyshixError::AdbNotConnected);
                }
                // Transport is alive; wait for on_server_attached() to promote to Running.
                Ok(())
            }
            StartMethod::UsbAdb => {
                if Self::probe_adb_transport(adb_port).is_none() {
                    let msg = "Chưa nhận được kết nối USB ADB daemon.";
                    let mut info = self.info.write().await;
                    info.status = ServerStatus::Stopped;
                    info.error_message = Some(msg.to_string());
                    return Err(NyshixError::AdbNotConnected);
                }
                Ok(())
            }
            StartMethod::Root => {
                info!("Server startup requested via Root; probing su binary");
                let root_ok = std::process::Command::new("su")
                    .args(["-c", "id -u"])
                    .output()
                    .map(|out| {
                        out.status.success()
                            && String::from_utf8_lossy(&out.stdout).trim() == "0"
                    })
                    .unwrap_or(false);

                if !root_ok {
                    let msg = "Thiết bị chưa Root hoặc quyền Superuser bị từ chối.";
                    let mut info = self.info.write().await;
                    info.status = ServerStatus::Error(msg.to_string());
                    info.error_message = Some(msg.to_string());
                    return Err(NyshixError::PermissionError(msg.to_string()));
                }
                // su verified; wait for on_server_attached() to promote to Running.
                Ok(())
            }
            StartMethod::SamsungSystemUid => {
                let msg = "Samsung System UID yêu cầu dịch vụ FOTA hệ thống trên thiết bị Samsung.";
                let mut info = self.info.write().await;
                info.status = ServerStatus::Error(msg.to_string());
                info.error_message = Some(msg.to_string());
                return Err(NyshixError::ServerStartFailed(msg.to_string()));
            }
        }
    }

    /// Mark the server as running with verified UID/PID and context.
    ///
    /// Only accepts the transition from a pending start (`Starting`), so a stray call can
    /// never fabricate `Running` out of `Stopped` or `Error`.
    pub async fn on_server_attached(
        &self,
        uid: u32,
        pid: u32,
        se_context: String,
        version: String,
    ) -> NyshixResult<()> {
        let current_status = self.info.read().await.status.clone();
        if !matches!(current_status, ServerStatus::Starting) {
            warn!(
                "Rejecting server attach while in state: {:?}",
                current_status
            );
            return Err(NyshixError::InvalidStateTransition {
                from: format!("{:?}", current_status),
                to: "Running".to_string(),
            });
        }

        let mut info = self.info.write().await;
        info.status = ServerStatus::Running;
        info.uid = Some(uid);
        info.pid = Some(pid);
        info.se_context = Some(se_context);
        info.version = version;
        info.is_root = uid == 0;
        info.started_at = Some(Utc::now());
        info.uptime_secs = 0;
        info.error_message = None;
        info!("Server successfully attached with UID={}, PID={}", uid, pid);
        Ok(())
    }

    /// Stop the server
    pub async fn stop(&self) -> NyshixResult<()> {
        let current_status = self.info.read().await.status.clone();
        if matches!(current_status, ServerStatus::Stopped) {
            return Ok(());
        }

        info!("Stopping Nyshix server");
        {
            let mut info = self.info.write().await;
            info.status = ServerStatus::Stopping;
        }

        // On server dead/stopped callback:
        {
            let mut info = self.info.write().await;
            info.status = ServerStatus::Stopped;
            info.started_at = None;
            info.uptime_secs = 0;
            info.active_clients_count = 0;
            info.uid = None;
            info.pid = None;
        }

        info!("Nyshix server stopped");
        Ok(())
    }

    /// Restart the server, reusing the same transport (and ADB endpoint) as before.
    pub async fn restart(&self, adb_port: u16) -> NyshixResult<()> {
        let method = self.info.read().await.start_method.clone();
        self.stop().await?;
        tokio::time::sleep(tokio::time::Duration::from_millis(500)).await;
        self.start(method, adb_port).await?;
        Ok(())
    }

    /// Record server failure
    pub async fn on_server_crashed(&self, reason: String) {
        error!("Nyshix server crashed: {}", reason);
        let mut info = self.info.write().await;
        info.status = ServerStatus::Error(reason.clone());
        info.error_message = Some(reason);
        info.started_at = None;
        info.uptime_secs = 0;
    }
}
