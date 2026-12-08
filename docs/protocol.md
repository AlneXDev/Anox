# Protocol

Two planes. They exist separately because they have opposite requirements.

| Plane | Transport | Rules |
|---|---|---|
| Control | TCP 47632 | Ordered, reliable, length-prefixed JSON. Keys, clipboard, state pushes. |
| Input | UDP 47633 | Unordered, no retransmit, AEAD, hand-rolled binary. Pointer and touch only. |
| Discovery | mDNS `_anox._udp.local` | Name, port, device id, TLS SPKI pin. |

A lost key-up is a stuck key, so keys never ride the unreliable plane. A lost pointer frame
is one dropped pixel, so pointer frames never wait for acknowledgement.

## Control frames

Wire format: `u32` big-endian length, then that many bytes of UTF-8 JSON. Frames larger than
8 MiB are rejected before allocation.

```jsonc
// client → host
{"type":"hello","device_name":"Pixel","app_version":"0.1.0","protocol":6}
{"type":"pair_request","code":"LIVE-01","pubkey":"...","device_id":"...","trust_token":null,"remember":true}
{"type":"run_actions","id":9,"actions":[{"kind":"media","key":"play_pause"}]}
{"type":"ping","ts_us":1730000000000000}
{"type":"run_actions","id":7,"actions":[{"kind":"key","keys":[{"scancode":29,"extended":false},{"scancode":46,"extended":false}]},{"kind":"delay","ms":250},{"kind":"text","text":"done"}]}
{"type":"clipboard_push","text":"..."}
{"type":"clipboard_paste","text":"..."}
{"type":"clipboard_request"}
{"type":"clipboard_image_request"}
{"type":"clipboard_image_push","png_b64":"..."}
{"type":"insert_text","text":"你好, 世界 🚀"}
{"type":"key_chord","keys":[{"scancode":91,"extended":true},{"scancode":15,"extended":false}]}
{"type":"zoom","phase":"begin","delta":0.0,"mode":"auto"}
{"type":"zoom","phase":"update","delta":0.5,"mode":"auto"}
{"type":"zoom","phase":"end","delta":0.0,"mode":"auto"}
{"type":"media_session_request"}
{"type":"media_transport","command":"play_pause"}
{"type":"audio_list_request"}
{"type":"audio_set_volume","pid":0,"volume":0.75}
{"type":"audio_set_mute","pid":0,"muted":false}
{"type":"app_list_request"}
{"type":"app_action","action":"focus","pid":1234}
{"type":"monitor_jump","x":960,"y":540}
{"type":"set_edge_wrap","enabled":true}
{"type":"power_action","action":"lock"}

// host → client
{"type":"hello_ack","host_name":"Anox Host","host_version":"0.1.0","protocol":6,"monitors":2,"monitor_list":[...]}
{"type":"pair_ok","host_name":"Anox Host","host_pubkey":"...","salt":"...","nonce_prefix":1,"input_port":47633,"monitors":2,"host_pin":"...","trust_token":"...","monitor_list":[...]}
{"type":"pong","ts_us":1730000000000000}
{"type":"action_ack","id":7,"ok":true,"message":null}
{"type":"action_ack","id":8,"ok":false,"message":"shell actions are disabled on the host"}
{"type":"foreground_app","exe":"obs64.exe","title":"Scene — OBS Studio"}
{"type":"clipboard_sync","text":"copied on the PC"}
{"type":"clipboard_sync","text":null}
{"type":"clipboard_image_sync","png_b64":"..."}
{"type":"clipboard_ack"}
{"type":"media_session","title":"Track","artist":"Artist","app":"Spotify","playing":true,"can_next":true,"can_prev":true}
{"type":"audio_sessions","sessions":[{"pid":0,"name":"Master","exe":"system","volume":0.8,"muted":false,"is_master":true}]}
{"type":"app_list","apps":[{"name":"Visual Studio Code","exe":"code.exe","path":"...","pid":1234,"running":true,"focused":true}]}
{"type":"error","message":"..."}
```

`key_chord` is atomic at the wire level: one frame contains the whole chord, so a lost
packet can never strand a modifier. The host presses modifiers first, holds them ~30 ms
while the remaining keys are pressed and released, then releases the modifiers in reverse.
Without that hold, applications see the bare letter instead of the combination. Scancodes
(set 1) rather than virtual-key codes, so the chord is layout-independent and reaches
DirectInput. Three-finger gestures use it — Task View, virtual desktops, Search, Action
Center.

