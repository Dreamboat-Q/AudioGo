use std::env;

fn main() {
    println!("cargo:rerun-if-changed=../gemacast-mobile/src-tauri/icons/icon.ico");
    if env::var("CARGO_CFG_TARGET_OS").as_deref() != Ok("windows") {
        return;
    }

    // Embed the Windows icon and common-controls/DPI manifest.
    let manifest = embed_manifest::new_manifest("Audio-Go.PC").to_string();
    let mut resources = tauri_winres::WindowsResource::new();
    resources
        .set_icon("../gemacast-mobile/src-tauri/icons/icon.ico")
        .set_manifest(&manifest)
        .compile()
        .expect("unable to embed Windows application resources");
}
