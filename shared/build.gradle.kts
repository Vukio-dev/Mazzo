import java.net.URI
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
}

/** Downloads the latest Catalogue, which is never committed, so that the app ships with it. */
abstract class FetchCatalogue : DefaultTask() {
    @get:Input
    abstract val supabaseUrl: Property<String>

    @get:OutputDirectory
    abstract val resources: DirectoryProperty

    @TaskAction
    fun fetch() {
        val connection = URI("${supabaseUrl.get()}/storage/v1/object/public/catalogue/catalogue.json").toURL().openConnection()
        connection.connectTimeout = 30_000
        connection.readTimeout = 30_000
        val catalogue = connection.getInputStream().use { it.readBytes() }
        resources.file("files/catalogue.json").get().asFile.apply { parentFile.mkdirs() }.writeBytes(catalogue)
    }
}

val fetchCatalogue = tasks.register<FetchCatalogue>("fetchCatalogue") {
    supabaseUrl = providers.environmentVariable("SUPABASE_URL").orElse(
        providers.fileContents(rootProject.layout.projectDirectory.file(".env")).asText.map { env ->
            env.lines().first { it.startsWith("SUPABASE_URL=") }.substringAfter("=").trim('"', '\'')
        }
    )
    resources = layout.buildDirectory.dir("catalogue")
    outputs.upToDateWhen { false }
    // With --offline, the last one downloaded is good enough.
    val downloaded = resources.file("files/catalogue.json")
    val isOffline = gradle.startParameter.isOffline
    onlyIf { !isOffline || !downloaded.get().asFile.exists() }
}

compose.resources {
    packageOfResClass = "com.vukio.mazzo.resources"
    for (sourceSet in listOf("androidMain", "iosMain")) {
        customDirectory(sourceSet, fetchCatalogue.flatMap { it.resources })
    }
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
            implementation(libs.navigationevent.compose)
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
