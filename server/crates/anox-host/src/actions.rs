//! Phase 4: host-side execution of `run_actions` batches.
//!
//! Validation lives here rather than in the control loop so the refusal rules can be
//! unit-tested without a TCP peer or a desktop. The whole batch is checked before anything
//! runs: a bad action must not leave half the batch executed.

use std::process::Command;
use std::time::Duration;

use anox_net::protocol::{
    ActionSpec, MAX_ACTION_DELAY_MS, MAX_ACTIONS, MAX_ACTIONS_TOTAL_MS, MAX_TEXT_BYTES,
};
use anox_platform::input::KeyInjector;
use tracing::debug;

/// The single `action_ack` sent back for a batch.
#[derive(Debug, PartialEq, Eq)]
pub struct ActionOutcome {
    pub ok: bool,
    pub message: Option<String>,
}

impl ActionOutcome {
    fn success() -> Self {
        Self {
            ok: true,
            message: None,
        }
    }

    fn refused(message: impl Into<String>) -> Self {
        Self {
            ok: false,
            message: Some(message.into()),
        }
    }
}

fn has_nul(value: &str) -> bool {
    value.as_bytes().contains(&0)
}

/// Checks every action before execution starts.
///
/// Returns a human-readable reason on the first problem, ready to put in an `action_ack`.
pub fn validate(actions: &[ActionSpec], allow_shell: bool) -> Result<(), String> {
    if actions.len() > MAX_ACTIONS {
        return Err(format!(
            "too many actions: {} (max {MAX_ACTIONS})",
            actions.len()
        ));
    }

    let mut total_delay_ms = 0u64;
    for action in actions {
        match action {
            ActionSpec::Key { keys } => {
                if keys.is_empty() || keys.len() > 8 {
                    return Err(format!(
                        "key action requires 1..=8 keys, got {}",
                        keys.len()
                    ));
                }
            }
            ActionSpec::Text { text } => {
                if text.len() > MAX_TEXT_BYTES {
                    return Err(format!(
                        "text action too large: {} bytes (max {MAX_TEXT_BYTES})",
                        text.len()
                    ));
                }
            }
            ActionSpec::Launch { path, args } => {
                if path.is_empty() {
                    return Err("launch action requires a non-empty path".into());
                }
                if has_nul(path) || args.iter().any(|arg| has_nul(arg)) {
                    return Err("launch action path/args contain a NUL byte".into());
                }
            }
            ActionSpec::Shell { command } => {
                if !allow_shell {
                    return Err(
                        "shell actions are disabled; restart the host with --allow-shell".into(),
                    );
                }
                if command.is_empty() || has_nul(command) {
                    return Err("shell action requires a non-empty command without NUL bytes".into());
                }
            }
            ActionSpec::Delay { ms } => {
                if *ms > MAX_ACTION_DELAY_MS {
                    return Err(format!(
                        "delay of {ms} ms exceeds the {MAX_ACTION_DELAY_MS} ms limit"
                    ));
                }
                total_delay_ms = total_delay_ms
                    .checked_add(*ms)
                    .ok_or_else(|| "total delay is too large".to_string())?;
                if total_delay_ms > MAX_ACTIONS_TOTAL_MS {
                    return Err(format!(
                        "total delay of {total_delay_ms} ms exceeds the {MAX_ACTIONS_TOTAL_MS} ms limit"
                    ));
                }
            }
            ActionSpec::Media { key } => {
                if anox_platform::input::media_key_vk(key).is_none() {
                    return Err(format!("unknown media key: {key}"));
                }
            }
        }
    }

    Ok(())
}

/// Runs a validated batch in order and returns exactly one outcome.
///
/// The outer timeout is a defensive backstop: delays already have per-action and summed
/// limits, but a future action kind could block, so the whole run gets a bounded budget too.
pub async fn run(
    actions: &[ActionSpec],
    allow_shell: bool,
    keyboard: &mut KeyInjector,
) -> ActionOutcome {
    if let Err(message) = validate(actions, allow_shell) {
        debug!(%message, "action batch refused");
        return ActionOutcome::refused(message);
    }

    match tokio::time::timeout(
        Duration::from_millis(MAX_ACTIONS_TOTAL_MS),
        execute(actions, keyboard),
    )
    .await
    {
        Ok(outcome) => outcome,
        Err(_) => ActionOutcome::refused(format!(
            "action run exceeded the {MAX_ACTIONS_TOTAL_MS} ms total time budget"
        )),
    }
}

