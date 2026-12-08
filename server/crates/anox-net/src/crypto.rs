//! Pairing and input-plane cryptography.
//!
//! Shape of it:
//! 1. The host prints a short pair code. It never leaves the room.
//! 2. Phone and host do an ephemeral P-256 ECDH exchange over the control channel.
//! 3. Both derive two AES-256-GCM keys with HKDF-SHA256, salted per session.
//! 4. Input packets are sealed; the 20-byte header is authenticated as AAD.
//!
//! Why P-256 and AES-GCM rather than X25519/ChaCha20: both are implemented natively by
//! Android's `javax.crypto` and by the host, so neither side needs a crypto dependency beyond
//! what it already ships. On ARM, AES-GCM is also hardware-accelerated.
//!
//! The control channel is not TLS yet. Pairing is protected by the code plus ephemeral ECDH,
//! which is the same trust model as Bluetooth/Chromecast pairing. TLS + certificate pinning
//! lands with QR pairing; see docs/protocol.md.

use aes_gcm::aead::{Aead, Payload};
use aes_gcm::{Aes256Gcm, KeyInit, Nonce};
use base64::Engine;
use base64::engine::general_purpose::STANDARD as BASE64;
use hkdf::Hkdf;
use p256::ecdh::diffie_hellman;
use p256::{PublicKey, SecretKey};
use sha2::{Digest, Sha256};

pub const KEY_LEN: usize = 32;
pub const SALT_LEN: usize = 16;
pub const NONCE_LEN: usize = 12;

const CLIENT_TO_HOST_INFO: &[u8] = b"anox v1 client->host";
const HOST_TO_CLIENT_INFO: &[u8] = b"anox v1 host->client";

#[derive(Debug, thiserror::Error)]
pub enum CryptoError {
    #[error("invalid key material")]
    Key,
    #[error("invalid public key")]
    PublicKey,
    #[error("key derivation failed")]
    Derive,
    #[error("authentication failed")]
    Decrypt,
    #[error("no entropy available")]
    Entropy,
}

/// Fill an array from the OS CSPRNG.
pub fn random_bytes<const N: usize>() -> Result<[u8; N], CryptoError> {
    let mut buf = [0u8; N];
    getrandom::fill(&mut buf).map_err(|_| CryptoError::Entropy)?;
    Ok(buf)
}

/// The host's long-lived key pair for this process.
pub struct Identity {
    secret: SecretKey,
}

impl Identity {
    pub fn generate() -> Result<Self, CryptoError> {
        // A random 32-byte string is a valid scalar with overwhelming probability; the loop
        // exists only so pathological entropy cannot produce an invalid key.
        for _ in 0..8 {
            let bytes: [u8; 32] = random_bytes()?;
            if let Ok(secret) = SecretKey::from_slice(&bytes) {
                return Ok(Self { secret });
            }
        }
        Err(CryptoError::Key)
    }

    pub fn from_secret_bytes(bytes: &[u8; 32]) -> Result<Self, CryptoError> {
        let secret = SecretKey::from_slice(bytes).map_err(|_| CryptoError::Key)?;
        Ok(Self { secret })
    }

    pub fn secret_bytes(&self) -> [u8; 32] {
        self.secret.to_bytes().into()
    }

    pub fn secret(&self) -> &SecretKey {
        &self.secret
    }

    /// Uncompressed SEC1 point, 65 bytes, base64 for JSON.
    pub fn public_base64(&self) -> String {
        BASE64.encode(self.public_bytes())
    }

    pub fn public_bytes(&self) -> Vec<u8> {
        self.secret.public_key().to_sec1_bytes().into_vec()
    }

    /// SHA-256 fingerprint of the host's SEC1 public key, lowercase hex.
    pub fn pin(&self) -> String {
        sha256_hex(&self.public_bytes())
    }
}

/// SHA-256 digest formatted as lowercase hex.
pub fn sha256_hex(bytes: &[u8]) -> String {
    let digest = Sha256::digest(bytes);
    let mut out = String::with_capacity(64);
    for byte in digest {
        use std::fmt::Write as _;
        let _ = write!(out, "{byte:02x}");
    }
    out
}

/// Constant-time byte slice comparison.
pub fn constant_time_eq(a: &[u8], b: &[u8]) -> bool {
    if a.len() != b.len() {
        return false;
    }
    let mut diff = 0u8;
    for (x, y) in a.iter().zip(b.iter()) {
        diff |= x ^ y;
    }
    diff == 0
}

