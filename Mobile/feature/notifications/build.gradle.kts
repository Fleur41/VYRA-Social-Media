plugins {
    id("vyra.feature")
}

android { namespace = "com.vyra.feature.notifications" }

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
}
