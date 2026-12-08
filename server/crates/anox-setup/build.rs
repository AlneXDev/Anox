use std::path::PathBuf;
use std::process::Command;

fn find_rc_exe() -> Option<PathBuf> {
    if let Ok(path) = std::env::var("PATH") {
        for dir in std::env::split_paths(&path) {
            let candidate = dir.join("rc.exe");
            if candidate.is_file() {
                return Some(candidate);
            }
        }
    }
    let kits = PathBuf::from(r"C:\Program Files (x86)\Windows Kits\10\bin");
    let mut versions: Vec<PathBuf> = std::fs::read_dir(&kits)
        .ok()?
        .flatten()
        .map(|e| e.path().join("x64").join("rc.exe"))
        .filter(|p| p.is_file())
        .collect();
    versions.sort();
    versions.pop()
}

fn embed_win_resources(ws_root: &std::path::Path, bin_name: &str, description: &str) {
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() != Ok("windows") {
        return;
    }
    let ico = ws_root.join("assets").join("anox.ico");
    println!("cargo:rerun-if-changed={}", ico.display());
    if !ico.is_file() {
        return;
    }
    let Some(rc) = find_rc_exe() else {
        println!("cargo:warning=rc.exe not found; skipping Windows icon/version resources");
        return;
    };
    let out_dir = PathBuf::from(std::env::var("OUT_DIR").unwrap_or_default());
    let rc_path = out_dir.join(format!("{bin_name}.rc"));
    let res_path = out_dir.join(format!("{bin_name}.res"));
    let ico_slash = ico.to_string_lossy().replace('\\', "/");
    let rc_content = format!(
        "1 ICON \"{ico_slash}\"\n\
         1 VERSIONINFO\n\
         FILEVERSION 0,1,0,0\n\
         PRODUCTVERSION 0,1,0,0\n\
         FILEFLAGSMASK 0x3fL\n\
         FILEFLAGS 0x0L\n\
         FILEOS 0x40004L\n\
         FILETYPE 0x1L\n\
         FILESUBTYPE 0x0L\n\
         BEGIN\n\
             BLOCK \"StringFileInfo\"\n\
             BEGIN\n\
                 BLOCK \"040904B0\"\n\
                 BEGIN\n\
                     VALUE \"CompanyName\", \"Alne\\0\"\n\
                     VALUE \"FileDescription\", \"{description}\\0\"\n\
                     VALUE \"FileVersion\", \"0.1.0.0\\0\"\n\
                     VALUE \"InternalName\", \"{bin_name}\\0\"\n\
                     VALUE \"LegalCopyright\", \"Copyright (C) Alne\\0\"\n\
                     VALUE \"OriginalFilename\", \"{bin_name}.exe\\0\"\n\
                     VALUE \"ProductName\", \"Anox\\0\"\n\
                     VALUE \"ProductVersion\", \"0.1.0.0\\0\"\n\
                 END\n\
             END\n\
             BLOCK \"VarFileInfo\"\n\
             BEGIN\n\
                 VALUE \"Translation\", 0x409, 1200\n\
             END\n\
         END\n"
    );
    if std::fs::write(&rc_path, rc_content).is_err() {
        return;
    }
    let ok = Command::new(&rc)
        .args(["/nologo", "/fo"])
        .arg(&res_path)
        .arg(&rc_path)
        .status()
        .is_ok_and(|s| s.success());
    if ok && res_path.is_file() {
        println!("cargo:rustc-link-arg-bin={bin_name}={}", res_path.display());
    }
}

fn main() {
    println!("cargo:rustc-check-cfg=cfg(has_embedded_payloads)");

    let manifest_dir = PathBuf::from(std::env::var("CARGO_MANIFEST_DIR").unwrap_or_default());
    let ws_root = manifest_dir
        .parent()
        .and_then(|p| p.parent())
        .map(|p| p.to_path_buf())
        .unwrap_or_default();

    embed_win_resources(&ws_root, "anox-setup", "Anox Setup Installer");

    let release_dir = ws_root.join("target").join("release");
    let host_exe = release_dir.join("anox-host.exe");
    let app_exe = release_dir.join("anox-app.exe");

    println!("cargo:rerun-if-changed={}", host_exe.display());
    println!("cargo:rerun-if-changed={}", app_exe.display());

    if host_exe.is_file() && app_exe.is_file() {
        println!("cargo:rustc-cfg=has_embedded_payloads");
        println!("cargo:rustc-env=ANOX_HOST_EXE={}", host_exe.display());
        println!("cargo:rustc-env=ANOX_APP_EXE={}", app_exe.display());
    }
}