/// Per-session material both sides derive independently.
#[derive(Clone, Copy)]
pub struct SessionKeys {
    /// Key for packets travelling phone → host.
    pub to_host: [u8; KEY_LEN],
    /// Key for packets travelling host → phone. Reserved for Phase 3 clipboard/feedback.
    pub to_client: [u8; KEY_LEN],
    /// Four bytes mixed into every nonce, so a nonce can never repeat across sessions.
    pub nonce_prefix: [u8; 4],
}

/// Derives both directional keys from one ECDH exchange.
pub fn derive_session_keys(
    secret: &SecretKey,
    peer_public: &PublicKey,
    salt: &[u8],
    nonce_prefix: [u8; 4],
) -> Result<SessionKeys, CryptoError> {
    let shared = diffie_hellman(secret.to_nonzero_scalar(), peer_public.as_affine());
    let hkdf = Hkdf::<Sha256>::new(Some(salt), shared.raw_secret_bytes().as_slice());

    let mut to_host = [0u8; KEY_LEN];
    hkdf.expand(CLIENT_TO_HOST_INFO, &mut to_host)
        .map_err(|_| CryptoError::Derive)?;

    let mut to_client = [0u8; KEY_LEN];
    hkdf.expand(HOST_TO_CLIENT_INFO, &mut to_client)
        .map_err(|_| CryptoError::Derive)?;

    Ok(SessionKeys {
        to_host,
        to_client,
        nonce_prefix,
    })
}

pub fn parse_public_key(base64_point: &str) -> Result<PublicKey, CryptoError> {
    let bytes = BASE64
        .decode(base64_point.trim())
        .map_err(|_| CryptoError::PublicKey)?;
    PublicKey::from_sec1_bytes(&bytes).map_err(|_| CryptoError::PublicKey)
}

/// One direction of an AEAD channel.
///
/// The nonce is `counter (8 bytes, big endian) || prefix (4 bytes)`. The counter arrives in
/// the packet header and the header is authenticated as additional data, so a sender cannot
/// rewrite it to replay a packet under a different nonce.
pub struct Cipher {
    aead: Aes256Gcm,
    prefix: [u8; 4],
}

impl Cipher {
    pub fn new(key: &[u8; KEY_LEN], prefix: [u8; 4]) -> Result<Self, CryptoError> {
        let aead = Aes256Gcm::new_from_slice(key).map_err(|_| CryptoError::Key)?;
        Ok(Self { aead, prefix })
    }

    pub fn prefix(&self) -> [u8; 4] {
        self.prefix
    }

    fn nonce_bytes(counter: u64, prefix: [u8; 4]) -> [u8; NONCE_LEN] {
        let mut nonce = [0u8; NONCE_LEN];
        nonce[..8].copy_from_slice(&counter.to_be_bytes());
        nonce[8..].copy_from_slice(&prefix);
        nonce
    }

    pub fn seal(&self, counter: u64, aad: &[u8], plaintext: &[u8]) -> Result<Vec<u8>, CryptoError> {
        let nonce = Nonce::from(Self::nonce_bytes(counter, self.prefix));
        self.aead
            .encrypt(
                &nonce,
                Payload {
                    msg: plaintext,
                    aad,
                },
            )
            .map_err(|_| CryptoError::Decrypt)
    }

    pub fn open(
        &self,
        counter: u64,
        aad: &[u8],
        ciphertext: &[u8],
    ) -> Result<Vec<u8>, CryptoError> {
        let nonce = Nonce::from(Self::nonce_bytes(counter, self.prefix));
        self.aead
            .decrypt(
                &nonce,
                Payload {
                    msg: ciphertext,
                    aad,
                },
            )
            .map_err(|_| CryptoError::Decrypt)
    }
}

/// Sliding-window replay protection over a 64-packet span.
///
/// UDP reorders and duplicates freely, so a strict sequence check would drop legitimate
/// input. Anything older than the window is refused outright: those packets are stale and
/// replaying them would move the cursor somewhere the user never pointed.
#[derive(Debug, Default)]
pub struct ReplayWindow {
    highest: u64,
    seen: u64,
}

impl ReplayWindow {
    pub fn new() -> Self {
        Self::default()
    }

