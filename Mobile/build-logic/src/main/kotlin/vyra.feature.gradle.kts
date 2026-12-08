plugins {
    id("vyra.library")
    id("vyra.compose")
    id("vyra.hilt")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:data"))
    implementation(project(":core:ui"))
    implementation(lib("paging-compose"))
    implementation(lib("androidx-lifecycle-runtime-compose"))
    implementation(lib("androidx-lifecycle-viewmodel-compose"))
    implementation(lib("androidx-navigation-compose"))
    implementation(lib("androidx-hilt-navigation-compose"))
    implementation(lib("serialization-json"))
}
