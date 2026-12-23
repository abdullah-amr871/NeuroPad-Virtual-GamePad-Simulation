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
        // Google's mirror of Maven Central, for Robolectric's two large Android files only (350 MB).
        // Maven Central refuses them to busy addresses such as CI runners (429 Too Many Requests).
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            content { includeModule("org.robolectric", "android-all-instrumented") }
        }
        mavenCentral()
        maven("https://jitpack.io") {
            content { includeGroupAndSubgroups("com.github.MuntashirAkon") }
        }
    }
}

rootProject.name = "NeuroPad"
include(":app")
