use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tracing::{error, info, warn};

#[derive(Debug, Clone)]
pub struct WatchdogConfig {
    pub enabled: bool,
    pub check_interval_secs: u64,
    pub max_retries: u32,
    pub base_backoff_secs: u64,
    pub max_backoff_secs: u64,
}

impl Default for WatchdogConfig {
    fn default() -> Self {
        Self {
            enabled: true,
            check_interval_secs: 5,
            max_retries: 5,
            base_backoff_secs: 2,
            max_backoff_secs: 300,
        }
    }
}

#[derive(Debug)]
pub struct Watchdog {
    config: WatchdogConfig,
    is_running: Arc<AtomicBool>,
    consecutive_failures: Arc<AtomicU32>,
    last_check_ok: Arc<AtomicBool>,
}

impl Watchdog {
    pub fn new(config: WatchdogConfig) -> Self {
        Self {
            config,
            is_running: Arc::new(AtomicBool::new(false)),
            consecutive_failures: Arc::new(AtomicU32::new(0)),
            last_check_ok: Arc::new(AtomicBool::new(true)),
        }
    }

    pub fn is_enabled(&self) -> bool {
        self.config.enabled
    }

    pub fn is_running(&self) -> bool {
        self.is_running.load(Ordering::SeqCst)
    }

    pub fn record_success(&self) {
        self.consecutive_failures.store(0, Ordering::SeqCst);
        self.last_check_ok.store(true, Ordering::SeqCst);
    }

    /// Record a failure and calculate current backoff duration
    pub fn record_failure(&self) -> Option<Duration> {
        let failures = self.consecutive_failures.fetch_add(1, Ordering::SeqCst) + 1;
        self.last_check_ok.store(false, Ordering::SeqCst);

        warn!(
            "Watchdog recorded failure #{} (max={})",
            failures, self.config.max_retries
        );

        if failures > self.config.max_retries {
            error!(
                "Watchdog exceeded maximum retry limit of {} attempts. Halting auto-restart.",
                self.config.max_retries
            );
            return None;
        }

        // Exponential backoff: base * 2^(failures - 1)
        let multiplier = 1u64.checked_shl(failures.saturating_sub(1)).unwrap_or(u64::MAX);
        let backoff_secs = self
            .config
            .base_backoff_secs
            .saturating_mul(multiplier)
            .min(self.config.max_backoff_secs);

        info!("Watchdog scheduling recovery attempt in {} seconds", backoff_secs);
        Some(Duration::from_secs(backoff_secs))
    }

    pub fn get_failure_count(&self) -> u32 {
        self.consecutive_failures.load(Ordering::SeqCst)
    }

    pub fn reset(&self) {
        self.consecutive_failures.store(0, Ordering::SeqCst);
        self.last_check_ok.store(true, Ordering::SeqCst);
    }
}
