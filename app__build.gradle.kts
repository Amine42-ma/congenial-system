plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.blockworld.game"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.blockworld.game"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "0.3"
    }

    // Fixed key so every build can be installed over the previous one (personal sideloading only).
    signingConfigs {
        create("game") {
            storeFile = file("basira.jks")
            storeType = "pkcs12"
            storePassword = "basira-sideload"
            keyAlias = "basira"
            keyPassword = "basira-sideload"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("game")
        }
        debug {
            signingConfig = signingConfigs.getByName("game")
        }
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
