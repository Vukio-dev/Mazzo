import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

/** A public value for Firebase, from the environment or else from `.env`, or null if neither has it. */
fun firebaseValue(name: String) = providers.environmentVariable(name).orElse(
    providers.fileContents(rootProject.layout.projectDirectory.file(".env")).asText.map { env ->
        env.lines().find { it.startsWith("$name=") }.orEmpty().substringAfter("=").trim('"', '\'')
    }
).orNull?.ifBlank { null }

/** What Firebase reads when the app starts, by the names it expects, which its Gradle plugin would write otherwise. */
val firebaseValues = mapOf(
    "google_app_id" to firebaseValue("FIREBASE_APP_ID"),
    "project_id" to firebaseValue("FIREBASE_PROJECT_ID"),
    "google_api_key" to firebaseValue("FIREBASE_API_KEY"),
)

/** That of the newest entry of the changelog, which names each version. */
@Suppress("UNCHECKED_CAST")
val newestVersion = providers.fileContents(
    rootProject.layout.projectDirectory.file("shared/src/commonMain/composeResources/files/changelog.json")
).asText.map { (JsonSlurper().parseText(it) as List<Map<String, String>>).first().getValue("version") }

android {
    namespace = "dev.vukio.mazzo"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "dev.vukio.mazzo"
        minSdk = 31
        targetSdk = 37
        // Android only installs an update with a higher one. The release workflow sets it.
        versionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 1
        versionName = newestVersion.get()
        // Without all of them Firebase does not start, and the app has no notifications.
        if (null !in firebaseValues.values) firebaseValues.forEach { (name, value) -> resValue("string", name, value!!) }
    }

    buildFeatures {
        resValues = true
    }

    // The libraries bring many more, and Android would believe that Mazzo speaks them.
    androidResources {
        localeFilters += listOf("en", "es")
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.firebase.messaging)
}
