plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.fytcan.zalobt"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fytcan.zalobt"
        minSdk = 31          // Android 12: cần OnModeChangedListener, setCommunicationDevice
        targetSdk = 35
        // CI truyền -PciBuild=<số lần chạy> để versionCode luôn tăng (cài đè được).
        val ciBuild = (project.findProperty("ciBuild") as String?)?.toIntOrNull()
        versionCode = if (ciBuild != null) 1000 + ciBuild else 1
        versionName = "0.1.0" + (ciBuild?.let { "-b$it" } ?: "")
    }

    // Khóa debug cố định trong repo: bản build nào cũng cùng chữ ký, cài đè được.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("debug") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
}