async fn execute(actions: &[ActionSpec], keyboard: &mut KeyInjector) -> ActionOutcome {
    for (index, action) in actions.iter().enumerate() {
        let result: Result<(), String> = match action {
            ActionSpec::Key { keys } => {
                let strokes: Vec<(u16, bool)> =
                    keys.iter().map(|key| (key.scancode, key.extended)).collect();
                let emitted = keyboard.chord(&strokes);
                debug!(index, keys = strokes.len(), emitted, "action: key chord");
                Ok(())
            }
            ActionSpec::Text { text } => {
                let emitted = keyboard.type_text(text);
                debug!(index, chars = text.chars().count(), emitted, "action: text");
                Ok(())
            }
            ActionSpec::Launch { path, args } => match Command::new(path).args(args).spawn() {
                Ok(_) => {
                    debug!(index, %path, "action: launched");
                    Ok(())
                }
                Err(err) => Err(format!("action {index}: failed to launch {path}: {err}")),
            },
            ActionSpec::Shell { command } => {
                match Command::new("cmd").arg("/C").arg(command).spawn() {
                    Ok(_) => {
                        debug!(index, %command, "action: shell spawned");
                        Ok(())
                    }
                    Err(err) => Err(format!("action {index}: failed to start cmd /C: {err}")),
                }
            }
            ActionSpec::Delay { ms } => {
                tokio::time::sleep(Duration::from_millis(*ms)).await;
                debug!(index, ms, "action: delay finished");
                Ok(())
            }
            ActionSpec::Media { key } => {
                let emitted = anox_platform::input::press_media_key(key);
                debug!(index, %key, emitted, "action: media key");
                Ok(())
            }
        };

        if let Err(message) = result {
            return ActionOutcome::refused(message);
        }
    }

    ActionOutcome::success()
}

#[cfg(test)]
mod tests {
    use super::*;
    use anox_net::protocol::KeyStroke;

    fn key() -> ActionSpec {
        ActionSpec::Key {
            keys: vec![KeyStroke {
                scancode: 29,
                extended: false,
            }],
        }
    }

    #[test]
    fn valid_batch_is_accepted() {
        let actions = vec![
            key(),
            ActionSpec::Text { text: "hi".into() },
            ActionSpec::Launch {
                path: r"C:\app.exe".into(),
                args: vec!["--flag".into()],
            },
            ActionSpec::Shell {
                command: "echo hi".into(),
            },
            ActionSpec::Delay { ms: 250 },
            ActionSpec::Media {
                key: "play_pause".into(),
            },
        ];
        assert!(validate(&actions, true).is_ok());
        // The same batch without the flag must be refused, before anything executes.
        let err = validate(&actions, false).unwrap_err();
        assert!(err.contains("--allow-shell"), "{err}");
    }

    #[test]
    fn media_keys_are_mapped_and_validated() {
        use anox_platform::input::media_key_vk;

        for key in [
            "play_pause",
            "next",
            "prev",
            "stop",
            "volume_up",
            "volume_down",
            "mute",
        ] {
            assert!(media_key_vk(key).is_some(), "unmapped key: {key}");
            assert!(
                validate(&[ActionSpec::Media { key: key.into() }], false).is_ok(),
                "valid media key refused: {key}"
            );
        }
        for key in ["", "PLAY_PAUSE", "play-pause", "rewind", "volume"] {
            assert!(media_key_vk(key).is_none(), "unexpectedly mapped: {key}");
            let err = validate(&[ActionSpec::Media { key: key.into() }], false).unwrap_err();
            assert!(err.contains("media key"), "{err}");
        }
    }

    #[tokio::test]
    async fn unknown_media_key_is_refused_before_execution() {
        let mut keyboard = KeyInjector::new();
        let outcome = run(
            &[ActionSpec::Media {
                key: "rewind".into(),
            }],
            false,
            &mut keyboard,
        )
        .await;
        assert!(!outcome.ok);
        assert!(
            outcome.message.unwrap().contains("unknown media key"),
            "expected a clear refusal"
        );
    }

