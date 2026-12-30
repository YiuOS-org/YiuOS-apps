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

// Reads the words in scans (Tesseract, Apache 2.0) in Greek and English. It runs on the phone only.
val fetchReader = tasks.register<FetchAll>("fetchReader") {
    all = mapOf("tesseract.aar" to "bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a https://jitpack.io/cz/adaptech/tesseract4android/tesseract4android/4.9.0/tesseract4android-4.9.0.aar")
    folder = layout.buildDirectory.dir("reader")
}
val letters = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0"
val fetchLetters = tasks.register<FetchAll>("fetchLetters") {
    all = mapOf("ell.traineddata" to "4fba8a0b461038d51f1c20d043d4f2ac38c4e778f1b90830847f7bd8fa3ba726 $letters/ell.traineddata", "eng.traineddata" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2 $letters/eng.traineddata")
    folder = layout.buildDirectory.dir("letters")
}

android {
    namespace = "org.yiuos.documents"
    defaultConfig {
        applicationId = "org.yiuos.documents"
        versionCode = 1
        versionName = "0.1"
        // Phones have ARM. A simulated phone needs -Pyiu.x86.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") + if (providers.gradleProperty("yiu.x86").isPresent) listOf("x86_64") else emptyList() }
    }
    packaging { jniLibs { useLegacyPackaging = true } } // a much smaller download
    buildTypes.configureEach { if (isMinifyEnabled) proguardFiles("rules.pro") }
}
androidComponents { onVariants { it.sources.assets?.addGeneratedSourceDirectory(fetchLetters, FetchAll::folder) } }

dependencies {
    implementation(project(":shared"))
    implementation(libs.pdfbox) // changes PDF files: forms, marks, pages, passwords
    implementation(files(fetchReader.map { it.folder.file("tesseract.aar") })) // reads the words in scans
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
