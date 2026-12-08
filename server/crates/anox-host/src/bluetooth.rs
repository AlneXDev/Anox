//! Classic Bluetooth RFCOMM (SPP) transport for offline / no-Wi-Fi fallback.
//!
//! Advertises `BT_SERVICE_UUID` via `RfcommServiceProvider` + `StreamSocketListener`.
//! Every client speaks the exact same length-prefixed JSON control handshake (`PairRequest`,
//! ECDH + pair code or trust token) and multiplexes sealed `GR...` input frames over the
//! same RFCOMM stream so latency stays crisp even without Wi-Fi.

use std::net::{IpAddr, Ipv4Addr};
use std::sync::{Arc, Mutex};

use anox_net::protocol::{self, BT_SERVICE_UUID};
use anox_platform::input::Injector;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::runtime::Handle;
use tracing::{debug, info, warn};
use windows::Devices::Bluetooth::Rfcomm::{RfcommServiceId, RfcommServiceProvider};
use windows::Foundation::TypedEventHandler;
use windows::Networking::Sockets::{
    StreamSocket, StreamSocketListener, StreamSocketListenerConnectionReceivedEventArgs,
};
use windows::Storage::Streams::{DataReader, DataWriter};
use windows::Win32::System::Com::{COINIT_MULTITHREADED, CoInitializeEx, CoUninitialize};
use windows::core::GUID;

use crate::SessionContext;
use crate::input_plane;

struct ComGuard {
    uninit: bool,
}

impl ComGuard {
    fn enter() -> Self {
        let hr = unsafe { CoInitializeEx(None, COINIT_MULTITHREADED) };
        Self { uninit: hr.is_ok() }
    }
}

impl Drop for ComGuard {
    fn drop(&mut self) {
        if self.uninit {
            unsafe { CoUninitialize() };
        }
    }
}

pub struct BtAdvertiser {
    provider: RfcommServiceProvider,
    listener: StreamSocketListener,
    cookie: i64,
    active_sockets: Arc<Mutex<Vec<StreamSocket>>>,
}

unsafe impl Send for BtAdvertiser {}
unsafe impl Sync for BtAdvertiser {}

impl Drop for BtAdvertiser {
    fn drop(&mut self) {
        let _ = self.provider.StopAdvertising();
        let _ = self.listener.RemoveConnectionReceived(self.cookie);
        let _ = self.listener.Close();
        if let Ok(mut guard) = self.active_sockets.lock() {
            for sock in guard.drain(..) {
                let _ = sock.Close();
            }
        }
    }
}

/// Starts advertising the RFCOMM listener. Returns `None` gracefully if the PC has no
/// Bluetooth radio or Bluetooth is switched off.
pub fn start(runtime: Handle, base_ctx: SessionContext) -> Option<BtAdvertiser> {
    let _com = ComGuard::enter();

    let guid = parse_uuid(BT_SERVICE_UUID)?;
    let service_id = RfcommServiceId::FromUuid(guid).ok()?;
    let provider = RfcommServiceProvider::CreateAsync(&service_id)
        .ok()?
        .join()
        .ok()?;

    start_inner(runtime, base_ctx, provider)
}

fn start_inner(
    runtime: Handle,
    base_ctx: SessionContext,
    provider: RfcommServiceProvider,
) -> Option<BtAdvertiser> {
    let listener = StreamSocketListener::new().ok()?;
    let active_sockets: Arc<Mutex<Vec<StreamSocket>>> = Arc::new(Mutex::new(Vec::new()));
    let rt = runtime.clone();
    let ctx_template = base_ctx.clone();
    let sockets_ref = Arc::clone(&active_sockets);
    let cookie = listener
        .ConnectionReceived(&TypedEventHandler::<
            StreamSocketListener,
            StreamSocketListenerConnectionReceivedEventArgs,
        >::new(move |_sender, args| {
            let Some(args) = args.as_ref() else {
                return Ok(());
            };
            let Ok(socket) = args.Socket() else {
                return Ok(());
            };
            if let Ok(mut guard) = sockets_ref.lock() {
                guard.push(socket.clone());
            }
            let sockets_cleanup = Arc::clone(&sockets_ref);
            let rt_inner = rt.clone();
            let ctx = ctx_template.clone();
            let _ = std::thread::Builder::new()
                .name("anox-bt-client".into())
                .spawn(move || {
                    bridge_client(socket.clone(), rt_inner, ctx);
                    if let Ok(mut guard) = sockets_cleanup.lock() {
                        guard.retain(|s| s != &socket);
                    }
                    let _ = socket.Close();
                });
            Ok(())
        }))
        .ok()?;

    let svc_name = provider.ServiceId().ok()?.AsString().ok()?;
    if listener
        .BindServiceNameAsync(&svc_name)
        .ok()
        .and_then(|op| op.join().ok())
        .is_none()
    {
        let _ = listener.RemoveConnectionReceived(cookie);
        let _ = listener.Close();
        return None;
    }

    if let Err(err) = provider.StartAdvertisingWithRadioDiscoverability(&listener, true)
        && let Err(err2) = provider.StartAdvertising(&listener)
    {
        warn!(?err, ?err2, "bluetooth RFCOMM advertising failed");
        let _ = listener.RemoveConnectionReceived(cookie);
        let _ = listener.Close();
        return None;
    }

    info!(uuid = BT_SERVICE_UUID, "bluetooth RFCOMM listening");
    Some(BtAdvertiser {
        provider,
        listener,
        cookie,
        active_sockets,
    })
}

