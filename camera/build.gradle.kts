import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

/** Fetches files and keeps them only when their 3241ac4ad8aa35bdaf33946776db29f7c283a413aa0b0dacb9483594b4531aad-256 is the right one. */
abstract class FetchAll : DefaultTask() {
    /** name to "sha link" */
    @get:Input abstract val all: MapProperty<String, String>
    @get:OutputDirectory abstract val folder: DirectoryProperty

    @TaskAction fun fetch() = all.get().forEach { (name, value) ->
        val (sha, link) = value.split(' '); val file = folder.get().file(name).asFile
        fun sum() = MessageDigest.getInstance("SHA-256").let { sum -> file.inputStream().use { val part = ByteArray(65536); while (true) { val n = it.read(part); if (n < 0) break; sum.update(part, 0, n) } }; sum.digest().joinToString("") { "%02x".format(it) } }
        if (!file.exists() || sum() != sha) { URI(link).toURL().openStream().use { from -> file.outputStream().use { from.copyTo(it) } }; if (sum() != sha) { file.delete(); throw GradleException("$name is not the file that was expected") } }
    }
}

// Finds people in a picture, for a soft background: "Selfie Segmentation" of MediaPipe, Apache 2.0. It runs on the phone only.
val fetchModels = tasks.register<FetchAll>("fetchModels") {
    all = mapOf("person.onnx" to "3241ac4ad8aa35bdaf33946776db29f7c283a413aa0b0dacb9483594b4531aad https://huggingface.co/onnx-community/mediapipe_selfie_segmentation/resolve/main/onnx/model.onnx")
    folder = layout.buildDirectory.dir("models")
}

android {
    namespace = "org.yiuos.camera"
    defaultConfig {
        applicationId = "org.yiuos.camera"
        versionCode = 1
        versionName = "0.1"
        // Phones have ARM. A simulated phone needs -Pyiu.x86.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") + if (providers.gradleProperty("yiu.x86").isPresent) listOf("x86_64") else emptyList() }
    }
    androidResources { noCompress += "onnx" }
    packaging { jniLibs { useLegacyPackaging = true } } // a much smaller download
    buildTypes.configureEach { if (isMinifyEnabled) proguardFiles("rules.pro") }
}
androidComponents { onVariants { it.sources.assets?.addGeneratedSourceDirectory(fetchModels, FetchAll::folder) } }

dependencies {
    implementation(project(":shared"))
    implementation(libs.camera.camera2) // talks to the camera
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.video)
    implementation(libs.camera.compose)
    implementation(libs.exif) // writes the place and the date
    implementation(libs.onnx) // finds the person for portraits
    implementation(libs.zxing) // reads codes
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