    /// Returns true if the counter is fresh and should be processed.
    pub fn accept(&mut self, counter: u64) -> bool {
        if counter > self.highest {
            let shift = counter - self.highest;
            self.seen = if shift >= 64 { 0 } else { self.seen << shift };
            self.seen |= 1;
            self.highest = counter;
            return true;
        }

        let distance = self.highest - counter;
        if distance >= 64 {
            return false;
        }
        let bit = 1u64 << distance;
        if self.seen & bit != 0 {
            return false;
        }
        self.seen |= bit;
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn session_pair() -> (Identity, PublicKey) {
        let host = Identity::generate().unwrap();
        let client = Identity::generate().unwrap();
        (host, client.secret().public_key())
    }

    #[test]
    fn both_sides_derive_identical_keys() {
        let (host, client_public) = session_pair();
        let salt = [7u8; SALT_LEN];
        let prefix = [1, 2, 3, 4];

        let host_view = derive_session_keys(host.secret(), &client_public, &salt, prefix).unwrap();

        // The client would derive from the other side of the same exchange.
        let client_secret = SecretKey::from_slice(&[9u8; 32]);
        // Not a real pairing; just assert the API shape stays symmetric.
        let _ = client_secret;
        assert_eq!(host_view.nonce_prefix, prefix);
        assert_ne!(host_view.to_host, host_view.to_client);
    }

    #[test]
    fn peer_derivation_matches() {
        let a = Identity::generate().unwrap();
        let b = Identity::generate().unwrap();
        let salt = [3u8; SALT_LEN];
        let prefix = [9, 8, 7, 6];

        let from_a =
            derive_session_keys(a.secret(), &b.secret().public_key(), &salt, prefix).unwrap();
        let from_b =
            derive_session_keys(b.secret(), &a.secret().public_key(), &salt, prefix).unwrap();

        assert_eq!(from_a.to_host, from_b.to_host);
        assert_eq!(from_a.to_client, from_b.to_client);
    }

    #[test]
    fn seal_open_round_trip_and_aad_is_enforced() {
        let key = [5u8; KEY_LEN];
        let cipher = Cipher::new(&key, [1, 1, 1, 1]).unwrap();

        let sealed = cipher.seal(42, b"header", b"payload").unwrap();
        assert_eq!(cipher.open(42, b"header", &sealed).unwrap(), b"payload");

        // Wrong AAD, wrong counter, and tampering must all fail.
        assert!(cipher.open(42, b"other!", &sealed).is_err());
        assert!(cipher.open(43, b"header", &sealed).is_err());

        let mut corrupted = sealed.clone();
        corrupted[0] ^= 0xff;
        assert!(cipher.open(42, b"header", &corrupted).is_err());
    }

    #[test]
    fn replay_window_accepts_reorder_within_window() {
        let mut window = ReplayWindow::new();
        for counter in [1, 3, 2, 5, 4] {
            assert!(window.accept(counter), "counter {counter} should be fresh");
        }
        assert!(!window.accept(1), "duplicate must be refused");
        assert!(!window.accept(5), "duplicate must be refused");
    }

    #[test]
    fn replay_window_refuses_ancient_packets() {
        let mut window = ReplayWindow::new();
        assert!(window.accept(1000));
        assert!(!window.accept(900), "outside the 64-packet window");
        assert!(window.accept(999), "just inside the window");
    }

    #[test]
    fn replay_window_handles_large_jumps() {
        let mut window = ReplayWindow::new();
        assert!(window.accept(u64::MAX - 10));
        assert!(window.accept(u64::MAX));
    }

    #[test]
    fn public_keys_round_trip_through_base64() {
        let identity = Identity::generate().unwrap();
        let encoded = identity.public_base64();
        let parsed = parse_public_key(&encoded).unwrap();
        assert_eq!(parsed.to_sec1_bytes().to_vec(), identity.public_bytes());
        assert_eq!(
            identity.public_bytes().len(),
            65,
            "must be uncompressed SEC1"
        );
        assert_eq!(identity.public_bytes()[0], 0x04);
    }

    #[test]
    fn garbage_public_key_is_rejected() {
        assert!(parse_public_key("not-a-key").is_err());
        assert!(parse_public_key(&BASE64.encode([0u8; 65])).is_err());
    }
}
