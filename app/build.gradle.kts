import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
}

// sherpa-onnx engine: not kept in git, downloaded once and checked by SHA-256.
val sherpaVersion = "2.0.3"
val sherpaSha256 = "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50"
val sherpaAar = file("libs/sherpa-onnx-$sherpaVersion.aar")
if (!sherpaAar.exists()) {
    sherpaAar.parentFile.mkdirs()
    val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar"
    val bytes = URI(url).toURL().openStream().use { it.readBytes() }
    val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    check(hash == sherpaSha256) { "sherpa-onnx AAR checksum mismatch: $hash" }
    sherpaAar.writeBytes(bytes)
}

val keystorePath: String? = System.getenv("KEYSTORE_PATH")
val keystorePassword: String? = System.getenv("KEYSTORE_PASSWORD")

android {
    namespace = "com.gvaberage.voicebutton"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.gvaberage.voicebutton"
        minSdk = 30
        targetSdk = 37
        versionCode = 4 // raise for every APK that goes to the phone
        versionName = "0.1.$versionCode"
    }

    signingConfigs {
        if (keystorePath != null && keystorePassword != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = "voicebutton"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        debug {
            ndk { abiFilters += "x86_64" } // the emulator
        }
        release {
            ndk { abiFilters += "arm64-v8a" }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(files(sherpaAar))
    testImplementation("junit:junit:4.13.2")
}
