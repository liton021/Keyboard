pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "Lipiswar"
include(":app")
project(":app").projectDir = file("android/app")
include(":legacy-fixture")
project(":legacy-fixture").projectDir = file("test/legacy-app")
