import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystorePropsFile = rootProject.file("keystore.properties")

android {
    namespace = "com.quantumos.shell"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.quantumos.shell"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "0.1-beta"
    }

    if (keystorePropsFile.exists()) {
        val keystoreProps = Properties()
        keystoreProps.load(keystorePropsFile.inputStream())
        signingConfigs {
            create("release") {
                storeFile = file(keystoreProps["storeFile"] as String)
                storePassword = keystoreProps["storePassword"] as String
                keyAlias = keystoreProps["keyAlias"] as String
                keyPassword = keystoreProps["keyPassword"] as String
            }
        }
    }

    buildTypes {
        debug {
            // Same key as the release build when it is there, so either build installs over the other
            // and an update never needs an uninstall, which would erase recordings and settings.
            // Without it (a local build) the computer's own debug key is used, as before.
            if (keystorePropsFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            isMinifyEnabled = false
            if (keystorePropsFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        // Migrated from android { kotlinOptions { jvmTarget = "17" } }, which Kotlin 2.4
        // turned from a deprecation into a hard error.
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // App Shell Integration (Phase 3): logic and shared chrome now live in their own modules —
    // the launcher depends on both instead of owning them, same as :optics and :nav do.
    implementation(project(":core"))
    implementation(project(":app-shell"))
    implementation(project(":optics"))
    implementation(project(":nav"))
    implementation(project(":comms"))
    implementation(project(":files"))
    implementation(project(":audio"))
    implementation(project(":radio"))
    implementation(project(":signal"))
    implementation(project(":config"))
    implementation(project(":quark-brain"))
    // W2 (Phase 22): the Assistant View shows the REAL QUARK now -- the avatar presentation from the
    // art track -- instead of a drawn ring-and-iris mark. `:app` -> docked module is the allowed
    // direction (it already depends on every other one), and :quark-avatar depends only on :core and
    // :app-shell, so this adds no cycle. CONFIG previously reached the avatar by class-name string
    // precisely because this dependency did not exist.
    implementation(project(":quark-avatar"))

    // Compose BOM keeps all Compose library versions aligned with one number.
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    // Chakra Petch via Downloadable Fonts (Monofonto substitute, M0 typography).
    implementation("androidx.compose.ui:ui-text-google-fonts")

    // QUARK on-device brain — QuarkOnDeviceBrain/QuarkAiAssistBridge now live in :quark-brain (QUARK
    // Brain Promotion, decision 88), so the litertlm dependency moved there with it; :app no longer
    // touches the Engine/Conversation types directly.

    // QUARK Phase 2b — custom voice. The on-device engine is sherpa-onnx (Kokoro + built-in
    // espeak-ng phonemization), which is native-only: its Kotlin API is source-vendored
    // (com.k2fsa.sherpa.onnx.Tts) and its native libs (libsherpa-onnx-jni.so) are supplied via
    // src/main/jniLibs/ from the pinned v1.13.2 android release tarball — NOT a Maven dependency
    // (sherpa-onnx publishes no Maven artifact). See voice/quark-phase2b/HANDOFF.md.
    // commons-compress unpacks the sherpa Kokoro model tarball on-device (tar.bz2).
    implementation("org.apache.commons:commons-compress:1.27.1")

    // Pure-logic unit tests (no emulator) — runbook Step 4.
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation(kotlin("test"))
}
