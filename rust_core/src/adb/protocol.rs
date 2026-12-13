use serde::{Deserialize, Serialize};
use std::fmt;

/// ADB protocol message prefixes (as used in the ADB wire protocol).
/// The ADB daemon communicates over TCP port 5037 using a simple text protocol.
/// Each request is: 4-hex-digit length prefix + payload.
/// Responses start with OKAY or FAIL followed by data.
const ADB_HEADER_LENGTH: usize = 4;

/// Encodes a payload into ADB wire format: 4-hex-digit length prefix + payload.
pub fn encode_message(payload: &str) -> Vec<u8> {
    let length = payload.len();
    let header = format!("{:04X}", length);
    let mut buf = Vec::with_capacity(ADB_HEADER_LENGTH + length);
    buf.extend_from_slice(header.as_bytes());
    buf.extend_from_slice(payload.as_bytes());
    buf
}

/// Decodes a 4-hex-digit length prefix from a byte slice, returning the
/// expected payload length.
pub fn decode_length(header: &[u8; 4]) -> Result<usize, crate::error::NyshixError> {
    let s = std::str::from_utf8(header)
        .map_err(|e| crate::error::NyshixError::AdbProtocolError(e.to_string()))?;
    usize::from_str_radix(s, 16)
        .map_err(|e| crate::error::NyshixError::AdbProtocolError(e.to_string()))
}

/// ADB response status.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum AdbStatus {
    Okay,
    Fail,
}

impl AdbStatus {
    pub fn from_bytes(b: &[u8]) -> Result<Self, crate::error::NyshixError> {
        match b {
            b"OKAY" => Ok(Self::Okay),
            b"FAIL" => Ok(Self::Fail),
            _ => Err(crate::error::NyshixError::AdbProtocolError(format!(
                "unknown status: {:?}",
                String::from_utf8_lossy(b)
            ))),
        }
    }
}

/// A parsed ADB daemon response.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AdbMessage {
    pub status: AdbStatus,
    pub payload: String,
}

impl fmt::Display for AdbMessage {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{:?}: {}", self.status, self.payload)
    }
}

/// High-level ADB commands that the client can issue.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub enum AdbCommand {
    /// host:version — query daemon version
    Version,
    /// host:devices — list connected devices
    Devices,
    /// host:transport:<serial> — switch to a device
    Transport(String),
    /// shell:<cmd> — run a shell command on the selected device
    Shell(String),
    /// host:connect:<host>:<port> — connect to a device over TCP
    Connect { host: String, port: u16 },
    /// host:disconnect:<host>:<port> — disconnect a TCP device
    Disconnect { host: String, port: u16 },
    /// host:forward:tcp:<local>;tcp:<remote> — port forwarding
    Forward { local: u16, remote: u16 },
    /// host:kill — kill the ADB server
    Kill,
    /// raw command string
    Raw(String),
}

impl AdbCommand {
    /// Serialise to the wire-protocol payload (without length header).
    pub fn to_payload(&self) -> String {
        match self {
            Self::Version => "host:version".to_string(),
            Self::Devices => "host:devices".to_string(),
            Self::Transport(serial) => format!("host:transport:{}", serial),
            Self::Shell(cmd) => format!("shell:{}", cmd),
            Self::Connect { host, port } => format!("host:connect:{}:{}", host, port),
            Self::Disconnect { host, port } => format!("host:disconnect:{}:{}", host, port),
            Self::Forward { local, remote } => {
                format!("host:forward:tcp:{};tcp:{}", local, remote)
            }
            Self::Kill => "host:kill".to_string(),
            Self::Raw(s) => s.clone(),
        }
    }

    /// Encode the command into the full wire-format bytes.
    pub fn encode(&self) -> Vec<u8> {
        encode_message(&self.to_payload())
    }
}

/// Parses the raw bytes returned by the ADB daemon into an `AdbMessage`.
/// Expects at least 4 bytes of status (OKAY/FAIL).
pub fn parse_response(data: &[u8]) -> Result<AdbMessage, crate::error::NyshixError> {
    if data.len() < 4 {
        return Err(crate::error::NyshixError::AdbProtocolError(
            "response too short".into(),
        ));
    }
    let status = AdbStatus::from_bytes(&data[..4])?;
    let payload = if data.len() > 4 {
        // After the status there may be a 4-hex length prefix or raw data.
        // Try to decode length; if it fails, treat the rest as raw payload.
        if data.len() >= 8 {
            if let Ok(len) = decode_length(data[4..8].try_into().unwrap_or(&[0u8; 4])) {
                let start = 8;
                let end = (start + len).min(data.len());
                String::from_utf8_lossy(&data[start..end]).into_owned()
            } else {
                String::from_utf8_lossy(&data[4..]).into_owned()
            }
        } else {
            String::from_utf8_lossy(&data[4..]).into_owned()
        }
    } else {
        String::new()
    };

    Ok(AdbMessage { status, payload })
}

/// Parse `host:devices` output into a list of (serial, state) pairs.
pub fn parse_device_list(raw: &str) -> Vec<(String, String)> {
    raw.lines()
        .filter_map(|line| {
            let line = line.trim();
            if line.is_empty() {
                return None;
            }
            let mut parts = line.splitn(2, '\t');
            let serial = parts.next()?.trim().to_string();
            let state = parts.next().unwrap_or("unknown").trim().to_string();
            Some((serial, state))
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_encode_message() {
        let encoded = encode_message("host:version");
        assert_eq!(&encoded[..4], b"000C");
        assert_eq!(&encoded[4..], b"host:version");
    }

    #[test]
    fn test_decode_length() {
        assert_eq!(decode_length(b"000C").unwrap(), 12);
        assert_eq!(decode_length(b"00FF").unwrap(), 255);
    }

    #[test]
    fn test_command_encode() {
        let cmd = AdbCommand::Version;
        let bytes = cmd.encode();
        assert_eq!(bytes, encode_message("host:version"));
    }

    #[test]
    fn test_parse_device_list() {
        let raw = "emulator-5554\tdevice\n192.168.1.100:5555\tdevice\n";
        let devices = parse_device_list(raw);
        assert_eq!(devices.len(), 2);
        assert_eq!(devices[0].0, "emulator-5554");
        assert_eq!(devices[1].1, "device");
    }
}
