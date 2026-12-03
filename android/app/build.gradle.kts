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
        versionCode = 3
        versionName = "0.3.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    // Лёгкий набор: без AppCompat/Material — UI-kit на встроенной теме + свои drawable.
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // On-device OCR (bundled, офлайн): латиница — таймер/цифры и англ. UI.
    // Русский UI распознаётся не текстом, а иконками (IconMatcher) — языконезависимо.
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
