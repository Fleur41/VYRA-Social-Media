plugins {
    id("vyra.library")
    id("vyra.hilt")
}

android {
    namespace = "com.vyra.core.common"
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    testImplementation(libs.robolectric)
}
