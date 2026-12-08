//! Windows System Media Transport Controls (SMTC) multi-session integration.
//!
//! Enumerates every active Windows SMTC media player session (`GetSessions()`), exposes them
//! individually with stable IDs for multi-player switching (e.g. Spotify, YouTube, YT Music, VLC),
//! and dispatches transport/seek commands directly to the targeted session.

use std::collections::HashMap;
use windows::Media::Control::{
    GlobalSystemMediaTransportControlsSession,
    GlobalSystemMediaTransportControlsSessionManager,
    GlobalSystemMediaTransportControlsSessionPlaybackStatus,
};
use windows::Win32::System::Com::{COINIT_MULTITHREADED, CoInitializeEx, CoUninitialize};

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

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MediaState {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub app: String,
    pub playing: bool,
    pub can_next: bool,
    pub can_prev: bool,
    pub position_ms: u64,
    pub duration_ms: u64,
    pub can_seek: bool,
}

#[derive(Debug, Clone, Default)]
pub struct MediaSnapshot {
    pub selected: Option<MediaState>,
    pub sessions: Vec<MediaState>,
}

fn read_session_state(
    session: &GlobalSystemMediaTransportControlsSession,
    id: String,
) -> MediaState {
    let props = session
        .TryGetMediaPropertiesAsync()
        .ok()
        .and_then(|op| op.join().ok());
    let title = props
        .as_ref()
        .and_then(|p| p.Title().ok())
        .map(|s| s.to_string_lossy())
        .unwrap_or_default();
    let artist = props
        .as_ref()
        .and_then(|p| p.Artist().ok())
        .map(|s| s.to_string_lossy())
        .unwrap_or_default();
    let app = session
        .SourceAppUserModelId()
        .ok()
        .map(|s| s.to_string_lossy())
        .unwrap_or_default();

    let playback = session.GetPlaybackInfo().ok();
    let playing = playback
        .as_ref()
        .and_then(|p| p.PlaybackStatus().ok())
        == Some(GlobalSystemMediaTransportControlsSessionPlaybackStatus::Playing);
    let controls = playback.as_ref().and_then(|p| p.Controls().ok());
    let can_next = controls
        .as_ref()
        .and_then(|c| c.IsNextEnabled().ok())
        .unwrap_or(true);
    let can_prev = controls
        .as_ref()
        .and_then(|c| c.IsPreviousEnabled().ok())
        .unwrap_or(true);
    let timeline = session.GetTimelineProperties().ok();
    let start_ticks = timeline
        .as_ref()
        .and_then(|t| t.StartTime().ok())
        .map(|t| t.duration)
        .unwrap_or(0);
    let end_ticks = timeline
        .as_ref()
        .and_then(|t| t.EndTime().ok())
        .map(|t| t.duration)
        .unwrap_or(0);
    let pos_ticks = timeline
        .as_ref()
        .and_then(|t| t.Position().ok())
        .map(|t| t.duration)
        .unwrap_or(0);
    let span_ticks = end_ticks.saturating_sub(start_ticks).max(0);
    let duration_ms = (span_ticks / 10_000) as u64;
    let position_ms = (pos_ticks.saturating_sub(start_ticks).clamp(0, span_ticks) / 10_000) as u64;
    let can_seek = controls
        .as_ref()
        .and_then(|c| c.IsPlaybackPositionEnabled().ok())
        .unwrap_or(false)
        && duration_ms > 0;

    MediaState {
        id,
        title,
        artist,
        app,
        playing,
        can_next,
        can_prev,
        position_ms,
        duration_ms,
        can_seek,
    }
}

fn enumerate_sessions(
    manager: &GlobalSystemMediaTransportControlsSessionManager,
) -> Vec<(String, GlobalSystemMediaTransportControlsSession)> {
    let Ok(list) = manager.GetSessions() else {
        return manager
            .GetCurrentSession()
            .ok()
            .map(|s| {
                let app = s
                    .SourceAppUserModelId()
                    .ok()
                    .map(|v| v.to_string_lossy())
                    .unwrap_or_default();
                vec![(app, s)]
            })
            .unwrap_or_default();
    };

    let count = list.Size().unwrap_or(0);
    let mut seen_counts: HashMap<String, usize> = HashMap::new();
    let mut out = Vec::with_capacity(count as usize);
    for idx in 0..count {
        let Ok(session) = list.GetAt(idx) else {
            continue;
        };
        let app = session
            .SourceAppUserModelId()
            .ok()
            .map(|v| v.to_string_lossy())
            .unwrap_or_default();
        let occ = seen_counts.entry(app.clone()).or_insert(0);
        let id = if *occ == 0 {
            app
        } else {
            format!("{app}#{occ}")
        };
        *occ += 1;
        out.push((id, session));
    }
    out
}

