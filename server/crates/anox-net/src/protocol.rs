//! Wire format for the control plane.
//!
//! JSON frames, length-prefixed on the wire (`u32` BE length, then UTF-8 JSON). Not
//! latency-critical, and a readable frame is worth more during development than a packed
//! one. The *input* plane is the one that gets a hand-rolled binary layout — see
//! `proto/input-channel.md`.

use serde::{Deserialize, Serialize};

/// One key in a chord, identified by its set-1 scancode.
///
/// Scancodes rather than virtual-key codes so the chord means the same thing on every
/// keyboard layout and reaches DirectInput games that ignore synthesized VK input.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct KeyStroke {
    pub scancode: u16,
    /// `E0`-prefixed keys: arrows, right Ctrl/Alt, Win, media keys.
    pub extended: bool,
}

/// One step of a `run_actions` batch.
///
/// Internally tagged with `kind` so the phone can send a compact, self-describing list:
/// `{"kind":"key","keys":[...]}`, `{"kind":"text","text":"..."}`, etc. The host validates
/// the whole batch before starting it, so a refusal arrives before any side effects.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum ActionSpec {
    /// Press and release a chord. One to eight keys, like a plain `key_chord`.
    Key {
        keys: Vec<KeyStroke>,
    },
    /// Type committed text with `KEYEVENTF_UNICODE`.
    Text {
        text: String,
    },
    /// Spawn a program directly — no shell, no string parsing.
    Launch {
        path: String,
        args: Vec<String>,
    },
    /// Run `cmd /C <command>`. Refused unless the host was started with `--allow-shell`.
    Shell {
        command: String,
    },
    /// Wait before the next action.
    Delay {
        ms: u64,
    },
    /// Press and release one media key, e.g. `{"kind":"media","key":"play_pause"}`.
    /// The host validates `key` against its fixed virtual-key map before running the batch.
    Media {
        key: String,
    },
}

/// How the host should apply a pinch-zoom gesture.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ZoomMode {
    /// Use touch zoom for touch-native apps and `Ctrl+wheel` everywhere else.
    #[default]
    Auto,
    /// Try synthetic two-finger `PT_TOUCH` pinch, falling back to `Ctrl+wheel` on failure.
    Touch,
    /// Always use atomic `Ctrl+wheel`.
    CtrlWheel,
}

/// How the host maps virtual controller state onto Windows.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum GamepadMode {
    /// Use virtual Xbox 360 (ViGEmBus) when available, otherwise `WasdMouse`.
    #[default]
    Auto,
    /// Require virtual Xbox 360 (ViGEmBus) controller.
    XInput,
    /// Map sticks/triggers/buttons to WASD + mouse look + FPS/action keys (zero driver).
    WasdMouse,
    /// Map sticks/buttons to Arrow keys + Space/Z/X/C/Esc (zero driver).
    Arrows,
}

fn default_screen_max_width() -> u32 {
    960
}

fn default_screen_quality() -> u8 {
    68
}

fn default_screen_fps() -> u8 {
    16
}

/// Lifecycle phase of a pinch-zoom gesture on the control plane.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ZoomPhase {
    Begin,
    Update,
    End,
}

/// Display topology entry shared with the client for monitor map and cursor jump.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MonitorSpec {
    pub x: i32,
    pub y: i32,
    pub width: i32,
    pub height: i32,
    pub primary: bool,
}

/// Individual active Windows SMTC media session exposed for multi-player switching.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MediaSessionSpec {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub app: String,
    pub playing: bool,
    pub can_next: bool,
    pub can_prev: bool,
    #[serde(default)]
    pub position_ms: u64,
    #[serde(default)]
    pub duration_ms: u64,
    #[serde(default)]
    pub can_seek: bool,
}

/// CoreAudio session or master endpoint volume entry.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct AudioSessionSpec {
    pub pid: u32,
    pub name: String,
    pub exe: String,
    pub volume: f32,
    pub muted: bool,
    pub is_master: bool,
}

