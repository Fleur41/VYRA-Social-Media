plugins {
    id("vyra.library")
    id("vyra.compose")
}

android {
    namespace = "com.vyra.core.designsystem"
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core:common"))
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
}
