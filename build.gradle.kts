plugins {
    kotlin("multiplatform") version "2.4.20" apply false
    kotlin("plugin.compose") version "2.4.20" apply false
    id("org.jetbrains.compose") version "1.13.0" apply false
    id("com.android.kotlin.multiplatform.library") version "9.2.1" apply false
    id("org.jetbrains.kotlinx.kover") version "0.9.8" apply false
}

subprojects {
    group = "io.github.nick-cobra"
    version = "0.2.2"

    plugins.withId("maven-publish") {
        // Maven Central asks for documentation beside every published jar. This one holds the README and the guide.
        val documentationJar = tasks.register<Jar>("documentationJar") {
            archiveClassifier.set("javadoc")
            from(rootProject.files("README.md", "LICENSE", "docs/components-and-navigation.md"))
        }
        extensions.configure<PublishingExtension> {
            publications.withType<MavenPublication>().configureEach {
                artifact(documentationJar)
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
                    developers {
                        developer {
                            id.set("nick-cobra")
                            name.set("CobraHQ")
                            url.set("https://github.com/nick-cobra")
                        }
                    }
                    scm {
                        url.set("https://github.com/nick-cobra/cobra-ui")
                        connection.set("scm:git:https://github.com/nick-cobra/cobra-ui.git")
                        developerConnection.set("scm:git:ssh://git@github.com/nick-cobra/cobra-ui.git")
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
