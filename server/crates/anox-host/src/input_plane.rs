//! The UDP input plane: receive, decrypt, decode, coalesce, inject.
//!
//! Runs on its own OS thread with a blocking `recv_from`. Deliberately not async — a tokio
//! waker in the middle of a 120 Hz input path shows up as jitter, and there is nothing to
//! await here anyway: every packet is independent and none of them get retried.

use std::net::UdpSocket;
use std::sync::Arc;
use std::time::{Duration, Instant};

use anox_input::coalesce;
use anox_net::input_plane::{HEADER_LEN, decode_events, parse_header};
use anox_platform::input::Injector;
use tracing::{debug, warn};

use crate::session::HostState;

#[derive(Default)]
pub struct PacketOutcome {
    pub accepted: bool,
    pub malformed: bool,
    pub rejected: bool,
    pub buttons: u64,
    pub sum_dx: f32,
    pub sum_dy: f32,
    pub wheel: f32,
}

/// Decrypts, coalesces, injects, and edge-wraps a single sealed input packet (`GR...`).
pub fn apply_sealed_packet(
    state: &HostState,
    injector: &mut Injector,
    packet: &[u8],
) -> PacketOutcome {
    let mut out = PacketOutcome::default();
    if packet.len() <= HEADER_LEN || parse_header(packet).is_err() {
        out.malformed = true;
        return out;
    }
    let Some(plaintext) = state.open_input(&packet[..HEADER_LEN], &packet[HEADER_LEN..]) else {
        out.rejected = true;
        return out;
    };
    match decode_events(&plaintext) {
        Ok(events) if !events.is_empty() => {
            for event in &events {
                match *event {
                    anox_input::InputEvent::Button { .. } => out.buttons += 1,
                    anox_input::InputEvent::Pointer { dx, dy } => {
                        out.sum_dx += dx;
                        out.sum_dy += dy;
                    }
                    anox_input::InputEvent::Wheel { dy, .. } => {
                        out.wheel += dy;
                    }
                    _ => {}
                }
            }
            let coalesced = coalesce(&events);
            let (_, applied_dx, applied_dy) = injector.apply_tracked(&coalesced);
            if state.edge_wrap() && (applied_dx != 0 || applied_dy != 0) {
                anox_platform::input::wrap_cursor_at_edges(applied_dx, applied_dy);
            }
            out.accepted = true;
            out
        }
        Ok(_) => out,
        Err(_) => {
            out.malformed = true;
            out
        }
    }
}

/// Binds the input socket and starts the injection thread. Returns once the socket is
/// bound, so a bind failure is reported instead of swallowed inside the thread.
pub fn spawn(state: Arc<HostState>, port: u16) -> std::io::Result<()> {
    let socket = UdpSocket::bind(("0.0.0.0", port))?;
    // A jumbo 2 KB buffer: one packet is at most ~600 bytes, and a deep queue absorbs
    // scheduling hiccups better than a shallow one.
    let _ = socket.set_read_timeout(None);

    std::thread::Builder::new()
        .name("anox-input".into())
        .spawn(move || {
            anox_platform::boost_current_thread();

            let mut injector = Injector::new();
            let mut buf = [0u8; 2048];
            let mut packets: u64 = 0;
            let mut injected: u64 = 0;
            let mut buttons: u64 = 0;
            let mut sum_dx: f32 = 0.0;
            let mut sum_dy: f32 = 0.0;
            let mut wheel: f32 = 0.0;
            let mut short_header: u64 = 0;
            let mut bad_header: u64 = 0;
            let mut rejected: u64 = 0;
            let mut malformed: u64 = 0;
            let mut last_report = Instant::now();

            loop {
                let (len, _from) = match socket.recv_from(&mut buf) {
                    Ok(received) => received,
                    Err(err) => {
                        warn!(%err, "input socket closed");
                        break;
                    }
                };

                packets += 1;
                if len <= HEADER_LEN {
                    short_header += 1;
                } else {
                    let packet = &buf[..len];
                    if parse_header(packet).is_err() {
                        bad_header += 1;
                    } else {
                        let outcome = apply_sealed_packet(&state, &mut injector, packet);
                        if outcome.accepted {
                            injected += 1;
                            buttons += outcome.buttons;
                            sum_dx += outcome.sum_dx;
                            sum_dy += outcome.sum_dy;
                            wheel += outcome.wheel;
                        } else if outcome.rejected {
                            rejected += 1;
                        } else if outcome.malformed {
                            malformed += 1;
                        }
                    }
                }

                if last_report.elapsed() >= Duration::from_secs(2) {
                    debug!(
                        packets,
                        injected,
                        buttons,
                        sum_dx,
                        sum_dy,
                        wheel,
                        short_header,
                        bad_header,
                        rejected,
                        malformed,
                        "input plane"
                    );
                    last_report = Instant::now();
                }
            }
        })?;

    Ok(())
}
