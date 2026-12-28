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
        namespace = "cobra.navigation"
        compileSdk {
            version = release(37) { minorApiLevel = 1 }
        }
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        withHostTest { isIncludeAndroidResources = true }
    }
    iosArm64()
    iosSimulatorArm64()
    applyDefaultHierarchyTemplate()
    sourceSets {
        // Contracts remain in dependency-free commonMain; only Compose platform adapters share this set.
        val composeMain by creating {
            dependsOn(commonMain.get())
            dependencies {
                api("org.jetbrains.androidx.navigation3:navigation3-ui:1.2.0")
                api("org.jetbrains.compose.runtime:runtime:1.13.0")
                api("org.jetbrains.compose.ui:ui:1.13.0")
                api("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
                api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
            }
        }
        androidMain.get().dependsOn(composeMain)
        getByName("iosMain").dependsOn(composeMain)
        androidMain.dependencies {
            // Its interface is experimental, so none of its types may appear in ours.
            implementation("org.jetbrains.compose.material3.adaptive:adaptive-navigation3:1.3.0")
        }
        getByName("androidHostTest").dependencies {
            implementation(kotlin("test-junit"))
            implementation("org.jetbrains.compose.ui:ui-test-junit4:1.13.0")
            implementation("org.jetbrains.compose.material3:material3:1.13.0")
            implementation("androidx.activity:activity-compose:1.13.0")
            implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-navigation3:2.10.0")
            implementation("androidx.test.ext:junit:1.3.0")
            implementation("androidx.window:window-testing:1.5.0")
            implementation("org.robolectric:robolectric:${rootProject.extra["robolectricVersion"]}")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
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
