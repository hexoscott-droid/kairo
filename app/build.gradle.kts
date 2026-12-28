plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
}

val kairoApiUrl: String = (project.findProperty("KAIRO_API_URL") as String?) ?: ""

// Fixed signing key so every build (local or CI) has the same signature and
// installs over the previous APK. Override with Gradle properties if needed.
val kairoKeystoreFile: File = file(
    (project.findProperty("KAIRO_KEYSTORE_FILE") as String?)
        ?: rootProject.file("signing/kairo.keystore").absolutePath
)
val kairoKeystorePassword: String =
    (project.findProperty("KAIRO_KEYSTORE_PASSWORD") as String?) ?: "kairodebug"
val kairoKeyAlias: String = (project.findProperty("KAIRO_KEY_ALIAS") as String?) ?: "kairo"
val kairoKeyPassword: String =
    (project.findProperty("KAIRO_KEY_PASSWORD") as String?) ?: kairoKeystorePassword

// Every build gets a new version: minutes since epoch, monotonic and unique.
val kairoDefaultVersionCode: Int = (System.currentTimeMillis() / 60_000L).toInt()
val kairoVersionCode: Int =
    (project.findProperty("KAIRO_VERSION_CODE") as String?)?.toIntOrNull() ?: kairoDefaultVersionCode
val kairoVersionName: String =
    (project.findProperty("KAIRO_VERSION_NAME") as String?) ?: "1.0.$kairoVersionCode"

android {
    namespace = "com.kairo.android"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.kairo.android"
        minSdk = 24
        targetSdk = 34
        versionCode = kairoVersionCode
        versionName = kairoVersionName

        buildConfigField(
            "String",
            "KAIRO_API_URL",
            "\"${kairoApiUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        )

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("kairo") {
            storeFile = kairoKeystoreFile
            storePassword = kairoKeystorePassword
            keyAlias = kairoKeyAlias
            keyPassword = kairoKeyPassword
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("kairo")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("kairo")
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
        buildConfig = true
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

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
