plugins {
    id("vyra.feature")
}

android { namespace = "com.vyra.feature.live" }

dependencies {
    implementation(libs.livekit.android)
}
