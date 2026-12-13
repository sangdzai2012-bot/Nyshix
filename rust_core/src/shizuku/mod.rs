//! Shizuku-compatible server state.
//!
//! The privileged Binder endpoint itself has to live in the shell-UID starter process
//! (see `starter/src/.../ShizukuBridge.java`): only UID 2000 may call a Shizuku client's
//! `content://<pkg>.shizuku` provider, and `android.os.Binder` objects only exist inside a
//! Java runtime. This module owns the *policy* that endpoint applies, so the decision
//! about who is allowed is made here (and therefore backed by the permission store in
//! [`crate::permission`]) instead of being duplicated in Java.
//!
//! Layout of the wire protocol below mirrors `moe.shizuku.server.IShizukuService` from
//! Shizuku-API (`SERVER_VERSION` 13, patch 6) — see
//! https://github.com/RikkaApps/Shizuku-API/blob/master/aidl/src/main/aidl/moe/shizuku/server/IShizukuService.aidl

use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use tracing::info;

/// `ShizukuApiConstants.SERVER_VERSION`
pub const SERVER_VERSION: i32 = 13;
/// `ShizukuApiConstants.SERVER_PATCH_VERSION`
pub const SERVER_PATCH_VERSION: i32 = 6;
/// The UID the Shizuku server always runs as (adb shell).
pub const SERVER_UID: u32 = 2000;

pub const SERVICE_DESCRIPTOR: &str = "moe.shizuku.server.IShizukuService";
pub const APPLICATION_DESCRIPTOR: &str = "moe.shizuku.server.IShizukuApplication";

/// Runtime permission a Shizuku-API app declares to be a client.
pub const CLIENT_PERMISSION: &str = "moe.shizuku.manager.permission.API_V23";
/// Suffix of the client `ContentProvider` that receives the server Binder.
pub const PROVIDER_SUFFIX: &str = ".shizuku";

/// A Shizuku-API client that called `attachApplication`.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ClientRecord {
    pub uid: u32,
    pub pid: u32,
    pub package: String,
    pub api_version: i32,
    pub allowed: bool,
}

#[derive(Debug, Clone)]
struct PendingRequest {
    uid: u32,
    pid: u32,
    package: String,
}

/// Tracks attached clients and outstanding permission requests.
///
/// The server endpoint in the starter asks through the engine for every decision, so a
/// grant made in the Nyshix UI is visible to already-attached clients immediately.
#[derive(Debug, Default)]
pub struct ShizukuServer {
    clients: HashMap<u32, Vec<ClientRecord>>,
    pending: HashMap<(u32, i32), PendingRequest>,
}

impl ShizukuServer {
    pub fn new() -> Self {
        Self::default()
    }

    /// Register/replace the client for `(uid, pid)` and cache the current decision.
    pub fn attach(
        &mut self,
        uid: u32,
        pid: u32,
        package: String,
        api_version: i32,
        allowed: bool,
    ) -> ClientRecord {
        let record = ClientRecord {
            uid,
            pid,
            package,
            api_version,
            allowed,
        };
        let entry = self.clients.entry(uid).or_default();
        entry.retain(|c| c.pid != pid);
        entry.push(record.clone());
        info!(
            "Shizuku client attached: uid={} pid={} package={} api={} allowed={}",
            uid, pid, record.package, api_version, allowed
        );
        record
    }

    /// Drop every client belonging to a dead process.
    pub fn detach(&mut self, pid: u32) {
        for clients in self.clients.values_mut() {
            clients.retain(|c| c.pid != pid);
        }
        self.clients.retain(|_, clients| !clients.is_empty());
    }

    pub fn clients(&self) -> Vec<ClientRecord> {
        self.clients.values().flatten().cloned().collect()
    }

    pub fn clients_for(&self, uid: u32) -> Vec<ClientRecord> {
        self.clients.get(&uid).cloned().unwrap_or_default()
    }

    /// Remember that `uid` asked for permission; the answer arrives from the UI.
    pub fn request(&mut self, uid: u32, pid: u32, package: String, request_code: i32) {
        info!(
            "Shizuku permission requested: uid={} pid={} package={} requestCode={}",
            uid, pid, package, request_code
        );
        self.pending.insert(
            (uid, request_code),
            PendingRequest {
                uid,
                pid,
                package,
            },
        );
    }

    pub fn take_pending(&mut self, uid: u32, request_code: i32) -> Option<ClientRecord> {
        self.pending.remove(&(uid, request_code)).map(|p| ClientRecord {
            uid: p.uid,
            pid: p.pid,
            package: p.package,
            api_version: SERVER_VERSION,
            allowed: false,
        })
    }

    /// Apply a user decision. Returns the affected clients so the caller can push
    /// `bindApplication` / `dispatchRequestPermissionResult` to each of them.
    pub fn resolve(&mut self, uid: u32, request_code: i32, granted: bool) -> Vec<ClientRecord> {
        self.pending.remove(&(uid, request_code));
        let clients = self.clients.entry(uid).or_default();
        for client in clients.iter_mut() {
            client.allowed = granted;
        }
        info!(
            "Shizuku permission resolved: uid={} requestCode={} granted={} clients={}",
            uid,
            request_code,
            granted,
            clients.len()
        );
        clients.clone()
    }

    /// Update the cached decision without a pending request (UI grant/revoke).
    pub fn set_allowed(&mut self, uid: u32, granted: bool) -> Vec<ClientRecord> {
        let clients = self.clients.entry(uid).or_default();
        for client in clients.iter_mut() {
            client.allowed = granted;
        }
        clients.clone()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn attach_is_idempotent_per_pid() {
        let mut server = ShizukuServer::new();
        server.attach(10321, 100, "com.darkskin.app".into(), 13, false);
        server.attach(10321, 100, "com.darkskin.app".into(), 13, true);
        assert_eq!(server.clients_for(10321).len(), 1);
        assert!(server.clients_for(10321)[0].allowed);
    }

    #[test]
    fn resolve_updates_every_process_of_a_uid() {
        let mut server = ShizukuServer::new();
        server.attach(10321, 100, "com.darkskin.app".into(), 13, false);
        server.attach(10321, 101, "com.darkskin.app".into(), 13, false);
        let clients = server.resolve(10321, 7, true);
        assert_eq!(clients.len(), 2);
        assert!(clients.iter().all(|c| c.allowed));
        assert!(server.clients_for(10321).iter().all(|c| c.allowed));
    }

    #[test]
    fn detach_removes_dead_process() {
        let mut server = ShizukuServer::new();
        server.attach(10321, 100, "com.darkskin.app".into(), 13, true);
        server.attach(10321, 101, "com.darkskin.app".into(), 13, true);
        server.detach(100);
        let clients = server.clients_for(10321);
        assert_eq!(clients.len(), 1);
        assert_eq!(clients[0].pid, 101);
    }
}
