plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Version und Signatur kommen aus der Wurzel (build.gradle.kts, docs/releasing.md).
val ponsVersionName = rootProject.extra["ponsVersionName"] as String
val ponsVersionCode = rootProject.extra["ponsVersionCode"] as Int
@Suppress("UNCHECKED_CAST")
val ponsSigning = rootProject.extra["ponsSigning"] as Map<String, String>?

android {
    namespace = "de.axelcypher.pons.receiver"
    compileSdk = 37

    defaultConfig {
        applicationId = "de.axelcypher.pons.receiver"
        minSdk = 24
        targetSdk = 37
        versionCode = ponsVersionCode
        versionName = ponsVersionName
    }

    signingConfigs {
        if (ponsSigning != null) {
            create("release") {
                storeFile = file(ponsSigning.getValue("ANDROID_KEYSTORE_FILE"))
                storePassword = ponsSigning.getValue("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = ponsSigning.getValue("ANDROID_KEY_ALIAS")
                keyPassword = ponsSigning.getValue("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkReleaseBuilds = true
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(project(":protocol"))
    implementation(project(":update"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.kotlinx.coroutines.android)
    // Player: ExoPlayer mit HLS und DASH, HTTP über OkHttp (eigener Dns gegen Loopback, docs/receiver.md).
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.okhttp)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
