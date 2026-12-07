plugins {
    id("vyra.library")
    id("vyra.hilt")
}

android { namespace = "com.vyra.core.network" }

dependencies {
    implementation(project(":core:common"))
    api(libs.retrofit)
    implementation(libs.retrofit.moshi)
    implementation(libs.moshi)
    ksp(libs.moshi.codegen)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    testImplementation(libs.okhttp.mockwebserver)
}
