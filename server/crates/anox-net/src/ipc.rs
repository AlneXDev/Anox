//! Authenticated loopback IPC types shared between the lightweight `anox-host` daemon
//! and the on-demand `anox-app` desktop Control Center.

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DaemonDiscovery {
    pub pid: u32,
    pub ipc_port: u16,
    pub token: String,
    pub host_name: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DaemonEvent {
    pub timestamp_secs: u64,
    pub level: String,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DaemonSnapshot {
    pub pid: u32,
    pub uptime_secs: u64,
    pub host_name: String,
    pub lan_ip: String,
    pub control_port: u16,
    pub input_port: u16,
    pub pair_code: String,
    pub pair_uri: String,
    pub pin: String,
    pub connected_peer: Option<String>,
    pub edge_wrap: bool,
    pub clipboard_enabled: bool,
    pub allow_shell: bool,
    pub trusted_ids: Vec<String>,
    pub downloads_dir: Option<String>,
    pub data_dir: Option<String>,
    pub foreground_app: Option<String>,
    pub foreground_title: Option<String>,
    #[serde(default)]
    pub vigem_available: bool,
    #[serde(default)]
    pub pairing_locked: bool,
    #[serde(default)]
    pub failed_pair_attempts: u32,
    #[serde(default)]
    pub bt_active: bool,
    pub events: Vec<DaemonEvent>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AuthenticatedRequest {
    pub token: String,
    pub command: DaemonCommand,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "cmd", rename_all = "snake_case")]
pub enum DaemonCommand {
    Snapshot,
    SetEdgeWrap { enabled: bool },
    SetClipboardEnabled { enabled: bool },
    RevokeDevice { device_id: String },
    RevokeAllDevices,
    RotatePairCode,
    SetPairingLocked { enabled: bool },
    ClearEvents,
    ReleaseStuckKeys,
    DisconnectPeer,
    Shutdown,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DaemonResponse {
    pub ok: bool,
    pub message: Option<String>,
    pub snapshot: Option<DaemonSnapshot>,
}
