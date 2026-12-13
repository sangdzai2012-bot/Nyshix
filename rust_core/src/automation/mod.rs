use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use tracing::info;
use uuid::Uuid;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub enum TriggerType {
    DeviceBoot,
    UserUnlocked,
    ServerCrashed,
    AdbConnected,
    AdbDisconnected,
    WirelessDebuggingEnabled,
    PermissionRequested { package_name: String },
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub enum ActionType {
    StartServer,
    StopServer,
    RestartServer,
    SendNotification { title: String, message: String },
    ExecuteShellCommand { command: String },
    GrantPermission { package_name: String },
    RevokePermission { package_name: String },
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AutomationRule {
    pub id: String,
    pub name: String,
    pub description: String,
    pub enabled: bool,
    pub trigger: TriggerType,
    pub actions: Vec<ActionType>,
    pub created_at: DateTime<Utc>,
    pub last_triggered_at: Option<DateTime<Utc>>,
    pub trigger_count: u64,
}

#[derive(Debug, Default)]
pub struct AutomationEngine {
    rules: HashMap<String, AutomationRule>,
}

impl AutomationEngine {
    pub fn new() -> Self {
        let mut engine = Self {
            rules: HashMap::new(),
        };
        // Add default auto-recovery rule
        engine.add_default_rules();
        engine
    }

    fn add_default_rules(&mut self) {
        let auto_recover = AutomationRule {
            id: Uuid::new_v4().to_string(),
            name: "Auto-Recover Server".to_string(),
            description: "Automatically restarts the server if it crashes".to_string(),
            enabled: true,
            trigger: TriggerType::ServerCrashed,
            actions: vec![
                ActionType::SendNotification {
                    title: "Nyshix Server Crashed".to_string(),
                    message: "Attempting automatic recovery...".to_string(),
                },
                ActionType::RestartServer,
            ],
            created_at: Utc::now(),
            last_triggered_at: None,
            trigger_count: 0,
        };
        self.rules.insert(auto_recover.id.clone(), auto_recover);
    }

    pub fn get_rules(&self) -> Vec<AutomationRule> {
        self.rules.values().cloned().collect()
    }

    pub fn add_rule(&mut self, mut rule: AutomationRule) -> String {
        if rule.id.is_empty() {
            rule.id = Uuid::new_v4().to_string();
        }
        let id = rule.id.clone();
        self.rules.insert(id.clone(), rule);
        id
    }

    pub fn remove_rule(&mut self, id: &str) -> bool {
        self.rules.remove(id).is_some()
    }

    pub fn set_rule_enabled(&mut self, id: &str, enabled: bool) -> bool {
        if let Some(rule) = self.rules.get_mut(id) {
            rule.enabled = enabled;
            true
        } else {
            false
        }
    }

    /// Match an incoming event and return list of actions to execute
    pub fn on_event(&mut self, event: &TriggerType) -> Vec<ActionType> {
        let mut triggered_actions = Vec::new();
        let now = Utc::now();

        for rule in self.rules.values_mut() {
            if rule.enabled && &rule.trigger == event {
                info!("Automation rule triggered: {}", rule.name);
                rule.last_triggered_at = Some(now);
                rule.trigger_count += 1;
                triggered_actions.extend(rule.actions.clone());
            }
        }

        triggered_actions
    }
}
