plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.balni.translator.glasses"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.balni.translator.glasses"
        minSdk = 29
        targetSdk = 36
        versionCode = 11
        versionName = "1.7.3"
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
            // v1.7.2-RELEASE-R8-SHRINK-OPT-01: R8 코드·리소스 축소 (안경 APK 7.95MB → 대폭 축소 목표 · SPP 펌업 전송 단축)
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

    testImplementation("junit:junit:4.13.2")
}
