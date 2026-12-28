plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

android {
    namespace = "org.yiuos.files"
    defaultConfig {
        applicationId = "org.yiuos.files"
        versionCode = 1
        versionName = "0.1"
    }
    buildFeatures.aidl = true
    buildTypes.configureEach { if (isMinifyEnabled) proguardFiles("rules.pro") }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.shizuku.api) // only used after the hidden option was turned on
    implementation(libs.shizuku.provider)
    implementation(libs.pdfbox) // finds words in PDF files and puts a signature in them
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
