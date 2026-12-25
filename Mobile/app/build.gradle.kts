import com.android.build.api.dsl.ApplicationProductFlavor

plugins {
    id("vyra.application")
}

fun setting(name: String, default: String): String =
    providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() } ?: default

/** Firebase reads these names by itself. Without them the app has no pushes and doesn't offer any. */
fun ApplicationProductFlavor.firebase(flavor: String) {
    val appId = setting("vyra.${flavor}FirebaseAppId", "")
    if (appId.isEmpty()) return
    resValue("string", "google_app_id", appId)
    resValue("string", "google_api_key", setting("vyra.${flavor}FirebaseApiKey", ""))
    resValue("string", "project_id", setting("vyra.${flavor}FirebaseProjectId", ""))
    resValue("string", "gcm_defaultSenderId", appId.split(":")[1])
}

android {
    namespace = "com.vyra.app"

    defaultConfig {
        applicationId = "com.vyra.app"
        // Each upload to Play needs a higher code: pass -Pvyra.versionCode=<n>.
        versionCode = setting("vyra.versionCode", "1").toInt()
        versionName = "0.1.0"
    }

    // The upload key for Play. Its file and passwords come from outside the repository, for example
    // ~/.gradle/gradle.properties or ORG_GRADLE_PROJECT_vyra.upload* variables; without them,
    // release builds are unsigned. Play re-signs the app with its own key (Play App Signing).
    val upload = setting("vyra.uploadStoreFile", "")
    if (upload.isNotEmpty()) {
        signingConfigs.create("upload") {
            storeFile = file(upload)
            storePassword = setting("vyra.uploadStorePassword", "")
            keyAlias = setting("vyra.uploadKeyAlias", "upload")
            keyPassword = setting("vyra.uploadKeyPassword", "")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    androidResources { generateLocaleConfig = true }

    // Each environment is a separate app, so all three can be installed on one phone.
    // Staging and prod have no server yet: pass -Pvyra.stagingUrl / -Pvyra.prodUrl to point them at one.
    flavorDimensions += "environment"
    productFlavors {
        create("dev") {
            dimension = "environment"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            resValue("string", "app_name", "VYRA Dev")
            buildConfigField("String", "BASE_URL", "\"${setting("vyra.devUrl", "http://localhost:8000/")}\"")
            buildConfigField("String", "GOOGLE_CLIENT_ID", "\"${setting("vyra.devGoogleClientId", "")}\"")
            firebase("dev")
        }
        create("staging") {
            dimension = "environment"
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            resValue("string", "app_name", "VYRA Staging")
            buildConfigField("String", "BASE_URL", "\"${setting("vyra.stagingUrl", "https://staging.vyra.invalid/")}\"")
            buildConfigField("String", "GOOGLE_CLIENT_ID", "\"${setting("vyra.stagingGoogleClientId", "")}\"")
            firebase("staging")
        }
        create("prod") {
            dimension = "environment"
            resValue("string", "app_name", "VYRA")
            buildConfigField("String", "BASE_URL", "\"${setting("vyra.prodUrl", "https://api.vyra.invalid/")}\"")
            buildConfigField("String", "GOOGLE_CLIENT_ID", "\"${setting("vyra.prodGoogleClientId", "")}\"")
            firebase("prod")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("upload")?.let { signingConfig = it }
        }
        // Release's shrinking against the local server, to find what R8 breaks before Play does.
        // Signed with the debug key and never uploaded: ./gradlew :app:installDevMinified
        create("minified") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            applicationIdSuffix = ".minified"
        }
    }

    // The minified build uses release's code where debug and release differ (LeakCanary is debug only).
    sourceSets.getByName("minified").kotlin.srcDir("src/release/kotlin")

    lint {
        warningsAsErrors = false
        abortOnError = true
        checkDependencies = true
        // Versions are updated on purpose, together, not whenever a new one appears.
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

// Dev builds talk to a local server over plain HTTP, so there is never a release of them.
androidComponents {
    beforeVariants(selector().withFlavor("environment" to "dev").withBuildType("release")) { it.enable = false }
    // The shrinking check only makes sense against the local server.
    beforeVariants(selector().withBuildType("minified")) { if (it.productFlavors.none { (_, f) -> f == "dev" }) it.enable = false }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:data"))
    implementation(project(":core:network"))
    implementation(project(":core:database"))
    implementation(project(":core:push"))
    implementation(project(":core:ui"))
    implementation(project(":feature:auri"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:calls"))
    implementation(project(":feature:chat"))
    implementation(project(":feature:communities"))
    implementation(project(":feature:create"))
    implementation(project(":feature:explore"))
    implementation(project(":feature:home"))
    implementation(project(":feature:missions"))
    implementation(project(":feature:notifications"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:live"))
    implementation(project(":feature:opportunities"))
    implementation(project(":feature:posts"))
    implementation(project(":feature:profile"))
    implementation(project(":feature:reels"))
    implementation(project(":feature:safety"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:stories"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.serialization.json)
    implementation(libs.coil.compose)

    // Debug builds only: reports objects kept after their screen is gone.
    debugImplementation(libs.leakcanary)
}
