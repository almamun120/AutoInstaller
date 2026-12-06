pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositories {
        google(); mavenCentral()
        maven("https://maven-central.storage-download.googleapis.com/maven2/") // Maven Central mirror (fallback)
        maven("https://jitpack.io")
    }
}
rootProject.name = "AutoInstaller"
include(":app")
