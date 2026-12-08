//! Binary codec for the UDP input plane.
//!
//! 20-byte header, then an AEAD-sealed event batch:
//!
//! ```text
//!  0   2   3   4        8              16        20
//!  +---+---+---+--------+--------------+---------+----------------+
//!  | G R |ver|typ| seq u32| counter u64 | prefix  | ciphertext+tag |
//!  +---+---+---+--------+--------------+---------+----------------+
//! ```
//!
//! The header is the AEAD's additional authenticated data, so `seq`, `counter`, and `prefix`
//! cannot be altered without the packet failing to open.

use anox_input::{Button, InputEvent};

pub const HEADER_LEN: usize = 20;
pub const MAGIC: [u8; 2] = *b"GR";
pub const VERSION: u8 = 1;
pub const TYPE_INPUT: u8 = 1;
pub const MAX_EVENTS: usize = 64;

const EV_POINTER: u8 = 0x01;
const EV_BUTTON: u8 = 0x02;
const EV_WHEEL: u8 = 0x03;

#[derive(Debug, thiserror::Error)]
pub enum DecodeError {
    #[error("packet shorter than the header")]
    ShortHeader,
    #[error("bad magic")]
    BadMagic,
    #[error("unsupported version {0}")]
    Version(u8),
    #[error("unknown packet type {0}")]
    PacketType(u8),
    #[error("event batch is malformed")]
    Malformed,
    #[error("event type {0} is unknown")]
    UnknownEvent(u8),
    #[error("more than {MAX_EVENTS} events")]
    TooMany,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Header {
    pub seq: u32,
    pub counter: u64,
    pub prefix: [u8; 4],
}

pub fn build_header(seq: u32, counter: u64, prefix: [u8; 4]) -> [u8; HEADER_LEN] {
    let mut header = [0u8; HEADER_LEN];
    header[0..2].copy_from_slice(&MAGIC);
    header[2] = VERSION;
    header[3] = TYPE_INPUT;
    header[4..8].copy_from_slice(&seq.to_be_bytes());
    header[8..16].copy_from_slice(&counter.to_be_bytes());
    header[16..20].copy_from_slice(&prefix);
    header
}

pub fn parse_header(buf: &[u8]) -> Result<Header, DecodeError> {
    if buf.len() < HEADER_LEN {
        return Err(DecodeError::ShortHeader);
    }
    if buf[0..2] != MAGIC {
        return Err(DecodeError::BadMagic);
    }
    if buf[2] != VERSION {
        return Err(DecodeError::Version(buf[2]));
    }
    if buf[3] != TYPE_INPUT {
        return Err(DecodeError::PacketType(buf[3]));
    }

    let mut seq = [0u8; 4];
    seq.copy_from_slice(&buf[4..8]);
    let mut counter = [0u8; 8];
    counter.copy_from_slice(&buf[8..16]);
    let mut prefix = [0u8; 4];
    prefix.copy_from_slice(&buf[16..20]);

    Ok(Header {
        seq: u32::from_be_bytes(seq),
        counter: u64::from_be_bytes(counter),
        prefix,
    })
}

pub fn encode_events(events: &[InputEvent]) -> Result<Vec<u8>, DecodeError> {
    let encodable_count = events
        .iter()
        .filter(|e| !matches!(e, InputEvent::Key { .. }))
        .count();
    if encodable_count > MAX_EVENTS {
        return Err(DecodeError::TooMany);
    }

    let mut out = Vec::with_capacity(1 + encodable_count * 9);
    out.push(encodable_count as u8);

    for event in events {
        match *event {
            InputEvent::Pointer { dx, dy } => {
                out.push(EV_POINTER);
                out.extend_from_slice(&dx.to_le_bytes());
                out.extend_from_slice(&dy.to_le_bytes());
            }
            InputEvent::Button { button, pressed } => {
                out.push(EV_BUTTON);
                out.push(match button {
                    Button::Left => 0,
                    Button::Right => 1,
                    Button::Middle => 2,
                    Button::Back => 3,
                    Button::Forward => 4,
                });
                out.push(u8::from(pressed));
            }
            InputEvent::Wheel { dx, dy } => {
                out.push(EV_WHEEL);
                out.extend_from_slice(&dx.to_le_bytes());
                out.extend_from_slice(&dy.to_le_bytes());
            }
            // Keys travel on the reliable control channel; they are never expected here.
            InputEvent::Key { .. } => {}
        }
    }

    Ok(out)
}

pub fn decode_events(buf: &[u8]) -> Result<Vec<InputEvent>, DecodeError> {
    let Some((&count, mut rest)) = buf.split_first() else {
        return Err(DecodeError::Malformed);
    };
    let count = count as usize;
    if count > MAX_EVENTS {
        return Err(DecodeError::TooMany);
    }

    let mut events = Vec::with_capacity(count);

    for _ in 0..count {
        let (&kind, tail) = rest.split_first().ok_or(DecodeError::Malformed)?;
        rest = tail;

        match kind {
            EV_POINTER | EV_WHEEL => {
                if rest.len() < 8 {
                    return Err(DecodeError::Malformed);
                }
                let dx = f32::from_le_bytes(rest[0..4].try_into().unwrap());
                let dy = f32::from_le_bytes(rest[4..8].try_into().unwrap());
                rest = &rest[8..];
                if !dx.is_finite() || !dy.is_finite() {
                    return Err(DecodeError::Malformed);
                }
                events.push(if kind == EV_POINTER {
                    InputEvent::Pointer { dx, dy }
                } else {
                    InputEvent::Wheel { dx, dy }
                });
            }
            EV_BUTTON => {
                if rest.len() < 2 {
                    return Err(DecodeError::Malformed);
                }
                let button = match rest[0] {
                    0 => Button::Left,
                    1 => Button::Right,
                    2 => Button::Middle,
                    3 => Button::Back,
                    4 => Button::Forward,
                    other => return Err(DecodeError::UnknownEvent(other)),
                };
                let pressed = rest[1] != 0;
                rest = &rest[2..];
                events.push(InputEvent::Button { button, pressed });
            }
            other => return Err(DecodeError::UnknownEvent(other)),
        }
    }

    if !rest.is_empty() {
        return Err(DecodeError::Malformed);
    }

    Ok(events)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn header_round_trips() {
        let header = build_header(7, 0x0102030405060708, [0xaa, 0xbb, 0xcc, 0xdd]);
        let parsed = parse_header(&header).unwrap();
        assert_eq!(parsed.seq, 7);
        assert_eq!(parsed.counter, 0x0102030405060708);
        assert_eq!(parsed.prefix, [0xaa, 0xbb, 0xcc, 0xdd]);
    }

    #[test]
    fn header_rejects_garbage() {
        assert!(matches!(
            parse_header(&[0; 4]),
            Err(DecodeError::ShortHeader)
        ));

        let mut header = build_header(1, 1, [0; 4]);
        header[0] = b'X';
        assert!(matches!(parse_header(&header), Err(DecodeError::BadMagic)));

        let mut header = build_header(1, 1, [0; 4]);
        header[2] = 99;
        assert!(matches!(
            parse_header(&header),
            Err(DecodeError::Version(99))
        ));
    }

    #[test]
    fn events_round_trip() {
        let events = vec![
            InputEvent::Pointer {
                dx: 12.5,
                dy: -3.25,
            },
            InputEvent::Button {
                button: Button::Right,
                pressed: true,
            },
            InputEvent::Wheel { dx: 0.0, dy: -1.0 },
            InputEvent::Pointer { dx: 1.0, dy: 2.0 },
        ];
        let encoded = encode_events(&events).unwrap();
        assert_eq!(decode_events(&encoded).unwrap(), events);
    }

    #[test]
    fn empty_batch_is_valid() {
        let encoded = encode_events(&[]).unwrap();
        assert_eq!(encoded, vec![0]);
        assert!(decode_events(&encoded).unwrap().is_empty());
    }

    #[test]
    fn malformed_batches_are_rejected() {
        // Declares two events but contains one.
        assert!(decode_events(&[2, EV_POINTER, 0, 0, 0, 0, 0, 0, 0]).is_err());
        // Truncated float.
        assert!(decode_events(&[1, EV_POINTER, 0, 0]).is_err());
        // Unknown event.
        assert!(decode_events(&[1, 0x7f]).is_err());
        // Trailing bytes.
        assert!(decode_events(&[0, 1]).is_err());
        // NaN must not reach the injector.
        let mut nan = vec![1, EV_POINTER];
        nan.extend_from_slice(&f32::NAN.to_le_bytes());
        nan.extend_from_slice(&0f32.to_le_bytes());
        assert!(decode_events(&nan).is_err());
    }
}
