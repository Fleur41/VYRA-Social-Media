plugins {
    id("org.jetbrains.kotlin.plugin.compose")
}

dependencies {
    val bom = platform(lib("compose-bom"))
    "implementation"(bom)
    "implementation"(lib("compose-ui"))
    "implementation"(lib("compose-material3"))
    "implementation"(lib("compose-material-icons"))
    "implementation"(lib("compose-ui-tooling-preview"))
    "debugImplementation"(bom)
    "debugImplementation"(lib("compose-ui-tooling"))
}
