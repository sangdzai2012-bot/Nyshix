use std::sync::Arc;
use tokio::sync::RwLock;
use tracing::{info, warn};

use super::store::{PermissionHistoryEvent, PermissionRecord, PermissionStatus, PermissionStore};
use crate::error::NyshixResult;

#[derive(Debug)]
pub struct PermissionManager {
    store: Arc<RwLock<PermissionStore>>,
}

impl PermissionManager {
    pub fn new(data_dir: String) -> Self {
        Self {
            store: Arc::new(RwLock::new(PermissionStore::new(data_dir))),
        }
    }

    /// Check if caller UID is allowed Shizuku/Nyshix privileges
    pub async fn is_uid_allowed(&self, uid: u32) -> bool {
        // UID 2000 (shell) and UID 0 (root) are always allowed
        if uid == 2000 || uid == 0 {
            return true;
        }

        let store = self.store.read().await;
        if let Some(record) = store.get_record(uid) {
            record.status == PermissionStatus::Granted
        } else {
            false
        }
    }

    /// Check the exact permission status for a UID
    pub async fn get_status(&self, uid: u32) -> PermissionStatus {
        if uid == 2000 || uid == 0 {
            return PermissionStatus::Granted;
        }
        let store = self.store.read().await;
        store
            .get_record(uid)
            .map(|r| r.status)
            .unwrap_or(PermissionStatus::Unknown)
    }

    /// Grant permission to a UID (either permanent or one-time)
    pub async fn grant_permission(
        &self,
        uid: u32,
        package_name: String,
        app_name: String,
        is_onetime: bool,
    ) -> NyshixResult<()> {
        info!(
            "Granting permission to package={}, uid={}, onetime={}",
            package_name, uid, is_onetime
        );
        let mut store = self.store.write().await;
        store.update_record(
            uid,
            package_name,
            app_name,
            PermissionStatus::Granted,
            is_onetime,
            Some("Granted by user".to_string()),
        )
    }

    /// Deny permission to a UID
    pub async fn deny_permission(
        &self,
        uid: u32,
        package_name: String,
        app_name: String,
    ) -> NyshixResult<()> {
        warn!("Denying permission to package={}, uid={}", package_name, uid);
        let mut store = self.store.write().await;
        store.update_record(
            uid,
            package_name,
            app_name,
            PermissionStatus::Denied,
            false,
            Some("Denied by user".to_string()),
        )
    }

    /// Revoke permission from a UID
    pub async fn revoke_permission(&self, uid: u32) -> NyshixResult<()> {
        let mut store = self.store.write().await;
        if let Some(record) = store.get_record(uid) {
            let pkg = record.package_name.clone();
            let app_name = record.app_name.clone();
            info!("Revoking permission from package={}, uid={}", pkg, uid);
            store.update_record(
                uid,
                pkg,
                app_name,
                PermissionStatus::Revoked,
                false,
                Some("Revoked by user".to_string()),
            )?;
        }
        Ok(())
    }

    /// Get all recorded permissions
    pub async fn get_all_records(&self) -> Vec<PermissionRecord> {
        let store = self.store.read().await;
        store.get_all_records()
    }

    /// Get records filtered by status
    pub async fn get_records_by_status(&self, status: PermissionStatus) -> Vec<PermissionRecord> {
        let store = self.store.read().await;
        store
            .get_all_records()
            .into_iter()
            .filter(|r| r.status == status)
            .collect()
    }

    /// Get audit history
    pub async fn get_history(&self) -> Vec<PermissionHistoryEvent> {
        let store = self.store.read().await;
        store.get_history().to_vec()
    }

    /// Clear all records (useful for factory reset or test)
    pub async fn clear_all(&self) -> NyshixResult<()> {
        let mut store = self.store.write().await;
        let records = store.get_all_records();
        for r in records {
            store.remove_record(r.uid)?;
        }
        Ok(())
    }
}
