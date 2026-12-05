use std::env;

fn main() {
    println!("cargo:rerun-if-changed=../wix/assets/Product.ico");
    if env::var("CARGO_CFG_TARGET_OS").as_deref() != Ok("windows") {
        return;
    }

    // Embed the Windows icon and common-controls/DPI manifest.
    let manifest = embed_manifest::new_manifest("Gemacast.PC").to_string();
    let mut resources = tauri_winres::WindowsResource::new();
    resources
        .set_icon("../wix/assets/Product.ico")
        .set_manifest(&manifest)
        .compile()
        .expect("unable to embed Windows application resources");
}
