plugins {
    id("vyra.feature")
}

android { namespace = "com.vyra.feature.create" }

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.coil.compose)
}
