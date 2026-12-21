plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.balni.translator.phone"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.balni.translator.phone"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"

        // ML Kit 번역 네이티브 라이브러리가 ABI 4종을 모두 담아 APK 가 커진다 — 폰(arm64-v8a)만 담는다
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // 개인 테스트 빌드 — 기존 Balni 앱과 같은 debug 키로 서명한다.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    // API 키 암호화 저장 (EncryptedSharedPreferences, AES256_GCM)
    implementation("androidx.security:security-crypto:1.1.0")
    // 2차 오프라인 번역 폴백 — Google ML Kit Translation (온디바이스 · 모델 ~30MB/언어)
    implementation("com.google.mlkit:translate:17.0.3")

    testImplementation("junit:junit:4.13.2")
}
