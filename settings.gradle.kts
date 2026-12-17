pluginManagement {
    repositories {
        google()
        // Google's mirror serves the same Maven Central artifacts when shared
        // GitHub runner addresses are rate limited by repo.maven.apache.org.
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
    }
}
rootProject.name = "Lipiswar"
include(":app")
project(":app").projectDir = file("android/app")
include(":legacy-fixture")
project(":legacy-fixture").projectDir = file("test/legacy-app")
include(":content-fixture")
project(":content-fixture").projectDir = file("test/content-receiver")