`insert_text` carries committed Unicode only. The phone's IME composes locally (pinyin,
autocorrect, emoji) and sends the final string; the host injects it with
`KEYEVENTF_UNICODE`. Text is capped at `MAX_TEXT_BYTES` (4 MiB) per frame.

`clipboard_sync` is pushed when the PC clipboard changes and as the answer to
`clipboard_request`. `text: null` means the clipboard is empty, unavailable, or **withheld**
because the owner set `ExcludeClipboardContentFromMonitorProcessing` / `Clipboard Viewer
Ignore` — the password-manager markers. The host never reads those contents, so a secret
cannot cross the wire even if the phone asked.

`clipboard_paste` sets the PC clipboard and presses Ctrl+V in one host-side handler. Doing
it as one frame is what stops a failed write from pasting the previous contents.

`foreground_app` is pushed (not requested) whenever the focused Windows window changes:
`exe` is the lower-cased file name and `title` is capped at 256 characters. The host polls
every 350 ms and publishes only on a real change; the client decides whether to swap decks.

`run_actions` is one atomic batch for a deck cell. `kind` is one of `key` (scancode chord),
`text` (Unicode), `media` (`key`: play_pause / next / prev / stop / volume_up / volume_down /
mute, injected as extended virtual keys), `launch` (`path` + `args`, spawned directly with no shell), `shell`
(`command`, refused unless the host was started with `--allow-shell`), or `delay` (`ms`).
The host validates the whole batch before starting it, runs the steps in order, and answers
once with `action_ack` echoing `id`; a refusal never half-executes a macro.

`zoom` carries semantic pinch-zoom phases (`begin`, `update`, `end`) over TCP so held
modifiers or touch contacts are guaranteed an ordered `end` (and panic-released on
disconnect). `mode` is `auto` (synthetic `PT_TOUCH` pinch on touch-native apps, `Ctrl+wheel`
everywhere else), `touch` (tries `PT_TOUCH` with automatic `Ctrl+wheel` fallback), or
`ctrl_wheel`.

Unknown `type` values are a hard error, not something to skip. A peer speaking a newer
protocol must fail loudly rather than half-work.

`protocol` is currently `6`. Bump it on any incompatible frame change.

Discovery advertises `_anox._udp.local.` via mDNS with TXT records `name`, `pin` (SHA-256 of the
host's uncompressed SEC1 P-256 public key), `proto`, and `udp_port`. QR pairing encodes
`anox://pair?host=<ip>&port=<port>&code=<code>&pin=<pin>&name=<name>`.

## Input channel (UDP)

Hand-rolled binary, because this is the hot path. 20-byte header, then the sealed event batch:

```
 0   2   3   4        8              16        20
 +---+---+---+--------+--------------+---------+----------------+
 | G R |ver|typ| seq u32| counter u64 | prefix  | ciphertext+tag |
 +---+---+---+--------+--------------+---------+----------------+
```

The header is the AEAD's additional authenticated data: `seq`, `counter`, and `prefix` cannot
be altered without the packet failing to open. `counter` is also the replay-window key.
The plaintext begins with a `u8` event count, then that many events, so one datagram is one
coalesced batch.

| Type | Payload | Status |
|---|---|---|
| `0x01` POINTER | `dx f32`, `dy f32` — relative, never absolute | implemented |
| `0x02` BUTTON | `button u8`, `state u8` | implemented |
| `0x03` WHEEL | `dx f32`, `dy f32` | implemented |
| `0x04` TOUCH | `contact u8`, `phase u8`, `x f32`, `y f32` | reserved |

Keys do not appear here. They ride the control plane, and chords are atomic, because a lost
key-up is a stuck key.

Relative deltas, not absolute coordinates: no DPI scaling math, no 65535 quantisation, and
the OS acceleration curve behaves exactly as it does for a real mouse.

### Coalescing

The host sums consecutive pointer deltas between drains into a single `SendInput` call
(`anox-input::coalesce`). Lossless for relative motion, and it cuts 120 syscalls/sec down
to a handful. Buttons and keys are never reordered relative to motion — a click must land
where the user saw the cursor.

### Security (Phase 1)

- X25519 ECDH over the TLS control channel, HKDF-SHA256, per-direction XChaCha20-Poly1305.
- Replay window on `seq`.
- Keys rotate per session; nothing persists across reconnects.
