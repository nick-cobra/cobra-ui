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

// With this property the sample uses only published packages from that repository. Without it, the sample uses the
// library source in this checkout.
val packagingRepository = providers.gradleProperty("packagingRepository").orNull

dependencyResolutionManagement {
    repositories {
        if (packagingRepository != null) {
            exclusiveContent {
                forRepository {
                    maven { url = uri(packagingRepository) }
                }
                filter { includeGroup("io.github.nick-cobra") }
            }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "cobra-ui-packaging-consumer"
if (packagingRepository == null) includeBuild("../..") {
    name = "cobra-ui"
}
include(":shared", ":androidApp")
