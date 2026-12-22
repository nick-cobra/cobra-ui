plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}

android {
    namespace = "cobra.reference.app"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "cobra.reference"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.2.2"
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.activity:activity:1.13.0")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.jetbrains.compose.ui:ui-test-junit4:1.13.0")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
}

tasks.withType<Test>().configureEach {
    // Robolectric resolves its instrumented Android runtime outside Gradle's repositories.
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
}