fn resolve_target_session(
    manager: &GlobalSystemMediaTransportControlsSessionManager,
    target_id: Option<&str>,
) -> Option<GlobalSystemMediaTransportControlsSession> {
    let sessions = enumerate_sessions(manager);
    if let Some(target) = target_id {
        if let Some((_, s)) = sessions.iter().find(|(id, _)| id == target) {
            return Some(s.clone());
        }
        let base_app = target.split('#').next().unwrap_or(target);
        if let Some((_, s)) = sessions.iter().find(|(id, _)| id.split('#').next() == Some(base_app))
        {
            return Some(s.clone());
        }
        return None;
    }
    manager
        .GetCurrentSession()
        .ok()
        .or_else(|| sessions.into_iter().next().map(|(_, s)| s))
}

pub fn current_snapshot(target_id: Option<&str>) -> MediaSnapshot {
    let _com = ComGuard::enter();
    let Some(manager) = GlobalSystemMediaTransportControlsSessionManager::RequestAsync()
        .ok()
        .and_then(|op| op.join().ok())
    else {
        return MediaSnapshot::default();
    };

    let enumerated = enumerate_sessions(&manager);
    let mut states = Vec::with_capacity(enumerated.len());
    for (id, session) in &enumerated {
        states.push(read_session_state(session, id.clone()));
    }

    let selected = if let Some(target) = target_id {
        states
            .iter()
            .find(|s| s.id == target)
            .cloned()
            .or_else(|| {
                let base_app = target.split('#').next().unwrap_or(target);
                states
                    .iter()
                    .find(|s| s.id.split('#').next() == Some(base_app))
                    .cloned()
            })
    } else {
        None
    };

    let selected = selected.or_else(|| {
        if let Ok(cur) = manager.GetCurrentSession() {
            let cur_app = cur
                .SourceAppUserModelId()
                .ok()
                .map(|s| s.to_string_lossy())
                .unwrap_or_default();
            let cur_title = cur
                .TryGetMediaPropertiesAsync()
                .ok()
                .and_then(|op| op.join().ok())
                .and_then(|p| p.Title().ok())
                .map(|s| s.to_string_lossy())
                .unwrap_or_default();
            states
                .iter()
                .find(|s| s.app == cur_app && s.title == cur_title)
                .cloned()
                .or_else(|| states.iter().find(|s| s.app == cur_app).cloned())
                .or_else(|| Some(read_session_state(&cur, cur_app)))
        } else {
            states.first().cloned()
        }
    });

    MediaSnapshot {
        selected,
        sessions: states,
    }
}

pub fn current_state() -> Option<MediaState> {
    current_snapshot(None).selected
}

pub fn seek(position_ms: i64, target_id: Option<&str>) -> bool {
    let _com = ComGuard::enter();
    let Ok(op) = GlobalSystemMediaTransportControlsSessionManager::RequestAsync() else {
        return false;
    };
    let Ok(manager) = op.join() else {
        return false;
    };
    let Some(session) = resolve_target_session(&manager, target_id) else {
        return false;
    };
    let start_ticks = session
        .GetTimelineProperties()
        .ok()
        .and_then(|t| t.StartTime().ok())
        .map(|t| t.duration)
        .unwrap_or(0);
    let clamped_ms = position_ms.max(0);
    let target_ticks = start_ticks.saturating_add(clamped_ms.saturating_mul(10_000));
    session
        .TryChangePlaybackPositionAsync(target_ticks)
        .ok()
        .and_then(|f| f.join().ok())
        .unwrap_or(false)
}

pub fn transport(command: &str, target_id: Option<&str>) -> bool {
    let _com = ComGuard::enter();
    let Some(manager) = GlobalSystemMediaTransportControlsSessionManager::RequestAsync()
        .ok()
        .and_then(|op| op.join().ok())
    else {
        return target_id.is_none() && crate::input::press_media_key(command) > 0;
    };
    let Some(session) = resolve_target_session(&manager, target_id) else {
        return target_id.is_none() && crate::input::press_media_key(command) > 0;
    };

    let handled = match command {
        "play_pause" => session
            .TryTogglePlayPauseAsync()
            .ok()
            .and_then(|f| f.join().ok())
            .unwrap_or(false),
        "next" => session
            .TrySkipNextAsync()
            .ok()
            .and_then(|f| f.join().ok())
            .unwrap_or(false),
        "prev" => session
            .TrySkipPreviousAsync()
            .ok()
            .and_then(|f| f.join().ok())
            .unwrap_or(false),
        "stop" => session
            .TryStopAsync()
            .ok()
            .and_then(|f| f.join().ok())
            .unwrap_or(false),
        _ => false,
    };

    if handled {
        true
    } else if target_id.is_none() {
        crate::input::press_media_key(command) > 0
    } else {
        false
    }
}
