use crate::error::{NyshixError, NyshixResult};
use serde::{Deserialize, Serialize};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;
use tracing::{debug, error, info, warn};

use super::protocol::{self, AdbCommand, AdbMessage, AdbStatus};

/// Connection state of the ADB client.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum ConnectionState {
    Disconnected,
    Connecting,
    Connected,
    Error(String),
}

/// Represents a connected ADB device.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AdbDevice {
    pub serial: String,
    pub state: String,
}

/// ADB client that communicates with the local ADB daemon via TCP (default port 5037).
#[derive(Debug)]
pub struct AdbClient {
    host: String,
    port: u16,
    connection_state: ConnectionState,
    selected_device: Option<String>,
    reconnect_attempts: u32,
    max_reconnect_attempts: u32,
}

impl AdbClient {
    pub fn new() -> Self {
        Self {
            host: "127.0.0.1".to_string(),
            port: 5037,
            connection_state: ConnectionState::Disconnected,
            selected_device: None,
            reconnect_attempts: 0,
            max_reconnect_attempts: 5,
        }
    }

    pub fn with_address(host: String, port: u16) -> Self {
        Self {
            host,
            port,
            connection_state: ConnectionState::Disconnected,
            selected_device: None,
            reconnect_attempts: 0,
            max_reconnect_attempts: 5,
        }
    }

    pub fn connection_state(&self) -> &ConnectionState {
        &self.connection_state
    }

    pub fn selected_device(&self) -> Option<&str> {
        self.selected_device.as_deref()
    }

    pub fn set_max_reconnect_attempts(&mut self, n: u32) {
        self.max_reconnect_attempts = n;
    }

    // ── low-level transport ──

    /// Open a fresh TCP connection to the ADB daemon and send a single command.
    async fn send_command(&mut self, cmd: &AdbCommand) -> NyshixResult<AdbMessage> {
        self.connection_state = ConnectionState::Connecting;
        let addr = format!("{}:{}", self.host, self.port);
        debug!("ADB connecting to {}", addr);

        let mut stream = TcpStream::connect(&addr).await.map_err(|e| {
            self.connection_state = ConnectionState::Error(e.to_string());
            NyshixError::AdbConnectionFailed(format!("{}: {}", addr, e))
        })?;

        self.connection_state = ConnectionState::Connected;
        self.reconnect_attempts = 0;

        let wire = cmd.encode();
        stream.write_all(&wire).await.map_err(|e| {
            NyshixError::AdbCommandFailed(format!("write failed: {}", e))
        })?;

        // Read the 4-byte status
        let mut status_buf = [0u8; 4];
        stream.read_exact(&mut status_buf).await.map_err(|e| {
            NyshixError::AdbProtocolError(format!("status read failed: {}", e))
        })?;

        let status = AdbStatus::from_bytes(&status_buf)?;

        // Try to read a length-prefixed payload
        let payload = self.read_payload(&mut stream).await.unwrap_or_default();

        if status == AdbStatus::Fail {
            return Err(NyshixError::AdbCommandFailed(payload));
        }

        Ok(AdbMessage { status, payload })
    }

    /// Read a length-prefixed (or raw until EOF) payload from the stream.
    async fn read_payload(&self, stream: &mut TcpStream) -> NyshixResult<String> {
        let mut len_buf = [0u8; 4];
        match stream.read_exact(&mut len_buf).await {
            Ok(_) => {
                if let Ok(len) = protocol::decode_length(&len_buf) {
                    let mut data = vec![0u8; len];
                    stream.read_exact(&mut data).await.map_err(|e| {
                        NyshixError::AdbProtocolError(format!("payload read failed: {}", e))
                    })?;
                    Ok(String::from_utf8_lossy(&data).into_owned())
                } else {
                    // Not a valid hex length — read the rest as raw data
                    let mut buf = Vec::from(len_buf.as_slice());
                    stream.read_to_end(&mut buf).await.map_err(|e| {
                        NyshixError::AdbProtocolError(format!("raw read failed: {}", e))
                    })?;
                    Ok(String::from_utf8_lossy(&buf).into_owned())
                }
            }
            Err(_) => Ok(String::new()),
        }
    }

    /// Read raw output until EOF (used for shell commands that stream output).
    async fn read_raw_until_eof(&self, stream: &mut TcpStream) -> NyshixResult<String> {
        let mut buf = Vec::with_capacity(4096);
        stream.read_to_end(&mut buf).await.map_err(|e| {
            NyshixError::AdbProtocolError(format!("raw read failed: {}", e))
        })?;
        Ok(String::from_utf8_lossy(&buf).into_owned())
    }

    // ── public API ──

    /// Query the ADB daemon version.
    pub async fn version(&mut self) -> NyshixResult<String> {
        let msg = self.send_command(&AdbCommand::Version).await?;
        // The version payload is a 4-hex-digit number
        let version_num = u32::from_str_radix(msg.payload.trim(), 16).unwrap_or(0);
        Ok(format!("1.0.{}", version_num))
    }

