plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "wishvault-backend"

// Product parsing shared with the Android app (see ../product-parsing/settings.gradle.kts).
includeBuild("../product-parsing")
