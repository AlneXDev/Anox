//! Host-side session state: persistent host identity, pair code, trusted device tokens,
//! per-IP pairing rate limiting, ephemeral ECDH key exchange, and live UDP decryption.

use std::collections::{HashMap, VecDeque};
use std::fs;
use std::net::IpAddr;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use anyhow::{Context, Result};
use base64::Engine;
use base64::engine::general_purpose::{STANDARD as BASE64, URL_SAFE_NO_PAD};
use anox_net::crypto::{
    self, Cipher, Identity, ReplayWindow, SALT_LEN, SessionKeys, constant_time_eq,
    parse_public_key, sha256_hex,
};
use anox_net::ipc::DaemonEvent;
use tokio::sync::Notify;
use tracing::{info, warn};

/// Ambiguous characters removed: no O/0, I/1, S/5.
const CODE_ALPHABET: &[u8] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

const MAX_FREE_FAILURES: u32 = 5;
const MAX_COOLDOWN_SECS: u64 = 30;

fn random_code() -> String {
    let mut bytes = [0u8; 6];
    if getrandom::fill(&mut bytes).is_err() {
        return "ANOX12".to_string();
    }
    let mut out = String::with_capacity(7);
    for (index, byte) in bytes.iter().enumerate() {
        if index == 3 {
            out.push('-');
        }
        out.push(CODE_ALPHABET[*byte as usize % CODE_ALPHABET.len()] as char);
    }
    out
}

/// Compares without short-circuiting, so a wrong code cannot be probed by timing.
fn code_matches(expected: &str, actual: &str) -> bool {
    constant_time_eq(expected.as_bytes(), actual.as_bytes())
}

struct Session {
    cipher: Cipher,
    window: ReplayWindow,
    device_id: Option<String>,
}

#[derive(Debug, Default)]
struct FailRecord {
    consecutive: u32,
    blocked_until: Option<Instant>,
}

pub struct HostState {
    identity: Identity,
    host_pin: String,
    pub host_name: String,
    pair_code: Mutex<String>,
    pub input_port: u16,
    started_at: Instant,
    trusted_path: Option<PathBuf>,
    trusted: Mutex<HashMap<String, String>>,
    rate_limits: Mutex<HashMap<IpAddr, FailRecord>>,
    pairing_locked: AtomicBool,
    failed_attempts: AtomicU32,
    edge_wrap: AtomicBool,
    session_seq: AtomicU64,
    active_gen: AtomicU64,
    connected_peer: Mutex<Option<String>>,
    disconnect_notify: Arc<Notify>,
    /// A single active session. Multi-device comes later; for now the newest pairing wins.
    session: Mutex<Option<Session>>,
    events: Mutex<VecDeque<DaemonEvent>>,
}

/// What the client needs to finish pairing.
pub struct PairGrant {
    pub host_pubkey: String,
    pub host_pin: String,
    pub salt_b64: String,
    pub nonce_prefix: u32,
    pub trust_token: Option<String>,
}

impl HostState {
    pub fn new(host_name: String, input_port: u16, pair_code: Option<String>) -> Result<Self> {
        let data_dir = state_dir();
        let identity = load_or_create_identity(data_dir.as_deref())
            .context("initialising host identity")?;
        let host_pin = identity.pin();
        let trusted_path = data_dir.as_ref().map(|d| d.join("trusted.json"));
        let trusted = trusted_path
            .as_deref()
            .map(load_trusted)
            .unwrap_or_default();
        let pair_code = pair_code.unwrap_or_else(random_code);

        let mut initial_events = VecDeque::with_capacity(80);
        initial_events.push_back(DaemonEvent {
            timestamp_secs: unix_now_secs(),
            level: "info".to_string(),
            message: format!("Host daemon initialized ({})", pair_code),
        });

        Ok(Self {
            identity,
            host_pin,
            host_name,
            pair_code: Mutex::new(pair_code),
            input_port,
            started_at: Instant::now(),
            trusted_path,
            trusted: Mutex::new(trusted),
            rate_limits: Mutex::new(HashMap::new()),
            pairing_locked: AtomicBool::new(false),
            failed_attempts: AtomicU32::new(0),
            edge_wrap: AtomicBool::new(false),
            session_seq: AtomicU64::new(0),
            active_gen: AtomicU64::new(0),
            connected_peer: Mutex::new(None),
            disconnect_notify: Arc::new(Notify::new()),
            session: Mutex::new(None),
            events: Mutex::new(initial_events),
        })
    }