fn bt_virtual_ip(label: &str) -> IpAddr {
    let mut hash: u16 = 0x1357;
    for b in label.bytes() {
        hash = hash.wrapping_mul(33).wrapping_add(u16::from(b));
    }
    let hi = ((hash >> 8) as u8).max(1);
    let lo = (hash & 0xff) as u8;
    IpAddr::V4(Ipv4Addr::new(127, 1, hi, lo.max(2)))
}

fn bridge_client(socket: StreamSocket, runtime: Handle, ctx: SessionContext) {
    let _com = ComGuard::enter();

    let remote_label = socket
        .Information()
        .ok()
        .and_then(|i| i.RemoteAddress().ok())
        .and_then(|h| h.CanonicalName().ok())
        .map(|s| format!("BT {}", s.to_string_lossy()))
        .unwrap_or_else(|| "Bluetooth".to_string());

    let Ok(in_stream) = socket.InputStream() else {
        return;
    };
    let Ok(out_stream) = socket.OutputStream() else {
        return;
    };
    let Ok(reader) = DataReader::CreateDataReader(&in_stream) else {
        return;
    };
    let Ok(writer) = DataWriter::CreateDataWriter(&out_stream) else {
        return;
    };

    let (ctrl_server_r, mut ctrl_bridge_w) = tokio::io::duplex(64 * 1024);
    let (mut ctrl_bridge_r, ctrl_server_w) = tokio::io::duplex(64 * 1024);

    let state = Arc::clone(&ctx.state);
    let label_for_session = remote_label.clone();
    let bt_ip = bt_virtual_ip(&remote_label);

    runtime.spawn(async move {
        if let Err(err) =
            crate::handle_client(ctrl_server_r, ctrl_server_w, bt_ip, label_for_session, ctx).await
        {
            debug!(%err, "bluetooth session ended");
        }
    });

    // Writer thread forwards outbound control frames from `handle_client` to the RFCOMM socket.
    let rt_writer = runtime.clone();
    let writer_handle = std::thread::Builder::new()
        .name("anox-bt-writer".into())
        .spawn(move || {
            let _com = ComGuard::enter();
            let mut len_buf = [0u8; 4];
            loop {
                let ok = rt_writer.block_on(async { ctrl_bridge_r.read_exact(&mut len_buf).await });
                if ok.is_err() {
                    break;
                }
                let len = u32::from_be_bytes(len_buf) as usize;
                if len == 0 || len > protocol::MAX_FRAME_BYTES {
                    break;
                }
                let mut payload = vec![0u8; len];
                if rt_writer
                    .block_on(async { ctrl_bridge_r.read_exact(&mut payload).await })
                    .is_err()
                {
                    break;
                }
                if writer.WriteBytes(&len_buf).is_err() || writer.WriteBytes(&payload).is_err() {
                    break;
                }
                let stored = writer.StoreAsync().ok().and_then(|op| op.join().ok());
                if stored.is_none() {
                    break;
                }
                let _ = writer.FlushAsync().ok().and_then(|op| op.join().ok());
            }
        });

    let mut injector = Injector::new();
    let mut len_buf = [0u8; 4];
    loop {
        if !read_exact_bt(&reader, &mut len_buf) {
            break;
        }
        let len = u32::from_be_bytes(len_buf) as usize;
        if len == 0 || len > protocol::MAX_FRAME_BYTES {
            warn!(len, "rejecting malformed bluetooth frame length");
            break;
        }
        let mut payload = vec![0u8; len];
        if !read_exact_bt(&reader, &mut payload) {
            break;
        }

        // Fast-path sealed input batches (`GR...`) directly into the input injector without
        // routing through Tokio or JSON parsing.
        if payload.len() > 2 && &payload[..2] == b"GR" {
            input_plane::apply_sealed_packet(&state, &mut injector, &payload);
            continue;
        }

        let res = runtime.block_on(async {
            ctrl_bridge_w.write_all(&len_buf).await?;
            ctrl_bridge_w.write_all(&payload).await?;
            ctrl_bridge_w.flush().await
        });
        if res.is_err() {
            break;
        }
    }

    drop(ctrl_bridge_w);
    let _ = socket.Close();
    if let Ok(handle) = writer_handle {
        let _ = handle.join();
    }
    debug!(peer = %remote_label, "bluetooth bridge closed");
}

fn read_exact_bt(reader: &DataReader, dst: &mut [u8]) -> bool {
    let needed = dst.len() as u32;
    loop {
        let avail = reader.UnconsumedBufferLength().unwrap_or(0);
        if avail >= needed {
            return reader.ReadBytes(dst).is_ok();
        }
        let missing = (needed - avail).min(65_536);
        let loaded = match reader.LoadAsync(missing).ok().and_then(|op| op.join().ok()) {
            Some(n) => n,
            None => return false,
        };
        if loaded == 0 {
            return false;
        }
    }
}

fn parse_uuid(s: &str) -> Option<GUID> {
    let hex: String = s.chars().filter(|c| *c != '-').collect();
    if hex.len() != 32 {
        return None;
    }
    let val = u128::from_str_radix(&hex, 16).ok()?;
    Some(GUID::from_u128(val))
}
