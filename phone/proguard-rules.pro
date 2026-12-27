# v1.7.2-RELEASE-R8-SHRINK-OPT-01 — 보수적 R8 keep 규칙 (Gson·반사·WorkManager·ML Kit 직렬화 크래시 방지)

# 앱 진입점·컴포넌트(Manifest 참조) 보존
-keep class com.balni.translator.phone.TranslatorApplication { *; }
-keep class com.balni.translator.phone.MainActivity { *; }
-keep class com.balni.translator.phone.SettingsActivity { *; }
-keep class com.balni.translator.phone.TranslatorService { *; }
-keep class com.balni.translator.phone.GlassesLinkService { *; }
-keep class com.balni.translator.phone.TranslatorFeedbackUploadWorker { *; }

# 데이터 클래스·직렬화(문자열 키 JSON) 보존
-keep class com.balni.translator.shared.** { *; }
-keep class com.balni.translator.phone.** { *; }

# WorkManager (리플렉션으로 Worker 생성)
-keep class * extends androidx.work.ListenableWorker { *; }
-keepclassmembers class * extends androidx.work.ListenableWorker { <init>(...); }

# Kotlin 메타데이터·코루틴/래퍼
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, Exceptions
-dontwarn kotlinx.**
-dontwarn org.jetbrains.annotations.**

# ML Kit 번역(선택적 네이티브 클래스 경고 무시)
-dontwarn com.google.mlkit.**
-keep class com.google.mlkit.** { *; }

# AndroidX Security Crypto
-dontwarn androidx.security.crypto.**
