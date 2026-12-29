fn main() {
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("android") { println!("cargo:rustc-link-lib=nativewindow"); }
    // Wine opens this library as libvulkan.so.1.
    println!("cargo:rustc-link-arg-cdylib=-Wl,-soname,libdgvk.so");
}
