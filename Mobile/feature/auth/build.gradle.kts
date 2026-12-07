plugins {
    id("vyra.feature")
}

android { namespace = "com.vyra.feature.auth" }

dependencies {
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)
}
