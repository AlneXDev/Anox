//! Real Windows installer & uninstaller execution logic for Anox.

use std::fs;
use std::os::windows::process::CommandExt;
use std::path::{Path, PathBuf};
use std::process::Command;
use std::sync::mpsc::Sender;
use std::time::Duration;

use anyhow::{Context, Result, bail};

const CREATE_NO_WINDOW: u32 = 0x0800_0000;
const UNINSTALL_REG_KEY: &str = r"HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\Anox";
const RUN_REG_KEY: &str = r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run";
const RUN_VALUE_NAME: &str = "AnoxHost";

#[derive(Debug, Clone)]
pub struct InstallOptions {
    pub install_dir: PathBuf,
    pub create_shortcuts: bool,
    pub autostart: bool,
    pub install_firewall: bool,
    pub reset_welcome: bool,
}

#[derive(Debug, Clone)]
pub struct ProgressUpdate {
    pub fraction: f32,
    pub status: String,
    pub done: bool,
    pub error: Option<String>,
    pub warning: Option<String>,
}

pub fn default_install_dir() -> PathBuf {
    std::env::var_os("LOCALAPPDATA")
        .map(|base| PathBuf::from(base).join("Anox"))
        .unwrap_or_else(|| PathBuf::from(r"C:\Program Files\Anox"))
}

pub fn state_data_dir() -> Option<PathBuf> {
    std::env::var_os("LOCALAPPDATA").map(|b| PathBuf::from(b).join("AnoxRemote"))
}

pub fn has_embedded_payloads() -> bool {
    cfg!(has_embedded_payloads)
}

pub fn run_install(opts: InstallOptions, tx: &Sender<ProgressUpdate>) {
    let mut warning: Option<String> = None;
    let res: Result<()> = (|| {
        send_prog(tx, 0.10, "Closing any running Anox instances…");
        stop_running_processes();

        send_prog(tx, 0.25, "Creating installation directory…");
        fs::create_dir_all(&opts.install_dir)
            .with_context(|| format!("creating {}", opts.install_dir.display()))?;

        send_prog(tx, 0.45, "Installing Anox Host & Control Center…");
        install_payload_binaries(&opts.install_dir)?;

        let ico_path = opts.install_dir.join("anox.ico");
        let ico_bytes = anox_platform::build_anox_ico_bytes();
        fs::write(&ico_path, ico_bytes).context("writing anox.ico")?;

        let uninstaller_path = opts.install_dir.join("AnoxUninstall.exe");
        if let Ok(cur_exe) = std::env::current_exe()
            && !paths_equal(&cur_exe, &uninstaller_path)
        {
            let _ = fs::copy(&cur_exe, &uninstaller_path);
        }

        if opts.reset_welcome
            && let Some(data_dir) = state_data_dir()
        {
            let _ = fs::remove_file(data_dir.join("welcome_done.txt"));
        }

        send_prog(tx, 0.65, "Registering Anox in Windows Installed Apps…");
        let est_kb = dir_size_kb(&opts.install_dir).max(12_000);
        register_uninstall_entry(&opts.install_dir, &ico_path, &uninstaller_path, est_kb)?;

        if opts.create_shortcuts {
            send_prog(tx, 0.78, "Creating Start Menu & Desktop shortcuts…");
            create_shortcuts(&opts.install_dir, &ico_path, &uninstaller_path)?;
        }

        send_prog(tx, 0.88, "Configuring startup preference…");
        set_autostart(&opts.install_dir, opts.autostart);

        if opts.install_firewall {
            send_prog(tx, 0.94, "Installing Windows Firewall inbound rules…");
            if let Err(err) = install_firewall_elevated(&opts.install_dir) {
                warning = Some(err);
            }
        }

        Ok(())
    })();

    match res {
        Ok(()) => {
            let _ = tx.send(ProgressUpdate {
                fraction: 1.0,
                status: "Anox installed cleanly".into(),
                done: true,
                error: None,
                warning,
            });
        }
        Err(err) => {
            let _ = tx.send(ProgressUpdate {
                fraction: 1.0,
                status: "Installation failed".into(),
                done: true,
                error: Some(format!("{err:#}")),
                warning: None,
            });
        }
    }
}

pub fn run_uninstall(install_dir: &Path, wipe_user_data: bool, tx: &Sender<ProgressUpdate>) {
    send_prog(tx, 0.18, "Stopping background Anox processes…");
    stop_running_processes();

    send_prog(tx, 0.42, "Removing shortcuts and startup entries…");
    let _ = Command::new("reg")
        .args(["delete", RUN_REG_KEY, "/v", RUN_VALUE_NAME, "/f"])
        .creation_flags(CREATE_NO_WINDOW)
        .output();
    let _ = Command::new("reg")
        .args(["delete", UNINSTALL_REG_KEY, "/f"])
        .creation_flags(CREATE_NO_WINDOW)
        .output();

    remove_shortcuts();

    send_prog(tx, 0.72, "Deleting installed Anox files…");
    for name in ["anox-host.exe", "anox-app.exe", "anox.ico"] {
        let p = install_dir.join(name);
        if p.exists() {
            let _ = fs::remove_file(&p);
        }
    }
    if wipe_user_data && let Some(data_dir) = state_data_dir() {
        let _ = fs::remove_dir_all(data_dir);
    }

    send_prog(tx, 0.95, "Finalizing cleanup…");
    let _ = tx.send(ProgressUpdate {
        fraction: 1.0,
        status: "Anox has been removed".into(),
        done: true,
        error: None,
        warning: None,
    });
}