    /// List connected devices.
    pub async fn list_devices(&mut self) -> NyshixResult<Vec<AdbDevice>> {
        let msg = self.send_command(&AdbCommand::Devices).await?;
        let pairs = protocol::parse_device_list(&msg.payload);
        Ok(pairs
            .into_iter()
            .map(|(serial, state)| AdbDevice { serial, state })
            .collect())
    }

    /// Select a device by serial for subsequent operations.
    pub fn select_device(&mut self, serial: String) {
        info!("ADB: selected device {}", serial);
        self.selected_device = Some(serial);
    }

    /// Execute a shell command on the currently selected device.
    /// Opens a new connection per command (stateless, matches the ADB protocol).
    pub async fn shell(&mut self, command: &str) -> NyshixResult<String> {
        let serial = self
            .selected_device
            .clone()
            .ok_or(NyshixError::AdbNotConnected)?;

        // First, switch transport to the device
        let addr = format!("{}:{}", self.host, self.port);
        let mut stream = TcpStream::connect(&addr).await.map_err(|e| {
            NyshixError::AdbConnectionFailed(format!("{}: {}", addr, e))
        })?;

        // Send transport command
        let transport = AdbCommand::Transport(serial);
        stream.write_all(&transport.encode()).await.map_err(|e| {
            NyshixError::AdbCommandFailed(format!("transport write: {}", e))
        })?;

        let mut status_buf = [0u8; 4];
        stream.read_exact(&mut status_buf).await.map_err(|e| {
            NyshixError::AdbProtocolError(format!("transport status read: {}", e))
        })?;
        let status = AdbStatus::from_bytes(&status_buf)?;
        if status == AdbStatus::Fail {
            let err = self.read_payload(&mut stream).await.unwrap_or_default();
            return Err(NyshixError::AdbCommandFailed(format!(
                "transport failed: {}",
                err
            )));
        }

        // Now send the shell command
        let shell_cmd = AdbCommand::Shell(command.to_string());
        stream.write_all(&shell_cmd.encode()).await.map_err(|e| {
            NyshixError::AdbCommandFailed(format!("shell write: {}", e))
        })?;

        let mut shell_status = [0u8; 4];
        stream
            .read_exact(&mut shell_status)
            .await
            .map_err(|e| {
                NyshixError::AdbProtocolError(format!("shell status read: {}", e))
            })?;

        let s = AdbStatus::from_bytes(&shell_status)?;
        if s == AdbStatus::Fail {
            let err = self.read_payload(&mut stream).await.unwrap_or_default();
            return Err(NyshixError::AdbCommandFailed(err));
        }

        // Read shell output until EOF
        let output = self.read_raw_until_eof(&mut stream).await?;
        Ok(output)
    }

    /// Connect to a device over TCP (wireless ADB).
    pub async fn connect_device(&mut self, host: &str, port: u16) -> NyshixResult<String> {
        let cmd = AdbCommand::Connect {
            host: host.to_string(),
            port,
        };
        let msg = self.send_command(&cmd).await?;
        info!("ADB connect: {}", msg.payload);
        Ok(msg.payload)
    }

    /// Disconnect a TCP device.
    pub async fn disconnect_device(&mut self, host: &str, port: u16) -> NyshixResult<String> {
        let cmd = AdbCommand::Disconnect {
            host: host.to_string(),
            port,
        };
        let msg = self.send_command(&cmd).await?;
        info!("ADB disconnect: {}", msg.payload);
        Ok(msg.payload)
    }

    /// Set up port forwarding.
    pub async fn forward(&mut self, local: u16, remote: u16) -> NyshixResult<String> {
        let cmd = AdbCommand::Forward { local, remote };
        let msg = self.send_command(&cmd).await?;
        Ok(msg.payload)
    }

    /// Auto-reconnect with exponential backoff.
    pub async fn auto_reconnect(&mut self) -> NyshixResult<()> {
        while self.reconnect_attempts < self.max_reconnect_attempts {
            self.reconnect_attempts += 1;
            let delay_ms = 1000u64 * 2u64.pow(self.reconnect_attempts.min(6));
            warn!(
                "ADB auto-reconnect attempt {}/{} in {}ms",
                self.reconnect_attempts, self.max_reconnect_attempts, delay_ms
            );
            tokio::time::sleep(tokio::time::Duration::from_millis(delay_ms)).await;

            match self.send_command(&AdbCommand::Version).await {
                Ok(_) => {
                    info!("ADB reconnected successfully");
                    self.reconnect_attempts = 0;
                    self.connection_state = ConnectionState::Connected;
                    return Ok(());
                }
                Err(e) => {
                    error!("ADB reconnect attempt {} failed: {}", self.reconnect_attempts, e);
                }
            }
        }
        self.connection_state = ConnectionState::Error("max reconnect attempts reached".into());
        Err(NyshixError::AdbConnectionFailed(
            "max reconnect attempts exceeded".into(),
        ))
    }

    /// Check if the ADB daemon is reachable.
    pub async fn ping(&mut self) -> bool {
        self.send_command(&AdbCommand::Version).await.is_ok()
    }
}