    pub fn uptime_secs(&self) -> u64 {
        self.started_at.elapsed().as_secs()
    }

    pub fn push_event(&self, level: &str, message: impl Into<String>) {
        let Ok(mut guard) = self.events.lock() else {
            return;
        };
        if guard.len() >= 80 {
            guard.pop_front();
        }
        guard.push_back(DaemonEvent {
            timestamp_secs: unix_now_secs(),
            level: level.to_string(),
            message: message.into(),
        });
    }

    pub fn events(&self) -> Vec<DaemonEvent> {
        self.events
            .lock()
            .map(|g| g.iter().cloned().collect())
            .unwrap_or_default()
    }

    pub fn clear_events(&self) {
        if let Ok(mut guard) = self.events.lock() {
            guard.clear();
        }
        self.push_event("info", "Cleared host activity log");
    }

    pub fn pair_code(&self) -> String {
        self.pair_code
            .lock()
            .map(|g| g.clone())
            .unwrap_or_default()
    }

    pub fn rotate_pair_code(&self) -> String {
        let next = random_code();
        if let Ok(mut guard) = self.pair_code.lock() {
            *guard = next.clone();
        }
        self.push_event("action", format!("Rotated pairing code to {next}"));
        next
    }

    pub fn pairing_locked(&self) -> bool {
        self.pairing_locked.load(Ordering::Acquire)
    }

    pub fn set_pairing_locked(&self, locked: bool) {
        let prev = self.pairing_locked.swap(locked, Ordering::Release);
        if prev != locked {
            self.push_event(
                if locked { "warn" } else { "action" },
                if locked {
                    "Pairing lock enabled — new unknown devices paused"
                } else {
                    "Pairing lock disabled — ready for new devices"
                },
            );
        }
    }

    pub fn failed_attempts(&self) -> u32 {
        self.failed_attempts.load(Ordering::Relaxed)
    }

    pub fn edge_wrap(&self) -> bool {
        self.edge_wrap.load(Ordering::Relaxed)
    }

    pub fn set_edge_wrap(&self, enabled: bool) {
        let prev = self.edge_wrap.swap(enabled, Ordering::Relaxed);
        if prev != enabled {
            self.push_event(
                "action",
                if enabled {
                    "Display edge wrap enabled"
                } else {
                    "Display edge wrap disabled"
                },
            );
        }
    }

    pub fn pin(&self) -> &str {
        &self.host_pin
    }

    pub fn claim_peer_session(&self, peer: String) -> u64 {
        let session_gen = self.session_seq.fetch_add(1, Ordering::AcqRel) + 1;
        self.active_gen.store(session_gen, Ordering::Release);
        self.set_connected_peer(Some(peer));
        session_gen
    }

    pub fn release_peer_session(&self, session_gen: u64) {
        if self.active_gen.load(Ordering::Acquire) == session_gen {
            self.set_connected_peer(None);
        }
    }

    pub fn disconnect_active_peer(&self) -> bool {
        let had_peer = self.connected_peer().is_some();
        let next_gen = self.session_seq.fetch_add(1, Ordering::AcqRel) + 1;
        self.active_gen.store(next_gen, Ordering::Release);
        if let Ok(mut session) = self.session.lock() {
            *session = None;
        }
        self.set_connected_peer(None);
        self.disconnect_notify.notify_waiters();
        had_peer
    }

