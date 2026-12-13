use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use std::collections::VecDeque;
use tracing::warn;
use crate::error::{NyshixError, NyshixResult};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ShellCommandRecord {
    pub id: String,
    pub command: String,
    pub timestamp: DateTime<Utc>,
    pub exit_code: i32,
    pub stdout: String,
    pub stderr: String,
    pub execution_duration_ms: u64,
}

#[derive(Debug)]
pub struct ShellExecutor {
    max_history: usize,
    history: VecDeque<ShellCommandRecord>,
    dangerous_patterns: Vec<&'static str>,
}

impl ShellExecutor {
    pub fn new(max_history: usize) -> Self {
        Self {
            max_history,
            history: VecDeque::new(),
            dangerous_patterns: vec![
                "rm -rf /",
                "rm -rf /*",
                "dd if=",
                "mkfs",
                "format",
                "wipe",
                "flash_image",
                "> /dev/block/",
                "reboot bootloader",
                "reboot recovery",
            ],
        }
    }

    /// Check if a command contains dangerous patterns
    pub fn is_dangerous(&self, command: &str) -> bool {
        let cmd_lower = command.to_lowercase();
        self.dangerous_patterns
            .iter()
            .any(|pattern| cmd_lower.contains(pattern))
    }

    /// Validate command before execution
    pub fn validate_command(&self, command: &str, confirmed: bool) -> NyshixResult<()> {
        if self.is_dangerous(command) && !confirmed {
            warn!("Dangerous shell command blocked: {}", command);
            return Err(NyshixError::DangerousCommandBlocked(command.to_string()));
        }
        Ok(())
    }

    /// Record executed command in history
    pub fn record_execution(&mut self, record: ShellCommandRecord) {
        if self.history.len() >= self.max_history {
            self.history.pop_front();
        }
        self.history.push_back(record);
    }

    /// Get all command history
    pub fn get_history(&self) -> Vec<ShellCommandRecord> {
        self.history.iter().cloned().collect()
    }

    /// Clear command history
    pub fn clear_history(&mut self) {
        self.history.clear();
    }

    /// Get command suggestions based on prefix
    pub fn get_suggestions(&self, prefix: &str) -> Vec<String> {
        let common_commands = [
            "pm list packages",
            "pm list packages -3",
            "pm list packages -s",
            "dumpsys package",
            "dumpsys battery",
            "dumpsys display",
            "dumpsys meminfo",
            "getprop",
            "wm size",
            "wm density",
            "appops get",
            "settings get global",
            "settings get secure",
            "settings get system",
            "logcat -d",
            "ps -ef",
            "top -n 1",
            "df -h",
            "uptime",
        ];

        let mut results: Vec<String> = common_commands
            .iter()
            .filter(|cmd| cmd.starts_with(prefix))
            .map(|s| s.to_string())
            .collect();

        // Also add unique commands from user history
        for item in &self.history {
            if item.command.starts_with(prefix) && !results.contains(&item.command) {
                results.push(item.command.clone());
            }
        }

        results
    }
}
