plugins {
    // Lets Gradle auto-provision the Java 25 toolchain if it isn't found locally.
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.9.0"
}

rootProject.name = "meteus"
