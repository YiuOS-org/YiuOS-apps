plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

android {
    namespace = "org.yiuos.browser"
    defaultConfig {
        applicationId = "org.yiuos.browser"
        versionCode = 5
        versionName = "0.5"
        ndk.abiFilters += if (providers.gradleProperty("abi").orNull == "x86_64") "x86_64" else "arm64-v8a"
    }
    buildTypes.configureEach { proguardFile("rules.pro") }
    // The engine is 156 MB when it lies open in the app, 94 MB when it is packed.
    packaging.jniLibs.useLegacyPackaging = true
}

// Google's library for security keys, and whatever it brings along. Nothing of Google comes with the engine.
configurations.configureEach { exclude(group = "com.google.android.gms"); exclude(group = "com.google.firebase") }

dependencies {
    implementation(project(":shared"))
    // Phones have arm64. A simulated phone on a computer: ./gradlew :browser:assemblePreview -Pabi=x86_64
    implementation(if (providers.gradleProperty("abi").orNull == "x86_64") libs.gecko.x64 else libs.gecko.arm64)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