/// Running window or installed Start Menu app entry.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AppEntrySpec {
    pub name: String,
    pub exe: String,
    pub path: String,
    pub pid: Option<u32>,
    pub running: bool,
    #[serde(default)]
    pub background: bool,
    pub focused: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub title: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub icon_b64: Option<String>,
}

/// Frames the phone sends.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum ClientFrame {
    Hello {
        device_name: String,
        app_version: String,
        protocol: u16,
    },
    Ping {
        ts_us: u64,
    },
    /// Claim a session with the code shown on the host's console or a remembered trust token.
    PairRequest {
        #[serde(default)]
        code: String,
        /// Uncompressed SEC1 P-256 point, base64.
        pubkey: String,
        #[serde(default)]
        device_id: Option<String>,
        #[serde(default)]
        trust_token: Option<String>,
        #[serde(default)]
        remember: bool,
    },
    ClipboardPush {
        text: String,
    },
    /// Write text to the PC clipboard and immediately press Ctrl+V.
    ///
    /// One frame rather than two so the paste cannot race the clipboard write, and so a
    /// failed write never pastes whatever was on the clipboard before.
    ClipboardPaste {
        text: String,
    },
    /// Ask for the host's current clipboard. The answer is `clipboard_sync`.
    ClipboardRequest,
    /// Type Unicode text into whatever window has focus on the PC.
    ///
    /// Text, not scancodes: the phone's IME composes Chinese, emoji and autocorrect, and
    /// only the committed string is sent. The host injects it with `KEYEVENTF_UNICODE`, so
    /// it is layout-independent and arrives exactly as written.
    InsertText {
        text: String,
    },
    /// Press every key in order, then release them in reverse. Atomic: the host emits the
    /// whole chord in one `SendInput`, so a lost packet cannot leave a modifier down.
    KeyChord {
        keys: Vec<KeyStroke>,
    },
    /// Execute a batch of actions in order, then answer with exactly one `action_ack`.
    RunActions {
        id: u32,
        actions: Vec<ActionSpec>,
    },
    /// Semantic pinch-zoom gesture, riding TCP so held `Ctrl` or touch contacts are
    /// guaranteed an ordered `End` (and panic-released on disconnect).
    Zoom {
        phase: ZoomPhase,
        #[serde(default)]
        delta: f32,
        #[serde(default)]
        mode: ZoomMode,
    },
    MediaSessionRequest {
        #[serde(default, skip_serializing_if = "Option::is_none")]
        session_id: Option<String>,
    },
    MediaTransport {
        command: String,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        session_id: Option<String>,
    },
    MediaSeek {
        position_ms: i64,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        session_id: Option<String>,
    },
    AudioListRequest,
    AudioSetVolume {
        pid: u32,
        volume: f32,
    },
    AudioSetMute {
        pid: u32,
        muted: bool,
    },
    AppListRequest,
    AppAction {
        action: String,
        #[serde(default)]
        pid: Option<u32>,
        #[serde(default)]
        path: Option<String>,
    },
    ClipboardImageRequest,
    ClipboardImagePush {
        png_b64: String,
    },
    MonitorJump {
        x: i32,
        y: i32,
    },
    SetEdgeWrap {
        enabled: bool,
    },
    PowerAction {
        action: String,
    },
    FileTransferStart {
        id: String,
        name: String,
        size: u64,
    },
    FileTransferChunk {
        id: String,
        data_b64: String,
    },
    FileTransferEnd {
        id: String,
    },
    ClipboardFilesRequest,
    GamepadState {
        #[serde(default)]
        mode: GamepadMode,
        buttons: u16,
        lx: f32,
        ly: f32,
        rx: f32,
        ry: f32,
        lt: f32,
        rt: f32,
    },
    GamepadRelease,
    ScreenStreamStart {
        #[serde(default)]
        monitor_index: usize,
        #[serde(default = "default_screen_max_width")]
        max_width: u32,
        #[serde(default = "default_screen_quality")]
        quality: u8,
        #[serde(default = "default_screen_fps")]
        fps: u8,
    },
    ScreenStreamStop,
    ScreenTouch {
        #[serde(default)]
        monitor_index: usize,
        norm_x: f32,
        norm_y: f32,
        action: String,
    },
}

