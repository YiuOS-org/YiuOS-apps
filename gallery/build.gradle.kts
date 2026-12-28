import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

/** Fetches files and keeps them only when their SHA-256 is the right one. */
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

// What finds faces (MIT), knows them again and names things (both Apache 2.0). All from the OpenCV Zoo. They run on the phone only.
val zoo = "https://media.githubusercontent.com/media/opencv/opencv_zoo/main/models"
val fetchModels = tasks.register<FetchAll>("fetchModels") {
    all = mapOf(
        "find.onnx" to "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4 $zoo/face_detection_yunet/face_detection_yunet_2023mar.onnx",
        "know.onnx" to "2b0e941e6f16cc048c20aee0c8e31f569118f65d702914540f7bfdc14048d78a $zoo/face_recognition_sface/face_recognition_sface_2021dec_int8.onnx",
        "name.onnx" to "cc028fe6cae7bc11a4ff53cfc9b79c920e8be65ce33a904ec3e2a8f66d77f95f $zoo/image_classification_mobilenet/image_classification_mobilenetv2_2022apr_int8.onnx",
    )
    folder = layout.buildDirectory.dir("models")
}

android {
    namespace = "org.yiuos.gallery"
    defaultConfig {
        applicationId = "org.yiuos.gallery"
        versionCode = 1
        versionName = "0.1"
        // Phones have ARM. A simulated phone needs -Pyiu.x86.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") + if (providers.gradleProperty("yiu.x86").isPresent) listOf("x86_64") else emptyList() }
    }
    sourceSets["main"].assets.directories += "../shared/towns" // the names of places
    androidResources { noCompress += "onnx" }
    packaging { jniLibs { useLegacyPackaging = true } } // a much smaller download
    buildTypes.configureEach { if (isMinifyEnabled) proguardFiles("rules.pro") }
}
androidComponents { onVariants { it.sources.assets?.addGeneratedSourceDirectory(fetchModels, FetchAll::folder) } }

dependencies {
    implementation(project(":shared"))
    implementation(libs.onnx) // runs the models on the phone
    implementation(libs.exif) // reads and writes the place, the date and the camera
    implementation(libs.media3.transformer) // edits videos with what the phone has
    implementation(libs.media3.effect)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
