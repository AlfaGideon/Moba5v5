plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.moba5v5.coach"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.moba5v5.coach"
        minSdk = 26
        targetSdk = 34
        versionCode = 11
        versionName = "0.4.7"
        ndk {
            // Реальные телефоны — ARM. Ограничиваем ABI, чтобы native Tesseract не раздувал APK.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // ОДИН фиксированный release-ключ = одна подпись для всех APK, поэтому OTA-обновление
    // встаёт поверх прежней версии. В GitHub Secrets нужен только ОДИН секрет —
    // COACH_KEYSTORE_BASE64 (base64 хранилища .jks). Пароль и алиас фиксированы константами
    // ниже: секретность обеспечивает сам файл хранилища (он в секрете), а не пароль.
    // Хранилище создаётся ОДИН раз командой из README и больше никогда не перегенерируется.
    // Без секрета — fallback на debug (приложение собирается, но OTA между сборками не работает).
    signingConfigs {
        create("release") {
            // Все значения приходят из GitHub Secret (COACH_KEYSTORE_BASE64) через workflow.
            // В репозитории паролей нет.
            val ksPath = System.getenv("COACH_KEYSTORE_FILE")
            val ksPass = System.getenv("COACH_KEYSTORE_PASSWORD")
            if (!ksPath.isNullOrEmpty() && !ksPass.isNullOrEmpty() && file(ksPath).exists()) {
                storeFile = file(ksPath)
                storePassword = ksPass
                keyAlias = System.getenv("COACH_KEY_ALIAS")?.takeIf { it.isNotEmpty() } ?: "coach"
                keyPassword = ksPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val ksPath = System.getenv("COACH_KEYSTORE_FILE")
            signingConfig = if (!ksPath.isNullOrEmpty() && file(ksPath).exists())
                signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        // Release-сборка не должна падать из-за lint-vital (проверяем компиляцию, не стиль).
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    // Лёгкий набор: без AppCompat/Material — UI-kit на встроенной теме + свои drawable.
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // On-device OCR (bundled, офлайн): латиница — таймер/цифры и англ. UI (ML Kit, быстро).
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Перевод EN→RU на устройстве (модель ~30 МБ, скачивается один раз)
    implementation("com.google.mlkit:translate:17.0.3")
    // Русский/кириллица — Tesseract (tessdata rus/eng в assets). Native .so только под ARM.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.8.0")
}
