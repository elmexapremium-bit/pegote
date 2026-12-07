plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// CI pasa el número de compilación; en local se usa 1.
val buildNumber = (System.getenv("BUILD_NUMBER") ?: "1").toInt()

// Repositorio público donde se publican las versiones (para auto-actualizarse).
val updateRepo = System.getenv("UPDATE_REPO") ?: "elmexapremium-bit/pegote"

android {
    namespace = "com.pegote.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pegote.app"
        minSdk = 28
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
        // WhatsApp lee los packs a través de este proveedor.
        val authority = "com.pegote.app.stickercontentprovider"
        manifestPlaceholders["stickerAuthority"] = authority
        buildConfigField("String", "STICKER_AUTHORITY", "\"$authority\"")
        // La IA (MediaPipe) trae librerías nativas: solo las de móviles ARM.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // La clave de firma llega por secretos de GitHub (nunca se guarda en el repo).
    val keystorePath = System.getenv("KEYSTORE_PATH")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystorePath != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Los stickers WebP no deben recomprimirse.
    androidResources {
        noCompress += listOf("webp", "tflite")
    }
}

// Sin anuncios, sin Firebase, sin Play Services, sin rastreadores: solo AndroidX.
dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Recorte con IA en el propio móvil (sin conexión ni cuentas). Los modelos se descargan al compilar.
    implementation("com.google.mediapipe:tasks-vision:0.10.21")
}
