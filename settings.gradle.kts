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
        google()
        mavenCentral()
    }
}

rootProject.name = "cobra-ui"
include(":cobra-ui", ":cobra-navigation")