    pub fn is_session_revoked(&self, session_gen: u64) -> bool {
        session_gen != 0 && self.active_gen.load(Ordering::Acquire) != session_gen
    }

    pub async fn wait_disconnect_signal(&self) {
        self.disconnect_notify.notified().await;
    }

    pub fn set_connected_peer(&self, peer: Option<String>) {
        let msg = match &peer {
            Some(p) => Some(format!("Phone connected from {p}")),
            None => {
                if self.connected_peer().is_some() {
                    Some("Active phone session disconnected".to_string())
                } else {
                    None
                }
            }
        };
        if let Ok(mut guard) = self.connected_peer.lock() {
            *guard = peer;
        }
        if let Some(m) = msg {
            self.push_event("info", m);
        }
    }

    pub fn connected_peer(&self) -> Option<String> {
        self.connected_peer.lock().ok().and_then(|g| g.clone())
    }

    pub fn trusted_ids(&self) -> Vec<String> {
        let Ok(guard) = self.trusted.lock() else {
            return Vec::new();
        };
        let mut ids: Vec<String> = guard.keys().cloned().collect();
        ids.sort();
        ids
    }

    pub fn revoke_trusted(&self, device_id: &str) -> bool {
        let Ok(mut guard) = self.trusted.lock() else {
            return false;
        };
        let existed = guard.remove(device_id).is_some();
        if existed {
            if let Some(ref path) = self.trusted_path {
                save_trusted(path, &guard);
            }
            drop(guard);
            let clear_active = if let Ok(mut slot) = self.session.lock() {
                if slot
                    .as_ref()
                    .and_then(|s| s.device_id.as_deref())
                    == Some(device_id)
                {
                    *slot = None;
                    true
                } else {
                    false
                }
            } else {
                false
            };
            if clear_active {
                self.set_connected_peer(None);
            }
            self.push_event("warn", format!("Revoked trusted device {device_id}"));
        }
        existed
    }

    pub fn data_dir(&self) -> Option<PathBuf> {
        self.trusted_path
            .as_ref()
            .and_then(|p| p.parent().map(PathBuf::from))
    }

    pub fn revoke_all_trusted(&self) -> usize {
        let removed = if let Ok(mut guard) = self.trusted.lock() {
            let count = guard.len();
            guard.clear();
            if let Some(ref path) = self.trusted_path {
                save_trusted(path, &guard);
            }
            count
        } else {
            0
        };
        if let Ok(mut session) = self.session.lock() {
            *session = None;
        }
        if let Ok(mut peer) = self.connected_peer.lock() {
            *peer = None;
        }
        if removed > 0 {
            self.push_event("warn", format!("Revoked all {removed} trusted device(s)"));
        }
        removed
    }

