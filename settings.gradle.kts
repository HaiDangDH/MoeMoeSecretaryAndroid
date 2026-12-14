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

rootProject.name = "MoeMoeSecretaryAndroid"

// Chiều phụ thuộc một chiều: :app -> :overlay -> :data -> :core
include(":core")
include(":data")
include(":overlay")
include(":app")
