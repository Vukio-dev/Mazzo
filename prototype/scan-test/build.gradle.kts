// PROTOTYPE, throwaway. See README.md.
plugins { id("com.android.application") version "9.5.3" }

android {
    namespace = "scantest"
    compileSdk { version = release(37) }
    defaultConfig {
        applicationId = "com.vukio.mazzo.scantest"
        minSdk = 26
        targetSdk = 36
    }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.13.1")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