    #[test]
    fn empty_batch_is_accepted() {
        assert!(validate(&[], false).is_ok());
    }

    #[test]
    fn action_count_is_capped() {
        let mut actions = vec![];
        for _ in 0..MAX_ACTIONS {
            actions.push(ActionSpec::Delay { ms: 1 });
        }
        assert!(validate(&actions, false).is_ok());
        actions.push(ActionSpec::Delay { ms: 1 });
        assert!(validate(&actions, false).unwrap_err().contains("too many actions"));
    }

    #[test]
    fn key_action_requires_one_to_eight_keys() {
        assert!(validate(&[ActionSpec::Key { keys: vec![] }], false).is_err());
        assert!(validate(
            &[ActionSpec::Key {
                keys: vec![KeyStroke {
                    scancode: 29,
                    extended: false
                }; 9]
            }],
            false
        )
        .is_err());
        assert!(validate(
            &[ActionSpec::Key {
                keys: vec![KeyStroke {
                    scancode: 29,
                    extended: false
                }; 8]
            }],
            false
        )
        .is_ok());
    }

    #[test]
    fn oversized_text_is_refused() {
        let action = ActionSpec::Text {
            text: "x".repeat(MAX_TEXT_BYTES + 1),
        };
        assert!(validate(&[action], false).unwrap_err().contains("too large"));
    }

    #[test]
    fn delay_limits_are_enforced() {
        assert!(validate(&[ActionSpec::Delay { ms: 30_000 }], false).is_ok());
        assert!(
            validate(&[ActionSpec::Delay { ms: 30_001 }], false)
                .unwrap_err()
                .contains("30")
        );
        // 5 x 30 s is under the per-delay cap but over the total budget.
        let actions = vec![ActionSpec::Delay {
            ms: MAX_ACTION_DELAY_MS,
        }; 5];
        assert!(
            validate(&actions, false)
                .unwrap_err()
                .contains("total delay")
        );
        assert!(validate(&[ActionSpec::Delay { ms: u64::MAX }], false).is_err());
    }

    #[test]
    fn nul_bytes_and_empty_strings_are_refused() {
        assert!(validate(
            &[ActionSpec::Launch {
                path: String::new(),
                args: vec![]
            }],
            false
        )
        .is_err());
        assert!(validate(
            &[ActionSpec::Launch {
                path: "app\0.exe".into(),
                args: vec![]
            }],
            false
        )
        .is_err());
        assert!(validate(
            &[ActionSpec::Launch {
                path: "app.exe".into(),
                args: vec!["--a\0b".into()]
            }],
            false
        )
        .is_err());
        assert!(
            validate(
                &[ActionSpec::Shell {
                    command: String::new()
                }],
                true
            )
            .is_err()
        );
        assert!(
            validate(
                &[ActionSpec::Shell {
                    command: "echo\0hi".into()
                }],
                true
            )
            .is_err()
        );
    }

    #[tokio::test]
    async fn forbidden_shell_is_refused_before_execution() {
        let mut keyboard = KeyInjector::new();
        // A shell action placed first: if validation did not run first, this would spawn.
        let outcome = run(
            &[ActionSpec::Shell {
                command: "echo must-not-run".into(),
            }],
            false,
            &mut keyboard,
        )
        .await;
        assert!(!outcome.ok);
        assert!(outcome.message.unwrap().contains("--allow-shell"));
    }

    #[tokio::test]
    async fn empty_batch_acknowledges_success() {
        let mut keyboard = KeyInjector::new();
        assert_eq!(run(&[], false, &mut keyboard).await, ActionOutcome::success());
    }

    #[tokio::test]
    async fn failed_spawn_is_a_refusal() {
        let mut keyboard = KeyInjector::new();
        let outcome = run(
            &[ActionSpec::Launch {
                path: r"C:\definitely\not\a\real\program.exe".into(),
                args: vec![],
            }],
            false,
            &mut keyboard,
        )
        .await;
        assert!(!outcome.ok);
        assert!(
            outcome
                .message
                .unwrap()
                .contains("failed to launch"),
            "expected a clear failure message"
        );
    }
}
