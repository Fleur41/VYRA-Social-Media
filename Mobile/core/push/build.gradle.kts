plugins {
    id("vyra.library")
    id("vyra.hilt")
}

android {
    namespace = "com.vyra.core.push"
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:data"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:ui"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.work)
    implementation(libs.firebase.messaging)
    testImplementation(libs.robolectric)
}
