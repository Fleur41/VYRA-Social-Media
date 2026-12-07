plugins {
    id("vyra.library")
    id("vyra.hilt")
}

android { namespace = "com.vyra.core.datastore" }

dependencies {
    implementation(project(":core:common"))
    implementation(libs.androidx.datastore.preferences)
}