/// Frames the host sends back.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum ServerFrame {
    HelloAck {
        host_name: String,
        host_version: String,
        protocol: u16,
        monitors: usize,
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        monitor_list: Vec<MonitorSpec>,
        #[serde(default)]
        vigem_available: bool,
    },
    Pong {
        ts_us: u64,
    },
    /// Pairing accepted. Everything the client needs to derive the input keys.
    PairOk {
        host_name: String,
        host_pubkey: String,
        /// Base64, 16 bytes.
        salt: String,
        /// Four bytes, already a big-endian u32.
        nonce_prefix: u32,
        input_port: u16,
        monitors: usize,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        host_pin: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        trust_token: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        mac_address: Option<String>,
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        monitor_list: Vec<MonitorSpec>,
        #[serde(default)]
        vigem_available: bool,
    },
    PairError {
        message: String,
    },
    /// The host's clipboard changed, or a `clipboard_request` was answered.
    /// `None` means the clipboard is empty or withheld (password managers set a format
    /// that tells clipboard viewers to stay away).
    ClipboardSync {
        text: Option<String>,
    },
    /// A `clipboard_push` was written to the PC clipboard.
    ClipboardAck,
    /// Result of a `run_actions` batch. `id` echoes the request, so the client can match
    /// acknowledgements even when several batches are in flight.
    ActionAck {
        id: u32,
        ok: bool,
        message: Option<String>,
    },
    /// The foreground window changed: its executable file name (lowercased) and title.
    /// Emitted on change only, to every connected control client.
    ForegroundApp {
        exe: String,
        title: String,
    },
    MediaSession {
        title: String,
        artist: String,
        app: String,
        playing: bool,
        can_next: bool,
        can_prev: bool,
        #[serde(default)]
        position_ms: u64,
        #[serde(default)]
        duration_ms: u64,
        #[serde(default)]
        can_seek: bool,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        session_id: Option<String>,
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        sessions: Vec<MediaSessionSpec>,
    },
    AudioSessions {
        sessions: Vec<AudioSessionSpec>,
    },
    AppList {
        apps: Vec<AppEntrySpec>,
    },
    ClipboardImageSync {
        png_b64: Option<String>,
    },
    FileTransferAck {
        id: String,
        ok: bool,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        saved_path: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        message: Option<String>,
    },
    FileOffer {
        id: String,
        name: String,
        size: u64,
    },
    FileChunk {
        id: String,
        data_b64: String,
    },
    FileEnd {
        id: String,
        ok: bool,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        message: Option<String>,
    },
    ScreenFrame {
        monitor_index: usize,
        width: u32,
        height: u32,
        seq: u64,
        jpeg_b64: String,
    },
    ScreenInputFocus {
        editable: bool,
    },
    Error {
        message: String,
    },
}

/// Current protocol revision. Bumped whenever a frame shape changes incompatibly.
pub const PROTOCOL_VERSION: u16 = 6;

/// Classic Bluetooth RFCOMM Service UUID used for offline fallback transport.
pub const BT_SERVICE_UUID: &str = "e87f3d50-4a12-4c9b-9c3f-7a5af8000001";

/// Maximum number of actions in one `run_actions` batch.
pub const MAX_ACTIONS: usize = 64;

/// Longest single `delay` action, in milliseconds.
pub const MAX_ACTION_DELAY_MS: u64 = 30_000;

