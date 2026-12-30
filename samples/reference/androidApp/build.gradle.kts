plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}

// Robolectric and the Android versions that the tests run on. The tests never download one that is missing here. For a
// test on another Android version, or after an update of Robolectric, change this list. The failed test names the file.
val robolectricVersion = "4.16.1"
val robolectricAndroidVersions = listOf(
    "16-robolectric-13921718-i7",
)
val copyRobolectricRuntime = tasks.register<Sync>("copyRobolectricRuntime") {
    // One configuration for each, because Gradle keeps only the newest version in a shared one.
    robolectricAndroidVersions.forEach { version ->
        val runtime = dependencies.create("org.robolectric:android-all-instrumented:$version")
        from(configurations.detachedConfiguration(runtime).apply { isTransitive = false })
    }
    into(layout.buildDirectory.dir("robolectric"))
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
        versionName = "0.4.0"
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.activity:activity:1.13.0")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.jetbrains.compose.ui:ui-test-junit4:1.13.0")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("org.robolectric:robolectric:$robolectricVersion")
}

tasks.withType<Test>().configureEach {
    // Gradle gets Robolectric's Android files, and the tests take them from this folder.
    inputs.files(copyRobolectricRuntime)
    systemProperty("robolectric.dependency.dir", copyRobolectricRuntime.get().destinationDir.path)
    systemProperty("robolectric.offline", "true")
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
}
