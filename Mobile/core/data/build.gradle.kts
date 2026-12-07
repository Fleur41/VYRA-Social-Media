plugins {
    id("vyra.library")
    id("vyra.hilt")
}

android { namespace = "com.vyra.core.data" }

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:network"))
    implementation(project(":core:database"))
    api(project(":core:datastore"))
}