/// Defensive cap on the summed delay of a whole batch, in milliseconds.
///
/// Even with the per-delay cap, 64 delays would otherwise hold a session for over half an
/// hour. The same bound is used as a `tokio::time::timeout` on the entire run.
pub const MAX_ACTIONS_TOTAL_MS: u64 = 120_000;

/// Largest text one `insert_text` or `clipboard_push` may carry.
///
/// A phone types in bursts of a few dozen characters; this exists so a bug or a hostile
/// peer cannot make the host allocate or inject for minutes. Four MiB leaves room for a
/// real paste while staying under [`MAX_FRAME_BYTES`].
pub const MAX_TEXT_BYTES: usize = 4 * 1024 * 1024;

/// Maximum accepted control frame. Generous enough for a clipboard paste, small enough
/// that a hostile peer cannot make us allocate a gigabyte.
pub const MAX_FRAME_BYTES: usize = 8 * 1024 * 1024;

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hello_round_trips_as_tagged_json() {
        let frame = ClientFrame::Hello {
            device_name: "Pixel".into(),
            app_version: "0.1.0".into(),
            protocol: PROTOCOL_VERSION,
        };
        let json = serde_json::to_string(&frame).unwrap();
        assert!(
            json.contains("\"type\":\"hello\""),
            "unexpected shape: {json}"
        );

        let back: ClientFrame = serde_json::from_str(&json).unwrap();
        assert!(
            matches!(back, ClientFrame::Hello { protocol, .. } if protocol == PROTOCOL_VERSION)
        );
    }

    #[test]
    fn unknown_frame_type_is_rejected_not_ignored() {
        // A peer speaking a newer protocol must fail loudly, not half-work.
        let err = serde_json::from_str::<ClientFrame>(r#"{"type":"teleport"}"#);
        assert!(err.is_err());
    }

    #[test]
    fn key_chord_round_trips() {
        let frame = ClientFrame::KeyChord {
            keys: vec![
                KeyStroke {
                    scancode: 0x5B,
                    extended: true,
                },
                KeyStroke {
                    scancode: 0x0F,
                    extended: false,
                },
            ],
        };
        let json = serde_json::to_string(&frame).unwrap();
        assert!(
            json.contains("\"type\":\"key_chord\""),
            "unexpected: {json}"
        );
        let back: ClientFrame = serde_json::from_str(&json).unwrap();
        match back {
            ClientFrame::KeyChord { keys } => {
                assert_eq!(keys.len(), 2);
                assert_eq!(keys[0].scancode, 0x5B);
                assert!(keys[0].extended);
            }
            other => panic!("wrong frame: {other:?}"),
        }
    }

    #[test]
    fn unicode_text_survives_the_wire() {
        // The whole point of `insert_text`: nothing here is representable as a scancode.
        let text = "你好, 世界 — 🚀";
        let frame = ClientFrame::InsertText {
            text: text.to_string(),
        };
        let json = serde_json::to_string(&frame).unwrap();
        let back: ClientFrame = serde_json::from_str(&json).unwrap();
        match back {
            ClientFrame::InsertText { text: decoded } => assert_eq!(decoded, text),
            other => panic!("wrong frame: {other:?}"),
        }
    }

    #[test]
    fn clipboard_sync_can_say_nothing() {
        let frame = ServerFrame::ClipboardSync { text: None };
        let json = serde_json::to_string(&frame).unwrap();
        assert!(json.contains("\"type\":\"clipboard_sync\""), "{json}");
        let back: ServerFrame = serde_json::from_str(&json).unwrap();
        assert!(matches!(back, ServerFrame::ClipboardSync { text: None }));
    }

    #[test]
    fn foreground_app_round_trips_as_tagged_json() {
        let frame = ServerFrame::ForegroundApp {
            exe: "discord.exe".into(),
            title: "General — Discord".into(),
        };
        let json = serde_json::to_string(&frame).unwrap();
        assert_eq!(
            json,
            r#"{"type":"foreground_app","exe":"discord.exe","title":"General — Discord"}"#
        );
        let back: ServerFrame = serde_json::from_str(&json).unwrap();
        match back {
            ServerFrame::ForegroundApp { exe, title } => {
                assert_eq!(exe, "discord.exe");
                assert_eq!(title, "General — Discord");
            }
            other => panic!("wrong frame: {other:?}"),
        }
    }

    #[test]
    fn run_actions_round_trips_every_kind() {
        let actions = vec![
            ActionSpec::Key {
                keys: vec![
                    KeyStroke {
                        scancode: 29,
                        extended: false,
                    },
                    KeyStroke {
                        scancode: 0x1C,
                        extended: true,
                    },
                ],
            },
            ActionSpec::Text {
                text: "你好 🚀".into(),
            },
            ActionSpec::Launch {
                path: r"C:\path\app.exe".into(),
                args: vec!["--flag".into()],
            },
            ActionSpec::Shell {
                command: "echo hello".into(),
            },
            ActionSpec::Delay { ms: 250 },
            ActionSpec::Media {
                key: "play_pause".into(),
            },
        ];
        let frame = ClientFrame::RunActions {
            id: 7,
            actions: actions.clone(),
        };

        let json = serde_json::to_string(&frame).unwrap();
        for needle in [
            "\"type\":\"run_actions\"",
            "\"id\":7",
            "\"kind\":\"key\"",
            "\"kind\":\"text\"",
            "\"kind\":\"launch\"",
            "\"kind\":\"shell\"",
            "\"kind\":\"delay\"",
            "\"kind\":\"media\"",
            "\"key\":\"play_pause\"",
            "\"scancode\":29",
            "\"extended\":false",
            r#""path":"C:\\path\\app.exe""#,
        ] {
            assert!(json.contains(needle), "missing {needle} in {json}");
        }

        let back: ClientFrame = serde_json::from_str(&json).unwrap();
        match back {
            ClientFrame::RunActions { id, actions: decoded } => {
                assert_eq!(id, 7);
                assert_eq!(decoded, actions);
            }
            other => panic!("wrong frame: {other:?}"),
        }
    }

    #[test]
    fn action_specs_match_the_exact_wire_shapes() {
        let key: ActionSpec = serde_json::from_str(
            r#"{"kind":"key","keys":[{"scancode":29,"extended":false}]}"#,
        )
        .unwrap();
        assert_eq!(
            key,
            ActionSpec::Key {
                keys: vec![KeyStroke {
                    scancode: 29,
                    extended: false
                }]
            }
        );

        assert_eq!(
            serde_json::from_str::<ActionSpec>(r#"{"kind":"text","text":"hi"}"#).unwrap(),
            ActionSpec::Text { text: "hi".into() }
        );
        assert_eq!(
            serde_json::from_str::<ActionSpec>(
                r#"{"kind":"launch","path":"C:\\path\\app.exe","args":["--flag"]}"#
            )
            .unwrap(),
            ActionSpec::Launch {
                path: r"C:\path\app.exe".into(),
                args: vec!["--flag".into()]
            }
        );
        assert_eq!(
            serde_json::from_str::<ActionSpec>(r#"{"kind":"shell","command":"echo hi"}"#)
                .unwrap(),
            ActionSpec::Shell {
                command: "echo hi".into()
            }
        );
        assert_eq!(
            serde_json::from_str::<ActionSpec>(r#"{"kind":"delay","ms":250}"#).unwrap(),
            ActionSpec::Delay { ms: 250 }
        );
    }

    #[test]
    fn media_action_round_trips_as_tagged_json() {
        let frame = ClientFrame::RunActions {
            id: 9,
            actions: vec![ActionSpec::Media {
                key: "play_pause".into(),
            }],
        };
        let json = serde_json::to_string(&frame).unwrap();
        assert!(
            json.contains(r#""kind":"media","key":"play_pause""#),
            "unexpected shape: {json}"
        );
        let back: ClientFrame = serde_json::from_str(&json).unwrap();
        match back {
            ClientFrame::RunActions { id, actions } => {
                assert_eq!(id, 9);
                assert_eq!(actions, vec![ActionSpec::Media { key: "play_pause".into() }]);
            }
            other => panic!("wrong frame: {other:?}"),
        }

        // The exact wire form the phone will send, with no envelope around it.
        assert_eq!(
            serde_json::from_str::<ActionSpec>(r#"{"kind":"media","key":"volume_up"}"#).unwrap(),
            ActionSpec::Media {
                key: "volume_up".into()
            }
        );
    }

    #[test]
    fn unknown_action_kind_is_rejected() {
        assert!(
            serde_json::from_str::<ActionSpec>(r#"{"kind":"teleport","x":1}"#).is_err()
        );
    }

    #[test]
    fn action_ack_round_trips_with_and_without_a_message() {
        for (id, ok, message) in [(1, true, None), (2, false, Some("shell disabled".into()))] {
            let frame = ServerFrame::ActionAck {
                id,
                ok,
                message: message.clone(),
            };
            let json = serde_json::to_string(&frame).unwrap();
            assert!(json.contains("\"type\":\"action_ack\""), "{json}");
            let back: ServerFrame = serde_json::from_str(&json).unwrap();
            match back {
                ServerFrame::ActionAck {
                    id: back_id,
                    ok: back_ok,
                    message: back_message,
                } => {
                    assert_eq!(back_id, id);
                    assert_eq!(back_ok, ok);
                    assert_eq!(back_message, message);
                }
                other => panic!("wrong frame: {other:?}"),
            }
        }
    }

    #[test]
    fn zoom_frame_round_trips_and_defaults_mode() {
        let begin: ClientFrame = serde_json::from_str(r#"{"type":"zoom","phase":"begin"}"#).unwrap();
        assert!(matches!(
            begin,
            ClientFrame::Zoom {
                phase: ZoomPhase::Begin,
                delta,
                mode: ZoomMode::Auto,
            } if delta == 0.0
        ));

        let update = ClientFrame::Zoom {
            phase: ZoomPhase::Update,
            delta: 0.75,
            mode: ZoomMode::CtrlWheel,
        };
        let json = serde_json::to_string(&update).unwrap();
        assert!(json.contains(r#""type":"zoom""#), "{json}");
        assert!(json.contains(r#""phase":"update""#), "{json}");
        assert!(json.contains(r#""mode":"ctrl_wheel""#), "{json}");
        let back: ClientFrame = serde_json::from_str(&json).unwrap();
        assert!(matches!(
            back,
            ClientFrame::Zoom {
                phase: ZoomPhase::Update,
                delta,
                mode: ZoomMode::CtrlWheel,
            } if (delta - 0.75).abs() < 1e-6
        ));
    }

    #[test]
    fn protocol_version_is_six() {
        assert_eq!(PROTOCOL_VERSION, 6);
    }

    #[test]
    fn phase_five_and_six_frames_round_trip() {
        let vol = ClientFrame::AudioSetVolume {
            pid: 4242,
            volume: 0.65,
        };
        let vol_json = serde_json::to_string(&vol).unwrap();
        assert!(vol_json.contains(r#""type":"audio_set_volume""#));
        assert!(matches!(
            serde_json::from_str::<ClientFrame>(&vol_json).unwrap(),
            ClientFrame::AudioSetVolume { pid: 4242, .. }
        ));

        let pwr = ClientFrame::PowerAction {
            action: "lock".into(),
        };
        let pwr_json = serde_json::to_string(&pwr).unwrap();
        assert!(matches!(
            serde_json::from_str::<ClientFrame>(&pwr_json).unwrap(),
            ClientFrame::PowerAction { action } if action == "lock"
        ));
    }

    #[test]
    fn media_seek_and_timeline_round_trip() {
        let seek = ClientFrame::MediaSeek {
            position_ms: 42_500,
            session_id: Some("Spotify.exe".into()),
        };
        let seek_json = serde_json::to_string(&seek).unwrap();
        assert!(seek_json.contains(r#""type":"media_seek""#), "{seek_json}");
        assert!(matches!(
            serde_json::from_str::<ClientFrame>(&seek_json).unwrap(),
            ClientFrame::MediaSeek { position_ms: 42_500, session_id: Some(ref id) } if id == "Spotify.exe"
        ));

        let req_legacy: ClientFrame =
            serde_json::from_str(r#"{"type":"media_session_request"}"#).unwrap();
        assert!(matches!(
            req_legacy,
            ClientFrame::MediaSessionRequest { session_id: None }
        ));

        let session = ServerFrame::MediaSession {
            title: "Song".into(),
            artist: "Artist".into(),
            app: "Spotify".into(),
            playing: true,
            can_next: true,
            can_prev: false,
            position_ms: 12_345,
            duration_ms: 180_000,
            can_seek: true,
            session_id: Some("Spotify".into()),
            sessions: vec![MediaSessionSpec {
                id: "Spotify".into(),
                title: "Song".into(),
                artist: "Artist".into(),
                app: "Spotify".into(),
                playing: true,
                can_next: true,
                can_prev: false,
                position_ms: 12_345,
                duration_ms: 180_000,
                can_seek: true,
            }],
        };
        let session_json = serde_json::to_string(&session).unwrap();
        assert!(matches!(
            serde_json::from_str::<ServerFrame>(&session_json).unwrap(),
            ServerFrame::MediaSession {
                can_next: true,
                can_prev: false,
                position_ms: 12_345,
                duration_ms: 180_000,
                can_seek: true,
                session_id: Some(_),
                ref sessions,
                ..
            } if sessions.len() == 1
        ));

        let legacy: ServerFrame = serde_json::from_str(
            r#"{"type":"media_session","title":"T","artist":"A","app":"C","playing":false,"can_next":false,"can_prev":false}"#,
        )
        .unwrap();
        assert!(matches!(
            legacy,
            ServerFrame::MediaSession {
                position_ms: 0,
                duration_ms: 0,
                can_seek: false,
                session_id: None,
                ref sessions,
                ..
            } if sessions.is_empty()
        ));
        assert_eq!(BT_SERVICE_UUID.len(), 36);
    }

    #[test]
    fn gamepad_and_screen_frames_round_trip() {
        let pad = ClientFrame::GamepadState {
            mode: GamepadMode::Auto,
            buttons: 0x1001,
            lx: 0.5,
            ly: -0.75,
            rx: 0.1,
            ry: 0.0,
            lt: 0.0,
            rt: 0.9,
        };
        let pad_json = serde_json::to_string(&pad).unwrap();
        assert!(pad_json.contains("\"type\":\"gamepad_state\""));
        let pad_back: ClientFrame = serde_json::from_str(&pad_json).unwrap();
        assert!(matches!(
            pad_back,
            ClientFrame::GamepadState {
                buttons: 0x1001,
                ..
            }
        ));

        let start =
            serde_json::from_str::<ClientFrame>(r#"{"type":"screen_stream_start"}"#).unwrap();
        assert!(matches!(
            start,
            ClientFrame::ScreenStreamStart {
                monitor_index: 0,
                max_width: 960,
                quality: 68,
                fps: 16,
            }
        ));

        let frame = ServerFrame::ScreenFrame {
            monitor_index: 1,
            width: 960,
            height: 540,
            seq: 42,
            jpeg_b64: "abc".into(),
        };
        let fjson = serde_json::to_string(&frame).unwrap();
        assert!(fjson.contains("\"type\":\"screen_frame\""));
    }
}
