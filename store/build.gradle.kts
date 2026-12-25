plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

android {
    namespace = "org.yiuos.store"
    buildFeatures.buildConfig = true
    defaultConfig {
        applicationId = "org.yiuos.store"
        versionCode = 1
        versionName = "0.1"
        // The fingerprint of the maker's list key (docs/publishing.md in YiuOS-Store, "setup").
        buildConfigField("String", "MAKER_KEY", "\"${providers.gradleProperty("yiu.makerKey").getOrElse("")}\"")
        // The public name of the GitHub "OAuth App" for signing in. It is not a secret.
        buildConfigField("String", "GITHUB_APP", "\"${providers.gradleProperty("yiu.gitHubApp").getOrElse("")}\"")
    }
}

dependencies {
    implementation(project(":shared"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
