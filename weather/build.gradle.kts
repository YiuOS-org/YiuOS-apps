plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

android {
    namespace = "org.yiuos.weather"
    defaultConfig {
        applicationId = "org.yiuos.weather"
        versionCode = 1
        versionName = "0.1"
    }
    // The names of towns, so that nobody else is asked what the place is called where you are.
    sourceSets["main"].assets.directories += "../shared/towns"
}

dependencies {
    implementation(project(":shared"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
