import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.prothoughts.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.prothoughts.app"
        minSdk = 29
        targetSdk = 32
        // Bump both of these for every release. The build on main publishes
        // a GitHub release named v<versionName>, which the in-app updater reads.
        versionCode = 2
        versionName = "1.1.0"
        buildConfigField("String", "UPDATE_REPO", "\"luaslucas422-lab/Prothoughts\"")
    }

    signingConfigs {
        create("release") {
            // CI uses the PT_KEYSTORE_* secrets when they are set, otherwise the
            // shared key in ci/. Every release must be signed with the same key,
            // or Android refuses to install it as an update.
            storeFile = file(System.getenv("PT_KEYSTORE") ?: "${rootDir}/ci/release.keystore")
            storePassword = System.getenv("PT_KEYSTORE_PASSWORD") ?: "prothoughts"
            keyAlias = System.getenv("PT_KEY_ALIAS") ?: "prothoughts"
            keyPassword = System.getenv("PT_KEY_PASSWORD") ?: "prothoughts"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    // Wireless debugging pairing and TLS transport, so no PC is needed.
    implementation("com.github.MuntashirAkon:libadb-android:1.0.1")
    implementation("org.conscrypt:conscrypt-android:2.5.2")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}
