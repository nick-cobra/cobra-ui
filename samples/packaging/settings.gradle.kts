pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

check(org.gradle.util.GradleVersion.current().version == "9.7.0") {
    "Cobra UI requires Gradle 9.7.0."
}

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository {
                maven { url = uri(providers.gradleProperty("packagingRepository").get()) }
            }
            filter { includeGroup("io.github.nick-cobra") }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "cobra-ui-packaging-consumer"
include(":shared", ":androidApp")
