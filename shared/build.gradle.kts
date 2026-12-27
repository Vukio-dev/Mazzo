import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Only for the build, whose Java cannot read WebP. None of it goes in the app.
buildscript {
    dependencies { classpath(libs.imageio.webp) }
}

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

/** Downloads the latest Catalogue, which is never committed, so that the app ships with it and with its address. */
abstract class FetchCatalogue : DefaultTask() {
    @get:Input
    abstract val supabaseUrl: Property<String>

    @get:OutputDirectory
    abstract val resources: DirectoryProperty

    @TaskAction
    fun fetch() {
        val url = "${supabaseUrl.get()}/storage/v1/object/public/catalogue/catalogue.json"
        val connection = URI(url).toURL().openConnection()
        connection.connectTimeout = 30_000
        connection.readTimeout = 30_000
        val catalogue = connection.getInputStream().use { it.readBytes() }
        resources.file("files/catalogue.json").get().asFile.apply { parentFile.mkdirs() }.writeBytes(catalogue)
        resources.file("files/catalogue-url.txt").get().asFile.writeText(url)
    }
}

/** A public value about the server, from the environment or else from `.env`. */
fun serverValue(name: String) = providers.environmentVariable(name).orElse(
    providers.fileContents(rootProject.layout.projectDirectory.file(".env")).asText.map { env ->
        env.lines().first { it.startsWith("$name=") }.substringAfter("=").trim('"', '\'')
    }
)

/** Writes how the app reaches the server. */
abstract class WriteServerConfig : DefaultTask() {
    @get:Input
    abstract val values: MapProperty<String, String>

    @get:OutputDirectory
    abstract val resources: DirectoryProperty

    @TaskAction
    fun write() {
        resources.file("files/server.json").get().asFile.apply { parentFile.mkdirs() }.writeText(JsonOutput.toJson(values.get()))
    }
}

val writeServerConfig = tasks.register<WriteServerConfig>("writeServerConfig") {
    values.put("url", serverValue("SUPABASE_URL"))
    values.put("publishableKey", serverValue("SUPABASE_PUBLISHABLE_KEY"))
    values.put("googleClientId", serverValue("GOOGLE_WEB_CLIENT_ID"))
    resources = layout.buildDirectory.dir("serverConfig")
}

val fetchCatalogue = tasks.register<FetchCatalogue>("fetchCatalogue") {
    supabaseUrl = serverValue("SUPABASE_URL")
    resources = layout.buildDirectory.dir("catalogue")
    outputs.upToDateWhen { false }
    // With --offline, the last one downloaded is good enough.
    val lastWritten = resources.file("files/catalogue-url.txt")
    val isOffline = gradle.startParameter.isOffline
    onlyIf { !isOffline || !lastWritten.get().asFile.exists() }
}

/**
 * Downloads a picture of every Printing and product and shrinks it to 200 px wide. The first run downloads more than
 * 1 GB. It can be stopped: the next one only downloads what is missing. A product may be left without its picture.
 */
