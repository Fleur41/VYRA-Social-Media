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
    ksp(libs.moshi.codegen)
    implementation(libs.androidx.core.ktx)
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.datasource)
    implementation(libs.media3.okhttp)
    implementation(libs.media3.database)
    testImplementation(libs.okhttp)
    testImplementation(libs.androidx.datastore.preferences)
    testImplementation(libs.robolectric)
    testImplementation(libs.paging.testing)
}
