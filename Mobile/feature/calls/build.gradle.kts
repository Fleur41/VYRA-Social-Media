plugins {
    id("vyra.feature")
}

android { namespace = "com.vyra.feature.calls" }

dependencies {
    // WebRTC comes with LiveKit, which the app already has for lives.
    implementation(libs.livekit.android)
}
