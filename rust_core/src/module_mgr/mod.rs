use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use tracing::info;
use crate::error::{NyshixError, NyshixResult};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModuleInfo {
    pub id: String,
    pub name: String,
    pub version: String,
    pub version_code: u32,
    pub author: String,
    pub description: String,
    pub min_api: u32,
    pub enabled: bool,
    pub trusted: bool,
    pub script_entry: String,
    pub permissions_required: Vec<String>,
}

#[derive(Debug)]
pub struct ModuleManager {
    modules_dir: PathBuf,
    modules: HashMap<String, ModuleInfo>,
}

impl ModuleManager {
    pub fn new<P: AsRef<Path>>(data_dir: P) -> Self {
        let modules_dir = data_dir.as_ref().join("modules");
        let _ = fs::create_dir_all(&modules_dir);
        let mut manager = Self {
            modules_dir,
            modules: HashMap::new(),
        };
        manager.scan_modules();
        manager
    }

    pub fn scan_modules(&mut self) {
        self.modules.clear();
        if let Ok(entries) = fs::read_dir(&self.modules_dir) {
            for entry in entries.flatten() {
                let prop_file = entry.path().join("module.prop");
                if prop_file.exists() {
                    if let Ok(info) = Self::parse_module_prop(&prop_file) {
                        info!("Discovered module: {} ({})", info.name, info.id);
                        self.modules.insert(info.id.clone(), info);
                    }
                }
            }
        }
    }

    fn parse_module_prop(path: &Path) -> NyshixResult<ModuleInfo> {
        let content = fs::read_to_string(path)?;
        let mut id = String::new();
        let mut name = String::new();
        let mut version = "1.0.0".to_string();
        let mut version_code = 1;
        let mut author = "Unknown".to_string();
        let mut description = String::new();
        let mut min_api = 24;

        for line in content.lines() {
            let line = line.trim();
            if line.starts_with('#') || line.is_empty() {
                continue;
            }
            if let Some((k, v)) = line.split_once('=') {
                match k.trim() {
                    "id" => id = v.trim().to_string(),
                    "name" => name = v.trim().to_string(),
                    "version" => version = v.trim().to_string(),
                    "versionCode" => version_code = v.trim().parse().unwrap_or(1),
                    "author" => author = v.trim().to_string(),
                    "description" => description = v.trim().to_string(),
                    "minApi" => min_api = v.trim().parse().unwrap_or(24),
                    _ => {}
                }
            }
        }

        if id.is_empty() {
            return Err(NyshixError::ModuleError("Missing module id in module.prop".into()));
        }

        Ok(ModuleInfo {
            id,
            name,
            version,
            version_code,
            author,
            description,
            min_api,
            enabled: true,
            trusted: false,
            script_entry: "service.sh".to_string(),
            permissions_required: vec![],
        })
    }

    pub fn get_modules(&self) -> Vec<ModuleInfo> {
        self.modules.values().cloned().collect()
    }

    pub fn set_module_enabled(&mut self, id: &str, enabled: bool) -> NyshixResult<()> {
        if let Some(module) = self.modules.get_mut(id) {
            module.enabled = enabled;
            let disable_flag = self.modules_dir.join(id).join("disable");
            if enabled {
                let _ = fs::remove_file(disable_flag);
            } else {
                let _ = fs::File::create(disable_flag);
            }
            Ok(())
        } else {
            Err(NyshixError::ModuleError(format!("Module {} not found", id)))
        }
    }

    pub fn set_module_trusted(&mut self, id: &str, trusted: bool) -> NyshixResult<()> {
        if let Some(module) = self.modules.get_mut(id) {
            module.trusted = trusted;
            Ok(())
        } else {
            Err(NyshixError::ModuleError(format!("Module {} not found", id)))
        }
    }

    pub fn uninstall_module(&mut self, id: &str) -> NyshixResult<()> {
        if let Some(_) = self.modules.remove(id) {
            let mod_dir = self.modules_dir.join(id);
            if mod_dir.exists() {
                fs::remove_dir_all(mod_dir)?;
            }
            info!("Module {} uninstalled", id);
            Ok(())
        } else {
            Err(NyshixError::ModuleError(format!("Module {} not found", id)))
        }
    }
}