// shortcut: a picture that the source replaces is not downloaded again, until its file or `build` is deleted.
abstract class FetchPictures : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val catalogue: RegularFileProperty

    /** Not declared as an output, because Gradle empties those after a run that was stopped. */
    @get:Internal
    abstract val pictures: DirectoryProperty

    @TaskAction
    fun fetch() {
        ImageIO.setUseCache(false)
        @Suppress("UNCHECKED_CAST")
        val parts = JsonSlurper().parse(catalogue.get().asFile) as Map<String, List<Map<String, Any?>>>
        // A Catalogue from before there were products has none.
        val productProblems = problemsFetching(
            parts["products"].orEmpty().filter { it["picture"] != null }.associate { "products/${it["code"]}" to "${it["picture"]}" },
        )
        // The app shows a label.
        productProblems.forEach { logger.warn("A product has no picture: $it") }
        val problems = problemsFetching(parts.getValue("printings").associate { "${it["language"]}/${it["id"]}" to "${it["picture"]}" })
        if (problems.isNotEmpty()) {
            throw GradleException("${problems.size} pictures failed. Run it again to retry only those.\n${problems.joinToString("\n")}")
        }
    }

    /** Of the pictures at these addresses, by the name of their file, downloads those that are missing. */
    private fun problemsFetching(addresses: Map<String, String>): List<String> {
        val missing = addresses.mapKeys { (name, _) -> pictures.file("$name.jpg").get().asFile }.filterKeys { !it.exists() }
        val pool = Executors.newFixedThreadPool(16)
        return try {
            pool.invokeAll(missing.map { (file, url) -> Callable { problemFetching(url, file) } }).mapNotNull { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun problemFetching(url: String, file: File): String? {
        var problem: Exception? = null
        repeat(3) {
            try {
                val original = download(url)
                file.parentFile.mkdirs()
                val unfinished = File(temporaryDir, "${file.parentFile.name}-${file.name}")
                writeSmall(original, unfinished)
                Files.move(unfinished.toPath(), file.toPath(), ATOMIC_MOVE)
                return null
            } catch (_: FileNotFoundException) {
                // The app shows a placeholder.
                logger.warn("The source has no picture at $url")
                return null
            } catch (e: Exception) {
                // Not only of the connection: a damaged picture or address has others.
                problem = e
            }
        }
        return "$url: $problem"
    }

    private fun download(url: String): BufferedImage {
        val connection = URI(url).toURL().openConnection()
        connection.connectTimeout = 30_000
        connection.readTimeout = 30_000
        val bytes = connection.getInputStream().use { it.readBytes() }
        return ImageIO.read(bytes.inputStream()) ?: readWebp(bytes)
    }

    /** Asks for its reader by name, because ImageIO may not find those of a build script. */
    private fun readWebp(bytes: ByteArray): BufferedImage {
        val reader = WebPImageReaderSpi().createReaderInstance()
        return try {
            ImageIO.createImageInputStream(bytes.inputStream()).use {
                reader.input = it
                reader.read(0)
            }
        } finally {
            reader.dispose()
        }
    }

    private fun writeSmall(original: BufferedImage, file: File) {
        // In two steps, because one that shrinks to less than half skips pixels.
        val small = listOf(400, 200).fold(original) { image, width ->
            val height = original.height * width / original.width
            BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
                val graphics = createGraphics()
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                graphics.drawImage(image, 0, 0, width, height, Color.WHITE, null)
                graphics.dispose()
            }
        }
        val writer = ImageIO.getImageWritersByFormatName("jpg").next()
        val quality = writer.defaultWriteParam.apply {
            compressionMode = ImageWriteParam.MODE_EXPLICIT
            compressionQuality = 0.7f
        }
        file.outputStream().use { stream ->
            ImageIO.createImageOutputStream(stream).use {
                writer.output = it
                writer.write(null, IIOImage(small, null, null), quality)
            }
        }
        writer.dispose()
    }
}

val fetchPictures = tasks.register<FetchPictures>("fetchPictures") {
    catalogue = layout.file(fetchCatalogue.map { it.resources.file("files/catalogue.json").get().asFile })
    pictures = layout.buildDirectory.dir("pictures")
    val isOffline = gradle.startParameter.isOffline
    onlyIf { !isOffline }
}

/** What the app ships and the repo lacks. With `-Ppictures=false` it leaves the pictures out. */
val downloadedResources = tasks.register<Sync>("downloadedResources") {
    from(fetchCatalogue)
    from(writeServerConfig)
    if (providers.gradleProperty("pictures").orNull != "false") {
        from(fetchPictures.map { it.pictures }) { into("files/pictures") }
    }
    into(layout.buildDirectory.dir("downloadedResources"))
}

compose.resources {
    packageOfResClass = "com.vukio.mazzo.resources"
    for (sourceSet in listOf("androidMain", "iosMain")) {
        customDirectory(sourceSet, layout.dir(downloadedResources.map { it.destinationDir }))
    }
}

// It never deletes what is gone, so pictures from an earlier build would ship in one made without them.
tasks.matching { it.name == "copyAndroidMainComposeResourcesToAndroidAssets" }.configureEach {
    doFirst { outputs.files.forEach { it.deleteRecursively() } }
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

kotlin {
    android {
        namespace = "com.vukio.mazzo.shared"
        compileSdk {
            version = release(37) {
                minorApiLevel = 1
            }
        }
        minSdk = 31
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
        androidResources.enable = true
        withHostTest {}
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.resources)
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.navigationevent.compose)
            implementation(libs.room.runtime)
            implementation(libs.sqlite.bundled)
            implementation(libs.supabase.auth)
            implementation(libs.supabase.postgrest)
            api(libs.kotlinx.coroutines.core)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.camera.camera2)
            implementation(libs.androidx.camera.view)
            implementation(libs.androidx.credentials)
            implementation(libs.androidx.credentials.play.services)
            implementation(libs.googleid)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.mlkit.text.recognition)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

dependencies {
    listOf("kspAndroid", "kspIosArm64", "kspIosSimulatorArm64").forEach { add(it, libs.room.compiler) }
}

// The tests run on the computer, and the Android version of SQLite only has binaries for phones.
configurations.matching { it.name == "androidHostTestRuntimeClasspath" }.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("androidx.sqlite:sqlite-bundled-android"))
            .using(module("androidx.sqlite:sqlite-bundled-jvm:${libs.versions.sqlite.get()}"))
        substitute(module("androidx.sqlite:sqlite-bundled"))
            .using(module("androidx.sqlite:sqlite-bundled-jvm:${libs.versions.sqlite.get()}"))
    }
}
