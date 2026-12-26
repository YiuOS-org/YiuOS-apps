plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

android {
    namespace = "org.yiuos.calendar"
    defaultConfig {
        applicationId = "org.yiuos.calendar"
        versionCode = 1
        versionName = "0.1"
    }
}

dependencies {
    implementation(project(":shared"))
    // Calendars on a server need questions that Android's own web code cannot ask.
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