    /// Validates either the one-time pair code or a remembered device's trust token,
    /// enforcing per-IP rate limiting on bad attempts.
    pub fn pair(
        &self,
        peer_ip: IpAddr,
        code: &str,
        client_pubkey_b64: &str,
        device_id: Option<&str>,
        trust_token: Option<&str>,
        remember: bool,
    ) -> Result<PairGrant, String> {
        if let Some(wait_secs) = self.remaining_cooldown(peer_ip) {
            return Err(format!("too many attempts; retry in {wait_secs}s"));
        }

        let token_valid = match (device_id, trust_token) {
            (Some(id), Some(token)) if !id.trim().is_empty() && !token.trim().is_empty() => {
                self.verify_trusted_token(id.trim(), token.trim())
            }
            _ => false,
        };

        let current_code = self.pair_code();
        let code_valid = !code.trim().is_empty() && code_matches(&current_code, code.trim());

        if !token_valid && self.pairing_locked() {
            self.failed_attempts.fetch_add(1, Ordering::Relaxed);
            warn!(%peer_ip, "pairing refused: pairing lock enabled");
            self.push_event("warn", format!("Blocked new pairing attempt from {peer_ip} (Pairing Lock active)"));
            return Err("new pairings are paused on this PC".into());
        }

        if !token_valid && !code_valid {
            self.failed_attempts.fetch_add(1, Ordering::Relaxed);
            self.record_failure(peer_ip);
            warn!(%peer_ip, "pairing refused: invalid code or trust token");
            self.push_event("warn", format!("Refused pairing attempt from {peer_ip}"));
            return Err("pair code rejected".into());
        }

        let client_public =
            parse_public_key(client_pubkey_b64).map_err(|err| format!("bad public key: {err}"))?;

        let salt: [u8; SALT_LEN] =
            crypto::random_bytes().map_err(|err| format!("no entropy: {err}"))?;
        let nonce_prefix: [u8; 4] =
            crypto::random_bytes().map_err(|err| format!("no entropy: {err}"))?;

        let keys = crypto::derive_session_keys(
            self.identity.secret(),
            &client_public,
            &salt,
            nonce_prefix,
        )
        .map_err(|err| format!("key exchange failed: {err}"))?;

        let cipher = Cipher::new(&keys.to_host, nonce_prefix)
            .map_err(|err| format!("building cipher: {err}"))?;

        {
            let mut slot = self.session.lock().map_err(|_| "session lock poisoned")?;
            *slot = Some(Session {
                cipher,
                window: ReplayWindow::new(),
                device_id: device_id
                    .map(str::trim)
                    .filter(|id| !id.is_empty())
                    .map(str::to_string),
            });
        }

        self.clear_failures(peer_ip);

        let issued_token = if remember || token_valid {
            device_id
                .map(str::trim)
                .filter(|id| !id.is_empty())
                .and_then(|id| self.issue_trusted_token(id))
        } else {
            None
        };

        info!(%peer_ip, trusted = token_valid, "session established");
        self.push_event(
            "info",
            if token_valid {
                format!("Auto-paired trusted phone ({peer_ip})")
            } else {
                format!("Paired new phone via code ({peer_ip})")
            },
        );
        Ok(PairGrant {
            host_pubkey: self.identity.public_base64(),
            host_pin: self.host_pin.clone(),
            salt_b64: BASE64.encode(salt),
            nonce_prefix: u32::from_be_bytes(nonce_prefix),
            trust_token: issued_token,
        })
    }

    fn verify_trusted_token(&self, device_id: &str, token: &str) -> bool {
        let Ok(guard) = self.trusted.lock() else {
            return false;
        };
        let Some(expected_hash) = guard.get(device_id) else {
            return false;
        };
        let actual_hash = sha256_hex(token.as_bytes());
        constant_time_eq(expected_hash.as_bytes(), actual_hash.as_bytes())
    }

    fn issue_trusted_token(&self, device_id: &str) -> Option<String> {
        let raw: [u8; 32] = crypto::random_bytes().ok()?;
        let token = URL_SAFE_NO_PAD.encode(raw);
        let hash = sha256_hex(token.as_bytes());

        let snapshot = {
            let mut guard = self.trusted.lock().ok()?;
            guard.insert(device_id.to_string(), hash);
            guard.clone()
        };

        if let Some(ref path) = self.trusted_path {
            save_trusted(path, &snapshot);
        }
        Some(token)
    }

    fn remaining_cooldown(&self, ip: IpAddr) -> Option<u64> {
        let guard = self.rate_limits.lock().ok()?;
        let rec = guard.get(&ip)?;
        let until = rec.blocked_until?;
        let now = Instant::now();
        if now < until {
            Some((until - now).as_secs().max(1))
        } else {
            None
        }
    }

