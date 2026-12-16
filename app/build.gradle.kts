plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "be.entretienvoies.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "be.entretienvoies.app"
        minSdk = 29
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }

    // Clé fixe : chaque nouvelle version s'installe par-dessus l'ancienne sans perdre les données.
    signingConfigs {
        create("fixe") {
            storeFile = file("signing.jks")
            storePassword = "entretienvoies"
            keyAlias = "entretien"
            keyPassword = "entretienvoies"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixe")
        }
        debug {
            signingConfig = signingConfigs.getByName("fixe")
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
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    // Lecture des étiquettes dans le téléphone, sans réseau (modèle inclus dans l'app)
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
