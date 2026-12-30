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
        versionCode = 17
        versionName = "1.8.4"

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

    lint {
        // v1.7.2-RELEASE-R8-SHRINK-OPT-01: 릴리스 빌드 메모리 절감 — lintVitalAnalyzeRelease 생략
        checkReleaseBuilds = false
        abortOnError = false
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // 개인 테스트 빌드 — 기존 Balni 앱과 같은 debug 키로 서명한다.
            signingConfig = signingConfigs.getByName("debug")
            // v1.7.2-RELEASE-R8-SHRINK-OPT-01: R8 코드 축소·리소스 축소 (debuggable 해제 · 보수적 keep 규칙)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
    // v1.6-FEEDBACK-EXIT-UPLOAD-01: 앱 종료 시 음성제보 자동 업로드(지수 백오프 재시도)
    implementation("androidx.work:work-runtime-ktx:2.10.5")

    testImplementation("junit:junit:4.13.2")
}
