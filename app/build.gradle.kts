import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.glassui.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.glassui.app"
        minSdk = 33
        targetSdk = 36
        versionCode = 8
        versionName = "3.0.3"
    }

    // Release signing: the keystore is never committed. Locally it comes from
    // signing.properties, on GitHub Actions from repository secrets.
    val ks = rootProject.file("glassui.keystore")
    val local = Properties().apply {
        val f = rootProject.file("signing.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    fun secret(k: String): String? = (System.getenv(k) ?: local.getProperty(k))?.trim()?.ifEmpty { null }

    signingConfigs {
        create("release") {
            if (ks.exists()) {
                storeFile = ks
                storePassword = secret("KEYSTORE_PASSWORD")
                keyAlias = secret("KEY_ALIAS") ?: "glassui"
                keyPassword = secret("KEY_PASSWORD") ?: secret("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (ks.exists()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
}
