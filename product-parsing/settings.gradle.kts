// Pure Kotlin/JVM product parsing shared by the Android app and the backend. Both include this
// build (includeBuild), so the app and the server parse pages and compare prices identically.
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "product-parsing"
