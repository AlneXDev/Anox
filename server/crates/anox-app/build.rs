use std::path::PathBuf;

fn main() {
    println!("cargo:rustc-check-cfg=cfg(has_embedded_host)");

    let manifest_dir = PathBuf::from(std::env::var("CARGO_MANIFEST_DIR").unwrap_or_default());
    let profile = std::env::var("PROFILE").unwrap_or_else(|_| "release".to_string());
    let target_base = manifest_dir
        .parent()
        .and_then(|p| p.parent())
        .map(|ws| ws.join("target"));

    let host_exe = target_base
        .as_ref()
        .map(|b| b.join(&profile).join("anox-host.exe"))
        .filter(|p| p.is_file())
        .or_else(|| {
            target_base
                .as_ref()
                .map(|b| b.join("release").join("anox-host.exe"))
                .filter(|p| p.is_file())
        });

    if let Some(path) = host_exe {
        println!("cargo:rerun-if-changed={}", path.display());
        println!("cargo:rustc-cfg=has_embedded_host");
        println!("cargo:rustc-env=ANOX_HOST_EXE={}", path.display());
    }
}
