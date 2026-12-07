plugins {
    id("com.android.application")
    id("vyra.compose")
    id("vyra.hilt")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    compileSdk {
        version = release(sdk("compileSdk")) { minorApiLevel = sdk("compileSdkMinor") }
    }
    defaultConfig {
        minSdk = sdk("minSdk")
        targetSdk = sdk("targetSdk")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