pub fn schedule_self_delete(install_dir: &Path) {
    let dir_s = install_dir.display().to_string();
    let cmd = format!("ping -n 2 127.0.0.1 >nul & rmdir /s /q \"{dir_s}\"");
    let _ = Command::new("cmd")
        .args(["/C", &cmd])
        .creation_flags(CREATE_NO_WINDOW)
        .spawn();
}

pub fn launch_installed_anox(install_dir: &Path) {
    let host = install_dir.join("anox-host.exe");
    let app = install_dir.join("anox-app.exe");
    if host.is_file() {
        let _ = Command::new(&host)
            .creation_flags(CREATE_NO_WINDOW)
            .spawn();
        std::thread::sleep(Duration::from_millis(350));
    }
    if app.is_file() {
        let _ = Command::new(&app).arg("--welcome").spawn();
    }
}

fn send_prog(tx: &Sender<ProgressUpdate>, fraction: f32, status: &str) {
    let _ = tx.send(ProgressUpdate {
        fraction,
        status: status.to_string(),
        done: false,
        error: None,
        warning: None,
    });
    std::thread::sleep(Duration::from_millis(120));
}

fn stop_running_processes() {
    let _ = Command::new("taskkill")
        .args(["/F", "/IM", "anox-app.exe", "/IM", "anox-host.exe"])
        .creation_flags(CREATE_NO_WINDOW)
        .output();
    std::thread::sleep(Duration::from_millis(260));
}

fn install_payload_binaries(dest: &Path) -> Result<()> {
    #[cfg(has_embedded_payloads)]
    {
        const HOST_BYTES: &[u8] = include_bytes!(env!("ANOX_HOST_EXE"));
        const APP_BYTES: &[u8] = include_bytes!(env!("ANOX_APP_EXE"));
        fs::write(dest.join("anox-host.exe"), HOST_BYTES).context("writing anox-host.exe")?;
        fs::write(dest.join("anox-app.exe"), APP_BYTES).context("writing anox-app.exe")?;
        Ok(())
    }

    #[cfg(not(has_embedded_payloads))]
    {
        let cur = std::env::current_exe().context("locating installer executable")?;
        let src_dir = cur.parent().context("missing parent dir")?;
        let host_src = src_dir.join("anox-host.exe");
        let app_src = src_dir.join("anox-app.exe");
        if !host_src.is_file() || !app_src.is_file() {
            bail!(
                "Could not find anox-host.exe and anox-app.exe next to {}",
                cur.display()
            );
        }
        fs::copy(&host_src, dest.join("anox-host.exe")).context("copying anox-host.exe")?;
        fs::copy(&app_src, dest.join("anox-app.exe")).context("copying anox-app.exe")?;
        Ok(())
    }
}

fn register_uninstall_entry(
    install_dir: &Path,
    ico_path: &Path,
    uninstaller_path: &Path,
    est_kb: u64,
) -> Result<()> {
    let uninstall_cmd = format!("\"{}\" --uninstall", uninstaller_path.display());
    let pairs = [
        ("DisplayName", "Anox", "REG_SZ"),
        ("DisplayVersion", "0.1.0", "REG_SZ"),
        ("Publisher", "Anox", "REG_SZ"),
        ("InstallLocation", &install_dir.display().to_string(), "REG_SZ"),
        ("DisplayIcon", &ico_path.display().to_string(), "REG_SZ"),
        ("UninstallString", &uninstall_cmd, "REG_SZ"),
        ("QuietUninstallString", &uninstall_cmd, "REG_SZ"),
        ("NoModify", "1", "REG_DWORD"),
        ("NoRepair", "1", "REG_DWORD"),
    ];
    for (name, val, kind) in pairs {
        let out = Command::new("reg")
            .args(["add", UNINSTALL_REG_KEY, "/v", name, "/t", kind, "/d", val, "/f"])
            .creation_flags(CREATE_NO_WINDOW)
            .output()
            .with_context(|| format!("writing Uninstall/{name}"))?;
        if !out.status.success() {
            bail!("Registry write failed for {name}");
        }
    }
    let size_str = est_kb.to_string();
    let _ = Command::new("reg")
        .args([
            "add",
            UNINSTALL_REG_KEY,
            "/v",
            "EstimatedSize",
            "/t",
            "REG_DWORD",
            "/d",
            &size_str,
            "/f",
        ])
        .creation_flags(CREATE_NO_WINDOW)
        .output();
    Ok(())
}

