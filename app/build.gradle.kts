plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.niko.cabina"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.niko.cabina"
        minSdk = 26
        targetSdk = 34
        versionCode = 6
        versionName = "0.6"
        // solo processori dei telefoni reali (riduce molto la dimensione)
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // Firma fissa: il keystore viene creato da GitHub Actions e protetto dalla password
    // salvata nel segreto CABINA_KEY_PASSWORD. Senza segreto si usa la firma di debug.
    val ksPass = System.getenv("CABINA_KEY_PASSWORD")
    val ksFile = rootProject.file("keystore/cabina.p12")
    val fixedSigning = !ksPass.isNullOrEmpty() && ksFile.exists()
    signingConfigs {
        create("fissa") {
            if (fixedSigning) {
                storeFile = ksFile
                storePassword = ksPass
                keyAlias = "cabina"
                keyPassword = ksPass
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (fixedSigning) signingConfig = signingConfigs.getByName("fissa")
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.google.android.gms:play-services-nearby:19.3.0")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
}
