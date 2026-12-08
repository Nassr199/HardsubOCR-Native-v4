plugins {
    id("com.android.application") version "8.7.3"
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
