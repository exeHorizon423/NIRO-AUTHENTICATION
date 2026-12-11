plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Signing information is only ever read from environment variables, which the
// GitHub Actions workflow fills in from repository Secrets. Nothing secret is
// stored in this repository.
val releaseKeystorePath: String? = System.getenv("NIRO_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val hasReleaseKey: Boolean = releaseKeystorePath != null && file(releaseKeystorePath).exists()

android {
    namespace = "com.niro.authentication"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.niro.authentication"
        minSdk = 26
        targetSdk = 35
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("VERSION_NAME") ?: "2.5.0"
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("niroRelease") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = System.getenv("NIRO_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("NIRO_KEY_ALIAS")
                keyPassword = System.getenv("NIRO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Without the persistent key (secrets not configured yet) fall back to the
            // local debug key so the APK is still installable for testing.
            signingConfig = if (hasReleaseKey) {
                signingConfigs.getByName("niroRelease")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    // A single universal APK (no per-ABI splits).

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/versions/**"
            excludes += "/META-INF/*.SF"
            excludes += "/META-INF/*.DSA"
            excludes += "/META-INF/*.RSA"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    // Camera preview + frame analysis for "Scan QR"
    val cameraX = "1.4.1"
    implementation("androidx.camera:camera-core:$cameraX")
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")

    // Pure-Java QR decoder and encoder, works fully offline
    implementation("com.google.zxing:core:3.5.3")

    // Argon2id (PIN and backups) and scrypt (reading password-protected Aegis exports)
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
