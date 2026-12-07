plugins {
    id("com.android.library")
}

android {
    compileSdk {
        version = release(sdk("compileSdk")) { minorApiLevel = sdk("compileSdkMinor") }
    }
    defaultConfig { minSdk = sdk("minSdk") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(lib("coroutines-android"))
    testImplementation(lib("junit"))
    testImplementation(lib("coroutines-test"))
    testImplementation(lib("turbine"))
}
