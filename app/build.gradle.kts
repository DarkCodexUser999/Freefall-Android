plugins { id("com.android.application") }

android {
    namespace = "freefall.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "freefall.android"
        minSdk = 30 // The first version with accessibility screenshots and the Enter action.
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
}
