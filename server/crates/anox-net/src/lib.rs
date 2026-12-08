//! Transport for the Anox host.
//!
//! Two planes, deliberately separate:
//! - [`ControlServer`] — TCP, ordered, reliable. Pairing, keys, clipboard, state pushes.
//! - the UDP input plane — unordered, fire-and-forget pointer deltas. Not yet implemented
//!   (Phase 1); [`protocol`] already pins the frame shapes so both ends can be written
//!   against one spec.

pub mod crypto;
pub mod discovery;
pub mod input_plane;
pub mod ipc;
pub mod protocol;

use std::io;
use std::net::SocketAddr;

use tokio::net::{TcpListener, TcpStream};

/// Default control-plane port. The UDP input plane uses `port + 1`.
pub const DEFAULT_PORT: u16 = 47632;

/// Ordered, reliable control channel.
pub struct ControlServer {
    listener: TcpListener,
}

impl ControlServer {
    /// Binds on every interface so the phone can reach us over LAN or Tailscale.
    pub async fn bind(port: u16) -> io::Result<Self> {
        let listener = TcpListener::bind(("0.0.0.0", port)).await?;
        Ok(Self { listener })
    }

    pub fn local_addr(&self) -> io::Result<SocketAddr> {
        self.listener.local_addr()
    }

    /// Resolves once a client connects.
    pub async fn accept(&self) -> io::Result<(TcpStream, SocketAddr)> {
        let (stream, peer) = self.listener.accept().await?;
        // Control frames are small and latency matters more than packing efficiency.
        stream.set_nodelay(true)?;
        Ok((stream, peer))
    }
}