    fn record_failure(&self, ip: IpAddr) {
        if let Ok(mut guard) = self.rate_limits.lock() {
            if guard.len() >= 256 && !guard.contains_key(&ip) {
                let now = Instant::now();
                guard.retain(|_, r| r.blocked_until.is_some_and(|u| u > now));
                if guard.len() >= 256 {
                    guard.clear();
                }
            }
            let rec = guard.entry(ip).or_default();
            rec.consecutive = rec.consecutive.saturating_add(1);
            if rec.consecutive >= MAX_FREE_FAILURES {
                let shift = (rec.consecutive - MAX_FREE_FAILURES).min(5);
                let secs = (1u64 << shift).min(MAX_COOLDOWN_SECS);
                rec.blocked_until = Some(Instant::now() + Duration::from_secs(secs));
            }
        }
    }

    fn clear_failures(&self, ip: IpAddr) {
        if let Ok(mut guard) = self.rate_limits.lock() {
            guard.remove(&ip);
        }
    }

    /// Decrypts one input packet. Returns `None` for anything that fails authentication,
    /// carries the wrong nonce prefix, or replays a counter.
    pub fn open_input(&self, header: &[u8], ciphertext: &[u8]) -> Option<Vec<u8>> {
        let counter = u64::from_be_bytes(header.get(8..16)?.try_into().ok()?);
        let prefix: [u8; 4] = header.get(16..20)?.try_into().ok()?;

        let mut guard = self.session.lock().ok()?;
        let session = guard.as_mut()?;

        if session.cipher.prefix() != prefix {
            return None;
        }

        // Authenticate before touching the replay window: a forged packet must not be able
        // to burn a counter slot and block the real one.
        let plaintext = session.cipher.open(counter, header, ciphertext).ok()?;

        if !session.window.accept(counter) {
            return None;
        }

        Some(plaintext)
    }
}

fn state_dir() -> Option<PathBuf> {
    let base = std::env::var_os("LOCALAPPDATA")
        .or_else(|| std::env::var_os("APPDATA"))
        .map(PathBuf::from)?;
    let dir = base.join("AnoxRemote");
    fs::create_dir_all(&dir).ok()?;
    Some(dir)
}

fn load_or_create_identity(dir: Option<&std::path::Path>) -> Result<Identity> {
    if let Some(dir) = dir {
        let path = dir.join("identity.key");
        if let Ok(bytes) = fs::read(&path)
            && bytes.len() == 32
        {
            let arr: [u8; 32] = bytes.try_into().expect("checked length 32");
            if let Ok(id) = Identity::from_secret_bytes(&arr) {
                return Ok(id);
            }
        }
        let id = Identity::generate()?;
        write_private_atomic(&path, &id.secret_bytes());
        return Ok(id);
    }
    Identity::generate().map_err(Into::into)
}

fn load_trusted(path: &std::path::Path) -> HashMap<String, String> {
    let Ok(text) = fs::read_to_string(path) else {
        return HashMap::new();
    };
    serde_json::from_str(&text).unwrap_or_default()
}

fn save_trusted(path: &std::path::Path, map: &HashMap<String, String>) {
    if let Ok(json) = serde_json::to_string_pretty(map) {
        write_private_atomic(path, json.as_bytes());
    }
}

fn write_private_atomic(path: &std::path::Path, bytes: &[u8]) {
    let tmp = path.with_extension("tmp");
    if fs::write(&tmp, bytes).is_ok() {
        let _ = fs::remove_file(path);
        let _ = fs::rename(&tmp, path);
    }
}

impl std::fmt::Debug for HostState {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("HostState")
            .field("host_name", &self.host_name)
            .field("input_port", &self.input_port)
            .field("pin", &self.host_pin)
            .finish_non_exhaustive()
    }
}

/// Unused for now, kept because the session keys are needed by Phase 3's host→client plane.
#[allow(dead_code)]
pub fn keys_are_derived(keys: &SessionKeys) -> bool {
    keys.to_host != keys.to_client
}

