plugins {
    id("vyra.feature")
}

android { namespace = "com.vyra.feature.chat" }

dependencies {
    implementation(project(":core:network"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.media3.exoplayer)
}
