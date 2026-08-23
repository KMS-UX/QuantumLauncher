plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Pure Kotlin/JVM — no Android/Compose deps (state engine, parser, geometry math). Unit-tests with
// zero emulator. Extracted out of :app (App Shell Integration, Phase 3) so :app-shell / :optics /
// :nav can all depend on NavigationChannel/PhosphorHue/etc. without depending on the launcher app.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")

    /*
     * ZXing core, for QR BURST -- the transport that reaches a device with nothing installed on it.
     *
     * ONLY THE SECOND NEW DEPENDENCY THIS PROJECT HAS TAKEN IN MANY ROUNDS (androidx.window, for the
     * hinge, was the first), so it is worth saying why rather than letting it appear in a diff.
     * A QR encoder is Reed-Solomon error correction, mask-pattern selection and version fitting --
     * roughly eight hundred lines of well-specified maths where a subtle mistake produces a code that
     * looks perfect and does not scan. That is the worst possible failure mode for this feature and
     * exactly the kind of thing not to hand-roll.
     *
     * `com.google.zxing:core` is pure Java with no Android dependencies, which is why it can live in
     * this module at all -- :core is deliberately Android-free so it stays unit-testable with no
     * emulator, and that property is worth more than avoiding a dependency. The Android-specific
     * half of ZXing (`zxing-android-embedded`, camera scanning) is NOT taken: we only ever encode.
     */
    implementation("com.google.zxing:core:3.5.3")

    // The QR tests DECODE what the encoder produced, so the reader half is a test dependency.
    testImplementation("com.google.zxing:core:3.5.3")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation(kotlin("test"))
}
