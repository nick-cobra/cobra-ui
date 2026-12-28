import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
    id("com.android.kotlin.multiplatform.library")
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

@OptIn(ExperimentalKotlinGradlePluginApi::class)
kotlin {
    jvmToolchain(21)
    android {
        namespace = "cobra.sample"
        compileSdk {
            version = release(37) { minorApiLevel = 1 }
        }
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        withHostTest { isIncludeAndroidResources = true }
    }
    val umbrella = XCFramework("PackagingSample")
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "PackagingSample"
            isStatic = true
            export("io.github.nick-cobra:cobra-ui:0.3.0")
            export("io.github.nick-cobra:cobra-navigation:0.3.0")
            umbrella.add(this)
        }
    }
    sourceSets {
        commonMain.dependencies {
            api("io.github.nick-cobra:cobra-ui:0.3.0")
            api("io.github.nick-cobra:cobra-navigation:0.3.0")
            implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
            implementation("org.jetbrains.compose.material3:material3:1.13.0")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        androidMain.dependencies {
            implementation("androidx.activity:activity-compose:1.13.0")
            implementation("org.jetbrains.androidx.navigation3:navigation3-ui:1.2.0")
            implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-navigation3:2.10.0")
        }
        getByName("androidHostTest").dependencies {
            implementation(kotlin("test-junit"))
            implementation("org.jetbrains.compose.ui:ui-test-junit4:1.13.0")
            implementation("androidx.test.ext:junit:1.3.0")
            implementation("org.robolectric:robolectric:$robolectricVersion")
        }
    }
}

tasks.withType<Test>().configureEach {
    // Gradle gets Robolectric's Android files, and the tests take them from this folder.
    inputs.files(copyRobolectricRuntime)
    systemProperty("robolectric.dependency.dir", copyRobolectricRuntime.get().destinationDir.path)
    systemProperty("robolectric.offline", "true")
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
}
