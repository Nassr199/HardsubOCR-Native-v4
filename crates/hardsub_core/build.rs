use std::env;
use std::path::PathBuf;

fn main() {
    let manifest_dir = PathBuf::from(env::var("CARGO_MANIFEST_DIR").unwrap());
    let workspace_root = manifest_dir.parent().unwrap().parent().unwrap();
    let native_dir = workspace_root.join("native");
    let target_os = env::var("CARGO_CFG_TARGET_OS").unwrap_or_default();

    let mut bridge = cxx_build::bridge("src/ffi.rs");
    bridge.include(native_dir.join("include")).std("c++20");
    if target_os == "android" {
        bridge.cpp_link_stdlib("c++_static");
    }
    bridge.compile("hardsub_cxx_bridge");

    let cxx_out_dir = PathBuf::from(env::var("OUT_DIR").unwrap()).join("cxxbridge");

    println!("cargo:rerun-if-changed=src/ffi.rs");
    println!("cargo:rerun-if-changed={}", native_dir.join("CMakeLists.txt").display());
    println!("cargo:rerun-if-changed={}", native_dir.join("include").display());
    println!("cargo:rerun-if-changed={}", native_dir.join("src").display());
    println!("cargo:rerun-if-changed={}", native_dir.join("shaders").display());

    let mut cfg = cmake::Config::new(&native_dir);
    cfg.define("CMAKE_CXX_STANDARD", "20")
       .define("CXXBRIDGE_INCLUDE_DIR", cxx_out_dir.join("include"))
       .define("CXXBRIDGE_CRATE_DIR", cxx_out_dir.join("crate"));

    if target_os == "android" {
        let ndk = env::var("ANDROID_NDK_HOME")
            .or_else(|_| env::var("ANDROID_NDK_ROOT"))
            .expect("ANDROID_NDK_HOME must be set for Android builds");
        let target_arch = env::var("CARGO_CFG_TARGET_ARCH").unwrap();
        let abi = match target_arch.as_str() {
            "aarch64" => "arm64-v8a",
            "arm" => "armeabi-v7a",
            "x86_64" => "x86_64",
            "x86" => "x86",
            other => panic!("Unsupported Android arch: {other}"),
        };
        cfg.define("CMAKE_TOOLCHAIN_FILE", format!("{ndk}/build/cmake/android.toolchain.cmake"))
           .define("ANDROID_ABI", abi)
           .define("ANDROID_PLATFORM", "android-26")
           .define("ANDROID_STL", "c++_static");
    }

    let dst = cfg.build();
    println!("cargo:rustc-link-search=native={}/lib", dst.display());
    println!("cargo:rustc-link-lib=static=hardsub_native");

    if target_os == "android" {
        println!("cargo:rustc-link-lib=vulkan");
        println!("cargo:rustc-link-lib=mediandk");
        println!("cargo:rustc-link-lib=android");
        println!("cargo:rustc-link-lib=nativewindow");
        println!("cargo:rustc-link-lib=log");
        println!("cargo:rustc-link-lib=c++_static");
        println!("cargo:rustc-link-lib=c++abi");
    } else {
        println!("cargo:rustc-link-lib=vulkan");
    }
}
