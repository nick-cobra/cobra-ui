plugins {
    kotlin("multiplatform") version "2.4.20" apply false
    kotlin("plugin.compose") version "2.4.20" apply false
    id("org.jetbrains.compose") version "1.12.1" apply false
    id("com.android.kotlin.multiplatform.library") version "9.2.1" apply false
    id("org.jetbrains.kotlinx.kover") version "0.9.8" apply false
}

subprojects {
    group = "io.github.nick-cobra"
    version = "0.1.2"

    plugins.withId("maven-publish") {
        extensions.configure<PublishingExtension> {
            publications.withType<MavenPublication>().configureEach {
                pom {
                    name.set(project.name)
                    description.set("A mobile UI and navigation toolkit for Compose Multiplatform")
                    url.set("https://github.com/nick-cobra/cobra-ui")
                    licenses {
                        license {
                            name.set("MIT")
                            url.set("https://opensource.org/license/mit")
                        }
                    }
                    scm {
                        url.set("https://github.com/nick-cobra/cobra-ui")
                        connection.set("scm:git:https://github.com/nick-cobra/cobra-ui.git")
                    }
                }
            }
            repositories {
                maven {
                    name = "packaging"
                    url = uri(providers.gradleProperty("packagingRepository")
                        .getOrElse(rootProject.layout.buildDirectory.dir("repository").get().asFile.path))
                }
            }
        }
    }
}