fn set_autostart(install_dir: &Path, enabled: bool) {
    if enabled {
        let host = install_dir.join("anox-host.exe");
        let val = format!("\"{}\"", host.display());
        let _ = Command::new("reg")
            .args(["add", RUN_REG_KEY, "/v", RUN_VALUE_NAME, "/t", "REG_SZ", "/d", &val, "/f"])
            .creation_flags(CREATE_NO_WINDOW)
            .output();
    } else {
        let _ = Command::new("reg")
            .args(["delete", RUN_REG_KEY, "/v", RUN_VALUE_NAME, "/f"])
            .creation_flags(CREATE_NO_WINDOW)
            .output();
    }
}

fn install_firewall_elevated(install_dir: &Path) -> std::result::Result<(), String> {
    let host = install_dir.join("anox-host.exe");
    let host_esc = host.display().to_string().replace('\'', "''");
    let ps = format!(
        "Start-Process -FilePath '{host_esc}' -ArgumentList '--install-firewall','--port','47632' -Verb RunAs -Wait"
    );
    let status = Command::new("powershell")
        .args(["-NoProfile", "-WindowStyle", "Hidden", "-Command", &ps])
        .creation_flags(CREATE_NO_WINDOW)
        .status()
        .map_err(|e| format!("Firewall setup skipped: {e}"))?;
    if status.success() {
        Ok(())
    } else {
        Err("Firewall elevation was cancelled (can be run later in Anox Settings).".into())
    }
}

fn create_shortcuts(install_dir: &Path, ico_path: &Path, uninstaller_path: &Path) -> Result<()> {
    let app = install_dir.join("anox-app.exe");
    let host = install_dir.join("anox-host.exe");

    let start_dir = std::env::var_os("APPDATA")
        .map(|b| PathBuf::from(b).join(r"Microsoft\Windows\Start Menu\Programs\Anox"));
    if let Some(ref sd) = start_dir {
        fs::create_dir_all(sd)?;
    }

    let desktop_dir = std::env::var_os("USERPROFILE").map(|b| PathBuf::from(b).join("Desktop"));

    let ico = esc_ps(&ico_path.display().to_string());
    let work = esc_ps(&install_dir.display().to_string());
    let mut script = String::from("$sh = New-Object -ComObject WScript.Shell\n");

    if let Some(ref sd) = start_dir {
        script.push_str(&ps_shortcut(
            &sd.join("Anox.lnk"),
            &app,
            "",
            &work,
            &ico,
            "Open Anox Control Center",
        ));
        script.push_str(&ps_shortcut(
            &sd.join("Anox Host (Tray).lnk"),
            &host,
            "",
            &work,
            &ico,
            "Start Anox background host",
        ));
        script.push_str(&ps_shortcut(
            &sd.join("Uninstall Anox.lnk"),
            uninstaller_path,
            "--uninstall",
            &work,
            &ico,
            "Remove Anox from this PC",
        ));
    }
    if let Some(ref dd) = desktop_dir
        && dd.is_dir()
    {
        script.push_str(&ps_shortcut(
            &dd.join("Anox.lnk"),
            &app,
            "",
            &work,
            &ico,
            "Anox Control Center",
        ));
    }

    let status = Command::new("powershell")
        .args(["-NoProfile", "-WindowStyle", "Hidden", "-Command", &script])
        .creation_flags(CREATE_NO_WINDOW)
        .status()
        .context("running WScript.Shell shortcut creation")?;
    if !status.success() {
        bail!("Shortcut creation returned non-zero status");
    }
    Ok(())
}

fn remove_shortcuts() {
    if let Some(base) = std::env::var_os("APPDATA") {
        let start_dir = PathBuf::from(base).join(r"Microsoft\Windows\Start Menu\Programs\Anox");
        if start_dir.exists() {
            let _ = fs::remove_dir_all(start_dir);
        }
    }
    if let Some(home) = std::env::var_os("USERPROFILE") {
        let desk = PathBuf::from(home).join(r"Desktop\Anox.lnk");
        if desk.exists() {
            let _ = fs::remove_file(desk);
        }
    }
}

fn ps_shortcut(
    lnk_path: &Path,
    target: &Path,
    args: &str,
    work_dir: &str,
    ico: &str,
    desc: &str,
) -> String {
    format!(
        "$s = $sh.CreateShortcut('{}')\n$s.TargetPath = '{}'\n$s.Arguments = '{}'\n$s.WorkingDirectory = '{}'\n$s.IconLocation = '{},0'\n$s.Description = '{}'\n$s.Save()\n",
        esc_ps(&lnk_path.display().to_string()),
        esc_ps(&target.display().to_string()),
        esc_ps(args),
        work_dir,
        ico,
        esc_ps(desc),
    )
}

fn esc_ps(s: &str) -> String {
    s.replace('\'', "''")
}

fn paths_equal(a: &Path, b: &Path) -> bool {
    a.to_string_lossy().eq_ignore_ascii_case(&b.to_string_lossy())
}

fn dir_size_kb(dir: &Path) -> u64 {
    let total: u64 = fs::read_dir(dir)
        .into_iter()
        .flatten()
        .filter_map(|e| e.ok())
        .filter_map(|e| e.metadata().ok())
        .map(|m| m.len())
        .sum();
    total / 1024
}
