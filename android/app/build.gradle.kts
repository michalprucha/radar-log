plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "cz.prucha.radaralert"
    compileSdk = 34

    defaultConfig {
        applicationId = "cz.prucha.radaralert"
        minSdk = 26
        targetSdk = 34
        versionCode = (project.findProperty("buildNumber") as String?)?.toIntOrNull() ?: 1
        versionName = "1.38"
    }
    signingConfigs {
        getByName("debug") {
            storeFile = file("radar-debug.keystore")
            storePassword = "android"
            keyAlias = "radar"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
