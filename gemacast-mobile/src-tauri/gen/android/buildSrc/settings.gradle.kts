pluginManagement {
    repositories {
        // Resolve Kotlin DSL plugin transitives from the Google-hosted Maven Central
        // mirror before falling back to Maven Central, which can rate-limit CI runners.
        google()
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
    }
}
