plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.balni.translator.glasses"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.balni.translator.glasses"
        minSdk = 28
        targetSdk = 36
        versionCode = 20
        versionName = "1.8.7"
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
        checkReleaseBuilds = false
        abortOnError = false
    }

    buildTypes {
        release {
            // 개인 테스트 빌드 — 폰과 같은 debug 키로 서명한다.
            signingConfig = signingConfigs.getByName("debug")
            // v1.8.1 GLASSES-SIGNAL-NOISE-PARITY-01: Balni 내비(rokid-maps) 안경 앱과 동일하게 비축소 빌드
            //  (같은 debug 서명 키 유지 · R8 코드/리소스 축소 끔).
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")

    testImplementation("junit:junit:4.13.2")
}
