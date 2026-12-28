plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

android {
    namespace = "org.yiuos.music"
    defaultConfig {
        applicationId = "org.yiuos.music"
        versionCode = 1
        versionName = "0.1"
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.media3.exoplayer) // plays the songs
    implementation(libs.media3.session) // the notice, the lock screen and the buttons of earphones
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
