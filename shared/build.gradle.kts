plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
}

android { namespace = "org.yiuos.shared" }

dependencies {
    api(platform(libs.compose.bom))
    api(libs.compose.foundation)
    api(libs.activity.compose)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
