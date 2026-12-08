package com.abdulrahman.hardsubocr.video

/** Pure Rust + ARM64 Native Engine (rust_core/ -> libhardsub_rust.so). */
object RustNative {
    val loaded: Boolean = runCatching { System.loadLibrary("hardsub_rust"); true }.getOrElse { false }

    val info: String by lazy {
        if (!loaded) "غير محمّل" else runCatching { nativeInfo() }.getOrDefault("Rust Native")
    }

    @JvmStatic external fun nativeInfo(): String

    @JvmStatic external fun nativeYuvToArgb(
        y: ByteArray, u: ByteArray, v: ByteArray, w: Int, h: Int, step: Int, out: IntArray
    ): Boolean

    @JvmStatic external fun nativeLetterRoots(
        argb: IntArray, w: Int, h: Int, params: IntArray, rootsOut: IntArray
    ): Boolean
}
