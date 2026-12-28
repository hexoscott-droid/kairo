plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
}

// Endereco do servidor VPS de noticias: -PKAIRO_NEWS_BASE_URL=https://... (vazio = desativado)
val newsBaseUrl: String = (project.findProperty("KAIRO_NEWS_BASE_URL") as String?)?.trim() ?: ""

android {
    namespace = "com.kairo.android"
    compileSdk = 34

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "com.kairo.android"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        // Endereco do servidor VPS de noticias (vazio = desativado). Ver newsBaseUrl acima.
        buildConfigField("String", "NEWS_BASE_URL", "\"" + newsBaseUrl + "\"")
    }

    buildTypes {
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

chaquopy {
    defaultConfig {
        version = "3.11"
        buildPython("python3")
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("com.google.android.material:material:1.12.0")
}
