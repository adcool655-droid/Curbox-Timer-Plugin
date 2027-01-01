plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "neth.iecal.curboxtablepresence"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "neth.iecal.curboxtablepresence"
        minSdk = 24
        targetSdk = 36
        // The release workflow passes its run number, so every release has a higher versionCode
        // than the one before and a versionName like 1.0.42. Bump major.minor here.
        val buildNumber = providers.environmentVariable("BUILD_NUMBER").orNull?.toInt()
        versionCode = buildNumber ?: 1
        versionName = "1.0" + (buildNumber?.let { ".$it" } ?: "")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // Release signing comes only from the environment (GitHub Actions secrets in CI), never
        // from files in the repo. Without it, assembleRelease builds an unsigned APK.
        val storePath = providers.environmentVariable("SIGNING_STORE_FILE").orNull
        if (storePath != null) {
            create("release") {
                storeFile = file(storePath)
                storePassword = providers.environmentVariable("SIGNING_STORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("SIGNING_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("SIGNING_KEY_PASSWORD").get()
            }
        }
    }

    flavorDimensions += "mode"
    productFlavors {
        create("plain") { dimension = "mode" }
        create("stream") { dimension = "mode" }
    }

    signingConfigs {
        create("ci") {
            val f = System.getenv("KEYSTORE_FILE")
            if (f != null) {
                storeFile = file(f)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug { if (System.getenv("KEYSTORE_FILE") != null) signingConfig = signingConfigs.getByName("ci") }
        release {
            signingConfig = signingConfigs.findByName("release")
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        // The Curbox API is a Binder service described by ICurboxApi.aidl.
        aidl = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Camera + on-device pose estimation. The ML Kit pose model ships inside the APK,
    // so detection works offline and without Google Play services.
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation("com.google.ai.edge.litert:litert:1.4.0")
    implementation("com.google.mlkit:face-detection:16.1.7")
    testImplementation(libs.junit)

    implementation("com.google.ai.edge.litert:litert:1.4.0")
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
