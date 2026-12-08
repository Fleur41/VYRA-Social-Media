plugins {
    id("vyra.feature")
}

android { namespace = "com.vyra.feature.stories" }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.coil.compose)
}
