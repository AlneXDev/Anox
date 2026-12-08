use std::path::PathBuf;

fn main() {
    println!("cargo:rustc-check-cfg=cfg(has_embedded_payloads)");

    let manifest_dir = PathBuf::from(std::env::var("CARGO_MANIFEST_DIR").unwrap_or_default());
    let release_dir = manifest_dir
        .parent()
        .and_then(|p| p.parent())
        .map(|ws| ws.join("target").join("release"))
        .unwrap_or_default();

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
