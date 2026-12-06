plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "cn.elonzh.hanppie"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    buildToolsVersion = "36.1.0"
    defaultConfig {
        applicationId = "cn.elonzh.hanppie"
        minSdk = 26
        targetSdk = 36
        versionCode = rootProject.extra["releaseBuild"] as Int
        versionName = project.version.toString()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
    signingConfigs {
        val keystorePath = System.getenv("HANPPIE_ANDROID_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("HANPPIE_ANDROID_KEYSTORE_PASSWORD")
                    ?: error("HANPPIE_ANDROID_KEYSTORE_PASSWORD must be set with HANPPIE_ANDROID_KEYSTORE_PATH")
                keyAlias = System.getenv("HANPPIE_ANDROID_KEY_ALIAS")
                    ?: error("HANPPIE_ANDROID_KEY_ALIAS must be set with HANPPIE_ANDROID_KEYSTORE_PATH")
                keyPassword = System.getenv("HANPPIE_ANDROID_KEY_PASSWORD") ?: storePassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso)
    androidTestImplementation(libs.androidx.compose.test)
    androidTestImplementation(libs.androidx.datastore.preferences.core)
}
