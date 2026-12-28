plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

android {
    namespace = "org.yiuos.browser"
    defaultConfig {
        applicationId = "org.yiuos.browser"
        versionCode = 1
        versionName = "0.1"
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.webkit) // private profiles, dark pages
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
