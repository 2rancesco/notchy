plugins {
    id("com.android.application")
}

val notchyVersionCode = providers.gradleProperty("notchyVersionCode").orNull?.toIntOrNull() ?: 2
val notchyVersionName = providers.gradleProperty("notchyVersionName").orNull ?: "0.1.1"
val releaseKeystoreFile = providers.environmentVariable("NOTCHY_KEYSTORE_FILE").orNull
val releaseKeystorePassword = providers.environmentVariable("NOTCHY_KEYSTORE_PASSWORD").orNull

android {
    namespace = "com.notchy.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.notchy.app"
        minSdk = 30
        targetSdk = 36
        versionCode = notchyVersionCode
        versionName = notchyVersionName
    }

    signingConfigs {
        if (!releaseKeystoreFile.isNullOrBlank() && !releaseKeystorePassword.isNullOrBlank()) {
            create("notchyRelease") {
                storeFile = file(releaseKeystoreFile)
                storePassword = releaseKeystorePassword
                keyAlias = "notchy-release"
                keyPassword = releaseKeystorePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Published builds always use one permanent private key. The debug key is
            // only a CI fallback while the release signing secrets are being configured.
            signingConfig = if (!releaseKeystoreFile.isNullOrBlank() && !releaseKeystorePassword.isNullOrBlank()) {
                signingConfigs.getByName("notchyRelease")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.dynamicanimation:dynamicanimation:1.1.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
}
