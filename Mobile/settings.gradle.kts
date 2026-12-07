pluginManagement {
    includeBuild("build-logic")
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

rootProject.name = "VYRA"

include(":app")

include(":core:common")
include(":core:designsystem")
include(":core:network")
include(":core:datastore")
include(":core:database")
include(":core:data")

include(":feature:auth")
include(":feature:profile")
include(":feature:settings")
