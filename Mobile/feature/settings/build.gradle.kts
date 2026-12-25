plugins {
    id("vyra.feature")
}

android { namespace = "com.vyra.feature.settings" }

dependencies {
    // Only makes the QR code for two-factor setup; the app never scans one.
    implementation(libs.zxing.core)
}
