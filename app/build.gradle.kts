import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

dependencies {
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.exifinterface:exifinterface:1.3.2")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    testImplementation("junit:junit:4.13.2")
}

android {
    namespace = "ru.example.ninexfifteen"
    compileSdk = 35
    androidResources.noCompress += "onnx"

    defaultConfig {
        applicationId = "ru.example.ninexfifteen"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "2.3"
    }

    flavorDimensions += "search"
    productFlavors {
        create("standard") { dimension = "search" }
        create("semantic") { dimension = "search" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    "semanticImplementation"("com.microsoft.onnxruntime:onnxruntime-android:1.23.2")
}

// Bundle the pinned model at build time so installed apps never need network access.
abstract class PrepareSemanticModel : DefaultTask() {
    @get:Input abstract val revision: Property<String>
    @get:Input abstract val artifactHashes: MapProperty<String, String>
    @get:Internal abstract val downloadCache: DirectoryProperty
    @get:Input abstract val offline: Property<Boolean>
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun prepare() {
        val base = "https://huggingface.co/onnx-community/TinyCLIP-ViT-40M-32-Text-19M-LAION400M-ONNX/resolve/${revision.get()}"
        val output = outputDirectory.get().asFile.resolve("semantic").apply { mkdirs() }
        val cache = downloadCache.get().asFile.apply { mkdirs() }
        val hashes = artifactHashes.get().toSortedMap()
        hashes.forEach { (path, hash) ->
            val name = path.substringAfterLast('/')
            val artifact = cache.resolve("$hash-$name")
            if (!artifact.isFile || sha256(artifact) != hash) {
                check(!offline.get()) { "Missing or invalid $name in the semantic model cache; build online once." }
                val temp = Files.createTempFile(cache.toPath(), "tinyclip-", ".download").toFile()
                try {
                    val connection = URI("$base/$path?download=true").toURL().openConnection().apply {
                        connectTimeout = 20_000
                        readTimeout = 60_000
                    }
                    connection.getInputStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
                    check(sha256(temp) == hash) { "SHA-256 mismatch for $name" }
                    Files.move(temp.toPath(), artifact.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    temp.delete()
                }
            }
            artifact.copyTo(output.resolve(name), overwrite = true)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(hashes.values.joinToString("\n").toByteArray())
        output.resolve("model-hash.txt").writeText(HexFormat.of().formatHex(digest))
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                digest.update(buffer, 0, count)
            }
        }
        return HexFormat.of().formatHex(digest.digest())
    }
}

val prepareSemanticModel = tasks.register<PrepareSemanticModel>("prepareSemanticModel") {
    revision.set("737108a175dc6c043d9e64cf738baa91a272f7cb")
    artifactHashes.set(mapOf(
        "onnx/model_quantized.onnx" to "5e9390262b0eb80caec3eb878acc8b77e116570a2d3b8ea4a59d13029d6f3329",
        "merges.txt" to "9fd691f7c8039210e0fced15865466c65820d09b63988b0174bfe25de299051a",
        "vocab.json" to "5047b556ce86ccaf6aa22b3ffccfc52d391ea4accdab9c2f2407da5b742d4363",
    ))
    downloadCache.set(gradle.gradleUserHomeDir.resolve("caches/9x15-semantic"))
    offline.set(gradle.startParameter.isOffline)
}

androidComponents.onVariants(androidComponents.selector().withFlavor("search" to "semantic")) { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(prepareSemanticModel, PrepareSemanticModel::outputDirectory)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}
