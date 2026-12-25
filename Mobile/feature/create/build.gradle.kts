plugins {
    id("vyra.feature")
}

android { namespace = "com.vyra.feature.create" }

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.camera.camera2)
    implementation(libs.camera.compose)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.video)
    implementation(libs.coil.compose)
}
