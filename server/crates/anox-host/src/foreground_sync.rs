//! Host-side foreground-window tracking: one poller, many subscribers.
//!
//! A dedicated thread samples the foreground window every 350 ms and publishes only when
//! the executable or the title actually changed. Each connected control session subscribes
//! to a `watch` channel and turns a tick into a `foreground_app` frame, so every client sees
//! the same change without any polling in the connection handler. Repeated samples are
//! debounced here, before they reach the channel.

use std::sync::{Arc, Mutex};
use std::time::Duration;

use anox_platform::foreground::{self, ForegroundApp};
use tokio::sync::watch;
use tracing::{info, warn};

/// Fast enough that the phone sees a window switch immediately, cheap enough to run forever.
const POLL_INTERVAL: Duration = Duration::from_millis(350);

pub struct Hub {
    latest: Mutex<Option<ForegroundApp>>,
    tick: watch::Sender<u64>,
}

impl Hub {
    /// Starts the watcher. A machine without an interactive desktop simply never publishes.
    pub fn start() -> Arc<Self> {
        let (tick, _) = watch::channel(0u64);
        let hub = Arc::new(Self {
            latest: Mutex::new(None),
            tick,
        });

        let watcher = Arc::clone(&hub);
        match std::thread::Builder::new()
            .name("anox-foreground".into())
            .spawn(move || watcher.watch())
        {
            Ok(_) => info!("foreground app watcher enabled"),
            Err(err) => warn!(%err, "foreground watcher failed to start"),
        }

        hub
    }

    /// A receiver that fires whenever the foreground app changed since subscription.
    pub fn subscribe(&self) -> watch::Receiver<u64> {
        self.tick.subscribe()
    }

    /// The most recently published foreground app, if the desktop has provided one.
    pub fn latest(&self) -> Option<ForegroundApp> {
        self.latest.lock().ok().and_then(|slot| slot.clone())
    }

    fn watch(self: Arc<Self>) {
        let mut last: Option<ForegroundApp> = None;
        loop {
            std::thread::sleep(POLL_INTERVAL);

            // A missing desktop is not an event: keep the last known value and try again.
            let Some(app) = foreground::foreground_app() else {
                continue;
            };
            if last.as_ref() == Some(&app) {
                continue;
            }

            last = Some(app.clone());
            if let Ok(mut slot) = self.latest.lock() {
                *slot = Some(app);
            }
            let next = self.tick.borrow().wrapping_add(1);
            let _ = self.tick.send_replace(next);
        }
    }
}
