import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.kotlinx.kover")
    `maven-publish`
}

@OptIn(ExperimentalKotlinGradlePluginApi::class, ExperimentalAbiValidation::class)
kotlin {
    abiValidation { keepLocallyUnsupportedTargets.set(false) }
    jvmToolchain(21)
    android {
        namespace = "cobra.ui"
        compileSdk {
            version = release(37) { minorApiLevel = 1 }
        }
        minSdk = 26
        withHostTest { isIncludeAndroidResources = true }
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    iosArm64()
    iosSimulatorArm64 {
        // iOS gives a process the th_TH locale only when its bundle declares Thai.
        binaries.getTest("DEBUG").linkerOpts(
            "-sectcreate", "__TEXT", "__info_plist", file("src/iosTest/Info.plist").path,
        )
    }
    sourceSets {
        commonMain.dependencies {
            api("org.jetbrains.compose.runtime:runtime:1.13.0")
            api("org.jetbrains.compose.ui:ui:1.13.0")
            api("org.jetbrains.kotlinx:kotlinx-datetime:0.8.0")
            implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
            implementation("org.jetbrains.compose.material3:material3:1.13.0")
            api("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
            api("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
            implementation("org.jetbrains.compose.ui:ui-test:1.13.0")
        }
        androidMain.dependencies {
            implementation("androidx.activity:activity-compose:1.13.0")
        }
        getByName("androidHostTest").dependencies {
            implementation(kotlin("test-junit"))
            implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
            implementation("org.jetbrains.compose.ui:ui-test-junit4:1.13.0")
            implementation("androidx.test.ext:junit:1.3.0")
            implementation("org.robolectric:robolectric:${rootProject.extra["robolectricVersion"]}")
        }
    }
}

val robolectricRuntime = rootProject.tasks.named<Sync>("copyRobolectricRuntime")
tasks.withType<Test>().configureEach {
    // Gradle gets Robolectric's Android files, and the tests take them from this folder.
    inputs.files(robolectricRuntime)
    systemProperty("robolectric.dependency.dir", robolectricRuntime.get().destinationDir.path)
    systemProperty("robolectric.offline", "true")
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
}
