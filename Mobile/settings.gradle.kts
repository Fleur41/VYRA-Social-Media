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
        // LiveKit's audio routing library is only published there; nothing else may come from it.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeGroup("com.github.davidliu") }
        }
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
include(":core:push")
include(":core:ui")

include(":feature:auri")
include(":feature:auth")
include(":feature:calls")
include(":feature:chat")
include(":feature:communities")
include(":feature:create")
include(":feature:explore")
include(":feature:home")
include(":feature:missions")
include(":feature:notifications")
include(":feature:live")
include(":feature:onboarding")
include(":feature:opportunities")
include(":feature:posts")
include(":feature:profile")
include(":feature:reels")
include(":feature:safety")
include(":feature:settings")
include(":feature:stories")
