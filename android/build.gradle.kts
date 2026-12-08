// Pure Native APK Packaging Wrapper — Zero Kotlin/Java business logic.
// Compiles libhardsub_ui.so (Rust + Slint + C++20 Vulkan Zero-Copy) via cargo-ndk.
plugins {
    id("com.android.application")
}

android {
    namespace = "com.abdulrahman.hardsubocr"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.abdulrahman.hardsubocr"
        minSdk = 26
        targetSdk = 35
        versionCode = 50
        versionName = "4.0.0-native"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("AndroidManifest.xml")
            res.srcDirs("res")
            jniLibs.srcDirs("jniLibs")
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

val buildRustNative = tasks.register<Exec>("buildRustNative") {
    workingDir = rootProject.projectDir
    commandLine(
        "cargo", "ndk",
        "-t", "arm64-v8a",
        "-p", "26",
        "-o", "${projectDir}/jniLibs",
        "build", "--release", "-p", "hardsub_ui"
    )
}

tasks.named("preBuild") {
    dependsOn(buildRustNative)
}
