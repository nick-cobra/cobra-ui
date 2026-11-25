plugins {
    id("com.android.application")
}

android {
    namespace = "cobra.sample.app"
    compileSdk = 37
    defaultConfig {
        applicationId = "cobra.sample"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.2"
    }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.activity:activity:1.13.0")
}
