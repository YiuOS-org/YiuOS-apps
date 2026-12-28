import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

/** Fetches one file and keeps it only when its SHA-256 is the right one. */
abstract class Fetch : DefaultTask() {
    @get:Input abstract val link: Property<String>
    @get:Input abstract val sha: Property<String>
    @get:Input abstract val fileName: Property<String>
    @get:OutputDirectory abstract val folder: DirectoryProperty

    @TaskAction fun fetch() {
        val file = folder.get().file(fileName.get()).asFile
        fun sum() = MessageDigest.getInstance("SHA-256").let { all -> file.inputStream().use { val part = ByteArray(65536); while (true) { val n = it.read(part); if (n < 0) break; all.update(part, 0, n) } }; all.digest().joinToString("") { "%02x".format(it) } }
        if (file.exists() && sum() == sha.get()) return
        URI(link.get()).toURL().openStream().use { from -> file.outputStream().use { from.copyTo(it) } }
        if (sum() != sha.get()) { file.delete(); throw GradleException("${fileName.get()} is not the file that was expected") }
    }
}

// Speech to text on the phone: whisper.cpp and a model for many languages, both under the MIT licence.
val whisper = "1.9.6"
val fetchModel = tasks.register<Fetch>("fetchModel") {
    link = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin"
    sha = "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898"; fileName = "ear.bin"
    folder = layout.buildDirectory.dir("model")
}
val fetchWhisper = tasks.register<Fetch>("fetchWhisper") {
    link = "https://github.com/ggml-org/whisper.cpp/archive/refs/tags/v$whisper.tar.gz"
    sha = "7ab15dc88022d2425ad94dcffd8abbf1b6d7018089b4e48d6b40780738e0b445"; fileName = "whisper.tar.gz"
    folder = layout.buildDirectory.dir("whisper-packed")
}
val unpackWhisper = tasks.register<Sync>("unpackWhisper") {
    from(fetchWhisper.map { tarTree(resources.gzip(it.folder.file("whisper.tar.gz"))) }); into(layout.buildDirectory.dir("whisper"))
    include(listOf("CMakeLists.txt", "LICENSE", "cmake/**", "include/**", "src/**", "ggml/**").map { "whisper.cpp-$whisper/$it" }); includeEmptyDirs = false
}

android {
    namespace = "org.yiuos.recorder"
    ndkVersion = "29.0.14206865"
    defaultConfig {
        applicationId = "org.yiuos.recorder"
        versionCode = 1
        versionName = "0.1"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        externalNativeBuild { cmake { arguments += "-DWHISPER=${layout.buildDirectory.dir("whisper/whisper.cpp-$whisper").get().asFile}"; targets += "ear" } }
    }
    // Always built for speed: without that, understanding speech takes many times longer.
    buildTypes.all { externalNativeBuild { cmake { arguments += "-DCMAKE_BUILD_TYPE=Release" } } }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.31.6" } }
    androidResources { noCompress += "bin" }
}
androidComponents { onVariants { it.sources.assets?.addGeneratedSourceDirectory(fetchModel, Fetch::folder) } }
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }.configureEach { dependsOn(unpackWhisper) }

dependencies {
    implementation(project(":shared"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
