plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.gerruhtz.thunderclap"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.gerruhtz.thunderclap"
        minSdk = 33 // The Thor ships with Android 13.
        targetSdk = 37
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "0.0.1"

        // ScreenScraper gives these to each app. Builds without them can't use it.
        for (name in listOf("SCREENSCRAPER_DEV_ID", "SCREENSCRAPER_DEV_PASSWORD")) {
            buildConfigField("String", name, "\"${System.getenv(name).orEmpty()}\"")
        }
    }

    signingConfigs {
        // Public on purpose, so every CI build can update the previous one.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    testImplementation(libs.junit)
}
