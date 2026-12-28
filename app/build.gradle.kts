plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
}

// Endereco do servidor VPS de noticias: -PKAIRO_NEWS_BASE_URL=https://... (vazio = desativado)
val newsBaseUrl: String = (project.findProperty("KAIRO_NEWS_BASE_URL") as String?)?.trim() ?: ""

// Chave de assinatura ESTAVEL, versionada em app/keystore/ (o mesmo certificado em todas as builds,
// por isso as atualizacoes instalam por cima sem perder dados).
// Opcional: variaveis KAIRO_KEYSTORE_PATH / KAIRO_KEYSTORE_PASSWORD / KAIRO_KEY_ALIAS / KAIRO_KEY_PASSWORD
// substituem a chave (ex.: uma chave privada guardada apenas em segredos do CI).
private val defaultKeyPassword = "kairo-android-2026"
private val keystorePath: File = System.getenv("KAIRO_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
    ?.let { File(it) } ?: file("keystore/kairo-release.p12")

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
        // Cada build do CI tem um numero superior ao anterior: o Android so aceita atualizar com versionCode maior.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "1.0"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        // Endereco do servidor VPS de noticias (vazio = desativado). Ver newsBaseUrl acima.
        buildConfigField("String", "NEWS_BASE_URL", "\"" + newsBaseUrl + "\"")
    }

    signingConfigs {
        create("kairo") {
            storeFile = keystorePath
            storeType = "pkcs12"
            storePassword = System.getenv("KAIRO_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() } ?: defaultKeyPassword
            keyAlias = System.getenv("KAIRO_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "kairo"
            keyPassword = System.getenv("KAIRO_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: defaultKeyPassword
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("kairo")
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