fn unix_now_secs() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use std::net::Ipv4Addr;

    use super::*;

    #[test]
    fn code_format_is_six_groups_of_three() {
        let code = random_code();
        assert_eq!(code.len(), 7);
        assert_eq!(&code[3..4], "-");
        assert!(
            code.chars()
                .filter(|c| *c != '-')
                .all(|c| CODE_ALPHABET.contains(&(c as u8)))
        );
    }

    #[test]
    fn code_comparison_matches_exactly() {
        assert!(code_matches("ABC-DEF", "ABC-DEF"));
        assert!(!code_matches("ABC-DEF", "ABC-DEG"));
        assert!(!code_matches("ABC-DEF", "abc-def"));
        assert!(!code_matches("ABC-DEF", "ABC-DE"));
    }

    #[test]
    fn trust_token_allows_reconnect_without_pair_code() {
        let state = HostState::new("Test".into(), 47633, Some("LIVE-01".into())).unwrap();
        let client = Identity::generate().unwrap();
        let ip = IpAddr::V4(Ipv4Addr::LOCALHOST);

        let grant = state
            .pair(
                ip,
                "LIVE-01",
                &client.public_base64(),
                Some("phone-1"),
                None,
                true,
            )
            .unwrap();
        let token = grant.trust_token.expect("remembered device gets a token");
        assert_eq!(grant.host_pin, state.pin());

        // Reconnect with empty code + saved trust token.
        let rotated = state
            .pair(
                ip,
                "",
                &client.public_base64(),
                Some("phone-1"),
                Some(&token),
                true,
            )
            .unwrap();
        assert!(rotated.trust_token.is_some());
        assert!(state.trusted_ids().iter().any(|id| id == "phone-1"));
        assert!(state.revoke_trusted("phone-1"));
        assert!(!state.trusted_ids().iter().any(|id| id == "phone-1"));

        // Wrong token without code is rejected.
        assert!(
            state
                .pair(
                    ip,
                    "",
                    &client.public_base64(),
                    Some("phone-1"),
                    Some("wrong-token"),
                    false,
                )
                .is_err()
        );
    }

    #[test]
    fn rate_limiter_blocks_after_repeated_failures() {
        let state = HostState::new("Test".into(), 47633, Some("LIVE-01".into())).unwrap();
        let client = Identity::generate().unwrap();
        let ip = IpAddr::V4(Ipv4Addr::new(10, 0, 0, 99));

        for _ in 0..MAX_FREE_FAILURES {
            assert!(
                state
                    .pair(ip, "BAD-00", &client.public_base64(), None, None, false)
                    .is_err()
            );
        }

        let err = state
            .pair(ip, "LIVE-01", &client.public_base64(), None, None, false)
            .err()
            .expect("cooldown should block even valid code temporarily");
        assert!(err.contains("retry in"), "{err}");
    }

    #[test]
    fn pairing_lock_blocks_new_codes_but_allows_trusted_tokens() {
        let state = HostState::new("Test".into(), 47633, Some("ABC-123".into())).unwrap();
        let trusted_phone = Identity::generate().unwrap();
        let unknown_phone = Identity::generate().unwrap();
        let ip = IpAddr::V4(Ipv4Addr::new(10, 0, 0, 42));

        let grant = state
            .pair(
                ip,
                "ABC-123",
                &trusted_phone.public_base64(),
                Some("trusted-1"),
                None,
                true,
            )
            .unwrap();
        let tok = grant.trust_token.unwrap();

        state.set_pairing_locked(true);
        assert!(state.pairing_locked());

        // New unknown device with valid code must be refused while locked.
        assert!(
            state
                .pair(
                    ip,
                    "ABC-123",
                    &unknown_phone.public_base64(),
                    Some("stranger"),
                    None,
                    false
                )
                .is_err()
        );
        assert!(state.failed_attempts() >= 1);

        // Remembered trusted device still reconnects cleanly.
        assert!(
            state
                .pair(
                    ip,
                    "",
                    &trusted_phone.public_base64(),
                    Some("trusted-1"),
                    Some(&tok),
                    true
                )
                .is_ok()
        );

        let rotated = state.rotate_pair_code();
        assert_ne!(rotated, "ABC-123");
        assert_eq!(state.pair_code(), rotated);
    }
}
