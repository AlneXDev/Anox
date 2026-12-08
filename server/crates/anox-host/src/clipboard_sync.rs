//! Host-side clipboard sharing: one watcher, many subscribers.
//!
//! The watcher polls `GetClipboardSequenceNumber` on its own thread. That call is cheap and
//! changes exactly when the clipboard does, so there is no need to open the clipboard on a
//! timer. Each connected control session subscribes to a `watch` channel and turns a tick
//! into a `clipboard_sync` frame; nothing is pushed when nothing changed.
//!
//! **No echo.** Text the phone pushed is remembered as `written`, and the watcher consumes
//! that marker instead of sending the text straight back. Without this, every paste from the
//! phone would bounce to the phone and overwrite the user's clipboard UI.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use anox_platform::clipboard::{self, Snapshot};
use tokio::sync::watch;
use tracing::{debug, info, warn};

/// Four hundred milliseconds is invisible for a clipboard hand-off and costs almost
/// nothing: one sequence-number read while idle.
const POLL_INTERVAL: Duration = Duration::from_millis(400);

pub struct Hub {
    enabled: AtomicBool,
    latest: Mutex<Option<String>>,
    /// The last text this process wrote, waiting to be recognised by the watcher.
    written: Mutex<Option<String>>,
    tick: watch::Sender<u64>,
}

impl Hub {
    pub fn start(enabled: bool) -> Arc<Self> {
        let (tick, _) = watch::channel(0u64);
        let hub = Arc::new(Self {
            enabled: AtomicBool::new(enabled),
            latest: Mutex::new(None),
            written: Mutex::new(None),
            tick,
        });

        let watcher = Arc::clone(&hub);
        match std::thread::Builder::new()
            .name("anox-clipboard".into())
            .spawn(move || watcher.watch())
        {
            Ok(_) => {
                if enabled {
                    info!("clipboard sync enabled");
                } else {
                    info!("clipboard sync started paused");
                }
            }
            Err(err) => warn!(%err, "clipboard watcher failed to start"),
        }

        hub
    }

    pub fn enabled(&self) -> bool {
        self.enabled.load(Ordering::Relaxed)
    }

    pub fn set_enabled(&self, enabled: bool) {
        self.enabled.store(enabled, Ordering::Relaxed);
    }

    /// A receiver that fires whenever the host clipboard changed since subscription.
    pub fn subscribe(&self) -> watch::Receiver<u64> {
        self.tick.subscribe()
    }

    /// The most recent text the watcher published.
    pub fn latest(&self) -> Option<String> {
        self.latest.lock().ok().and_then(|slot| slot.clone())
    }

    /// Reads the clipboard right now, for a `clipboard_request`. Withheld and unavailable
    /// states both look like "nothing", which is the safe answer.
    pub fn current(&self) -> Option<String> {
        if !self.enabled() {
            return None;
        }
        match clipboard::snapshot() {
            Snapshot::Text(text) => {
                if let Ok(mut slot) = self.latest.lock() {
                    *slot = Some(text.clone());
                }
                Some(text)
            }
            Snapshot::Withheld => {
                debug!("clipboard request withheld by the owner");
                None
            }
            Snapshot::Empty => None,
            // Another process held the clipboard open for the instant we asked. That is not
            // the same as "the clipboard is empty", and answering blank would blank the
            // phone's scrollback. The hub already knows the last text it saw or wrote.
            Snapshot::Unavailable => self.latest(),
        }
    }

    /// Writes phone-supplied text to the PC clipboard.
    pub fn set_from_phone(&self, text: &str) -> Result<(), String> {
        if !self.enabled() {
            return Err("clipboard sync is off on the host".into());
        }
        // Mark `written` BEFORE setting clipboard so the 400ms watcher never echoes it back.
        if let Ok(mut slot) = self.written.lock() {
            *slot = Some(text.to_string());
        }
        if let Err(err) = clipboard::set_text(text) {
            if let Ok(mut slot) = self.written.lock() {
                *slot = None;
            }
            return Err(err);
        }
        if let Ok(mut slot) = self.latest.lock() {
            *slot = Some(text.to_string());
        }
        Ok(())
    }

    fn watch(self: Arc<Self>) {
        let mut last = clipboard::sequence_number();
        loop {
            std::thread::sleep(POLL_INTERVAL);
            if !self.enabled() {
                last = clipboard::sequence_number();
                continue;
            }

            let sequence = clipboard::sequence_number();
            if sequence == last {
                continue;
            }

            match clipboard::snapshot() {
                Snapshot::Text(text) => {
                    last = sequence;

                    // Recognise our own write instead of echoing it back. `take` clears
                    // the marker even when the text differs, so the next copy always wins.
                    let echoed = self
                        .written
                        .lock()
                        .ok()
                        .and_then(|mut slot| slot.take())
                        .is_some_and(|written| written == text);
                    if echoed {
                        continue;
                    }

                    if let Ok(mut slot) = self.latest.lock() {
                        *slot = Some(text);
                    }
                    self.publish();
                }
                Snapshot::Empty | Snapshot::Withheld => {
                    // A change happened, but there is nothing the phone may see. Drop the
                    // cached text too: answering a later request with a copy the user has
                    // already replaced would be worse than answering nothing.
                    last = sequence;
                    if let Ok(mut slot) = self.latest.lock() {
                        *slot = None;
                    }
                }
                Snapshot::Unavailable => {
                    // Another process held the clipboard open. Leave `last` alone so the
                    // next tick tries the same change again.
                }
            }
        }
    }

    fn publish(&self) {
        let next = self.tick.borrow().wrapping_add(1);
        let _ = self.tick.send_replace(next);
    }
}
