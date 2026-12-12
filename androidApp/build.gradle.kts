
// The Android app: activity, manifest, launcher icon and the native detector
// library (CMake: ../cpp core + JNI bridge + OpenCV, linked statically).
plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

// Release signing: MARKERCHECK_RELEASE_* properties, kept in
// ~/.gradle/gradle.properties (never in the repo). Without them the release
// build falls back to the debug key.
val releaseStoreFile = providers.gradleProperty("MARKERCHECK_RELEASE_STORE_FILE").orNull
val abis = providers.gradleProperty("markercheck.abis").get().split(",").map { it.trim() }

android {
    namespace = "com.markercheck"
    // Compose 1.13 needs the 37.1 minor SDK release.
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) { minorApiLevel = 1 }
    }
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = "com.markercheck"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 2
        versionName = "1.1.0"
        ndk { abiFilters += abis }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DMARKERCHECK_ROOT=${rootDir.absolutePath}",
                    "-DANDROID_STL=c++_static",
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.cmake.get()
        }
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = providers.gradleProperty("MARKERCHECK_RELEASE_STORE_PASSWORD").get()
                keyAlias = providers.gradleProperty("MARKERCHECK_RELEASE_KEY_ALIAS").get()
                keyPassword = providers.gradleProperty("MARKERCHECK_RELEASE_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        // Debug builds install next to the released app (own id and name), so
        // testing on a phone never replaces the real install or its History.
        debug {
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appLabel"] = "MarkerCheck debug"
        }
        release {
            manifestPlaceholders["appLabel"] = "@string/app_name"
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs { useLegacyPackaging = false }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.ui)
    implementation(libs.kotlinx.coroutines.android)
}
