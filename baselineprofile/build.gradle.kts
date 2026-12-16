// Generates the app's Baseline Profile (see BaselineProfileGenerator): run
//   ./gradlew :app:generateBaselineProfile
// with a device or an emulator connected (Android 13 or later; no root needed), and the
// internet, as it watches a video. It installs the app's release build without R8's minifying
// (nonMinifiedRelease, which the plugin adds, so the profile has the classes' own names), goes
// through it, and writes what it ran to app/src/release/generated/baselineProfiles/, which
// release builds then ship. With several connected, it goes through it on each and keeps what
// ran on any: a phone and a tablet cover both of the player's layouts.
plugins {
    id("com.android.test")
    id("androidx.baselineprofile")
}

android {
    namespace = "com.antenna.baselineprofile"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 37
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    targetProjectPath = ":app"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

baselineProfile {
    // The device or emulator connected, rather than one Gradle makes and manages.
    useConnectedDevices = true
}

dependencies {
    implementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
}
