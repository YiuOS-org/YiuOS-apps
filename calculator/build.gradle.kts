plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

android {
    namespace = "org.yiuos.calculator"
    defaultConfig {
        applicationId = "org.yiuos.calculator"
        versionCode = 1
        versionName = "0.1"
    }
}

dependencies {
    implementation(project(":shared"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
