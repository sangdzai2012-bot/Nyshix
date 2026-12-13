use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use tracing::{info, warn};
use crate::error::NyshixResult;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum PermissionStatus {
    Granted,
    Denied,
    Pending,
    Revoked,
    Unknown,
}

impl Default for PermissionStatus {
    fn default() -> Self {
        PermissionStatus::Unknown
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PermissionRecord {
    pub uid: u32,
    pub package_name: String,
    pub app_name: String,
    pub status: PermissionStatus,
    pub is_onetime: bool,
    pub first_requested_at: DateTime<Utc>,
    pub last_requested_at: DateTime<Utc>,
    pub last_decision_at: Option<DateTime<Utc>>,
    pub decision_note: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PermissionHistoryEvent {
    pub timestamp: DateTime<Utc>,
    pub uid: u32,
    pub package_name: String,
    pub previous_status: PermissionStatus,
    pub new_status: PermissionStatus,
    pub is_onetime: bool,
    pub reason: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct PermissionData {
    pub records: HashMap<u32, PermissionRecord>,
    pub history: Vec<PermissionHistoryEvent>,
}

#[derive(Debug)]
pub struct PermissionStore {
    file_path: PathBuf,
    data: PermissionData,
}

impl PermissionStore {
    pub fn new<P: AsRef<Path>>(data_dir: P) -> Self {
        let file_path = data_dir.as_ref().join("nyshix_permissions.json");
        let mut store = Self {
            file_path,
            data: PermissionData::default(),
        };
        if let Err(e) = store.load() {
            warn!("Could not load existing permissions, starting empty: {}", e);
        }
        store
    }

    pub fn load(&mut self) -> NyshixResult<()> {
        if self.file_path.exists() {
            let content = fs::read_to_string(&self.file_path)?;
            self.data = serde_json::from_str(&content)?;
            info!("Loaded {} permission records", self.data.records.len());
        }
        Ok(())
    }

    pub fn save(&self) -> NyshixResult<()> {
        if let Some(parent) = self.file_path.parent() {
            fs::create_dir_all(parent)?;
        }
        let json = serde_json::to_string_pretty(&self.data)?;
        fs::write(&self.file_path, json)?;
        Ok(())
    }

    pub fn get_record(&self, uid: u32) -> Option<&PermissionRecord> {
        self.data.records.get(&uid)
    }

    pub fn get_all_records(&self) -> Vec<PermissionRecord> {
        self.data.records.values().cloned().collect()
    }

    pub fn get_history(&self) -> &[PermissionHistoryEvent] {
        &self.data.history
    }

    pub fn update_record(
        &mut self,
        uid: u32,
        package_name: String,
        app_name: String,
        new_status: PermissionStatus,
        is_onetime: bool,
        note: Option<String>,
    ) -> NyshixResult<()> {
        let now = Utc::now();
        let prev_status = self
            .data
            .records
            .get(&uid)
            .map(|r| r.status)
            .unwrap_or(PermissionStatus::Unknown);

        if let Some(record) = self.data.records.get_mut(&uid) {
            record.status = new_status;
            record.is_onetime = is_onetime;
            record.last_decision_at = Some(now);
            record.decision_note = note.clone();
        } else {
            self.data.records.insert(
                uid,
                PermissionRecord {
                    uid,
                    package_name: package_name.clone(),
                    app_name,
                    status: new_status,
                    is_onetime,
                    first_requested_at: now,
                    last_requested_at: now,
                    last_decision_at: Some(now),
                    decision_note: note.clone(),
                },
            );
        }

        // Append to history
        self.data.history.push(PermissionHistoryEvent {
            timestamp: now,
            uid,
            package_name,
            previous_status: prev_status,
            new_status,
            is_onetime,
            reason: note,
        });

        // Limit history to last 500 events
        if self.data.history.len() > 500 {
            let overflow = self.data.history.len() - 500;
            self.data.history.drain(0..overflow);
        }

        self.save()?;
        Ok(())
    }

    pub fn remove_record(&mut self, uid: u32) -> NyshixResult<()> {
        self.data.records.remove(&uid);
        self.save()
    }
}
