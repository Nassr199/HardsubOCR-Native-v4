# HardSub OCR v4 — Pure Native Android (C++20 + Rust + Vulkan Zero-Copy + Slint)

## المعمارية (4 طبقات بدون أي منطق Kotlin/Java)
1. **Layer 1 (`native/`)**: فك تشفير عتادي عبر `AMediaExtractor` و`AMediaCodec` مباشرة إلى `AImageReader` (`AHardwareBuffer`) واستيراده في Vulkan 1.1 عبر `VK_ANDROID_external_memory_android_hardware_buffer` و`VkSamplerYcbcrConversion` لتشغيل `ahb_roi_extract.comp` + `classify.comp` + `letters.comp` بالكامل داخل VRAM دون أي نسخ إلى RAM.
2. **Layer 2 (`crates/hardsub_core/`)**: نواة Rust خالصة ومرتبطة بـ C++ عبر `cxx` مع توازي `rayon`، وتعليمات ARM NEON SIMD، ودعم تشكيل العربية وBiDi/RTL عبر `rustybuzz` و`unicode-bidi`.
3. **Layer 3 (`crates/hardsub_ui/`)**: واجهة Slint أصلية بتصميم `LiquidGlass` ودعم كامل لتحرير الترجمة العربية RTL.
4. **Layer 4 (`crates/hardsub_bench/`)**: حزمة التحقق والقياس ضد `bench/images/truth.json`.

## أوامر البناء والتشغيل
```bash
# 1. تثبيت أداة الربط مع NDK وهدف ARM64 (Snapdragon)
rustup target add aarch64-linux-android
cargo install cargo-ndk

# 2. تصدير مسار NDK وبناء مكتبة التطبيق الأصلية
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.2.12479018
cargo ndk -t arm64-v8a -p 26 -o android/jniLibs build --release -p hardsub_ui

# 3. تشغيل حزمة التحقق والاختبار ضد truth.json على سطح المكتب/CI
cargo run --release -p hardsub_bench
```
