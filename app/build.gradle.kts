plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.miku.assistant"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.miku.assistant"
        minSdk = 26
        targetSdk = 34
        // versionCode растёт с каждой сборкой на GitHub, чтобы APK ставился ПОВЕРХ старого (данные сохраняются)
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1) + 100
        versionName = "36." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }

    // Постоянная подпись: без неё каждая сборка на GitHub подписывается случайным ключом,
    // и Android отказывается обновлять приложение поверх старого («приложение не установлено»).
    signingConfigs {
        getByName("debug") {
            storeFile = file("miku.jks"); storePassword = "mikumiku"; keyAlias = "miku"; keyPassword = "mikumiku"
        }
        create("release") {
            storeFile = file("miku.jks"); storePassword = "mikumiku"; keyAlias = "miku"; keyPassword = "mikumiku"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true               // libstockfish.so должен лежать на диске, чтобы его можно было запустить
            keepDebugSymbols += "**/libstockfish.so" // не «стрипать» исполняемый файл движка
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
}
