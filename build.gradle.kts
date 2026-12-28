plugins {
    alias(libs.plugins.android.app) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.compose) apply false
}

// Settings that every app shares.
subprojects {
    fun com.android.build.api.dsl.CommonExtension.common() {
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        defaultConfig.minSdk = 29 // Android 10, on the Xperia XA1
        buildFeatures.compose = true
        testOptions.unitTests.isIncludeAndroidResources = true
        testOptions.unitTests.all {
            it.environment("LC_ALL", "C.UTF-8") // file names with Greek letters, as on Android
            it.maxParallelForks = 2
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("robolectric.offline", "false")
            it.outputs.dir(layout.buildDirectory.dir("screens"))
        }
        lint.checkDependencies = false
    }
    plugins.withId("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> { common() }
    }
    plugins.withId("com.android.application") {
        extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
            common()
            defaultConfig.targetSdk = 36
            buildTypes.getByName("release") {
                isMinifyEnabled = true
                isShrinkResources = true
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            }
            // The same as a release, but anyone can build it: for trying on a phone. Debug builds are far slower.
            buildTypes.create("preview") {
                initWith(buildTypes.getByName("release"))
                signingConfig = signingConfigs.getByName("debug")
                matchingFallbacks += "release"
            }
            // Google's encrypted list of libraries. Nobody else can read it, so leave it out.
            dependenciesInfo.includeInApk = false
            dependenciesInfo.includeInBundle = false
        }
    }
}
