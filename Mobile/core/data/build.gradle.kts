plugins {
    id("vyra.library")
    id("vyra.hilt")
}

android {
    namespace = "com.vyra.core.data"
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:network"))
    implementation(project(":core:database"))
    api(project(":core:datastore"))
    api(libs.paging.runtime)
    implementation(libs.moshi)
    implementation(libs.androidx.core.ktx)
    implementation(libs.coil.compose)
    testImplementation(libs.okhttp)
    testImplementation(libs.robolectric)
    testImplementation(libs.paging.testing)
}
