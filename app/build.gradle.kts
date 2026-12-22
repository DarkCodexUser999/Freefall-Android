plugins { id("com.android.application") }

android {
    namespace = "freefall.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "freefall.android"
        minSdk = 30 // The first version with accessibility screenshots and the Enter action.
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies { implementation(project(":core")) }
