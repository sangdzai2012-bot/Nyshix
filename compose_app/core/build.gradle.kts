plugins {
    id("com.android.library")
}

android {
    namespace = "com.nyshix.app"

    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets {
        getByName("main") {
            jniLibs.directories.add("src/main/jniLibs")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.12.0")

    // Official Shizuku client API + the provider that receives the server Binder.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    // Shizuku-Next server compiled into this APK and started as the shell UID.
    implementation(files("libs/shizuku_server.jar"))
    implementation(files("libs/shizuku_starter.jar"))
    implementation(files("libs/shizuku_server-shared.jar"))
    implementation(files("libs/shizuku_rish.jar"))
    implementation(files("libs/shizuku_common.jar"))

    implementation("com.google.code.gson:gson:2.13.1")
    implementation("dev.rikka.rikkax.parcelablelist:parcelablelist:2.0.1")
    implementation("dev.rikka.hidden:compat:4.4.0")
    implementation("dev.rikka.tools.refine:runtime:4.4.0")

    // ADB TLS identity and SPAKE2 pairing.
    implementation("org.bouncycastle:bcpkix-jdk18on:1.77")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")

    testImplementation("junit:junit:4.13.2")
}
