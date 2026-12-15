plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.nyshix.systemmanager.compose"

    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        // Same package as Shizuku: client apps then see their Shizuku dependency as
        // installed instead of showing "Shizuku is not installed". The Kotlin namespace
        // stays com.nyshix.*; only the installed package id changes.
        applicationId = "moe.shizuku.privileged.api"
        minSdk = 24
        targetSdk = 37
        versionCode = 4
        versionName = "1.1.2"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        create("release") {
            val keystore = file("../nyshix-release.jks")
            if (keystore.exists()) {
                storeFile = keystore
                storePassword = System.getenv("NYSHIX_KEYSTORE_PASSWORD")
                    ?: System.getenv("AETHER_KEYSTORE_PASSWORD")
                    ?: "aether123456"
                keyAlias = System.getenv("NYSHIX_KEY_ALIAS") ?: "aether"
                keyPassword = System.getenv("NYSHIX_KEY_PASSWORD")
                    ?: System.getenv("AETHER_KEY_PASSWORD")
                    ?: "aether123456"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            val rel = signingConfigs.getByName("release")
            signingConfig = if (rel.storeFile?.exists() == true) rel else signingConfigs.getByName("debug")
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation(project(":core"))

    // Shizuku client API, used by the permission prompt to answer the requesting app.
    implementation("dev.rikka.shizuku:api:13.1.5")

    implementation(platform("androidx.compose:compose-bom:2026.11.01"))

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.navigation:navigation-compose:2.10.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
