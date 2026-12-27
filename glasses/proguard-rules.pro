# v1.7.2-RELEASE-R8-SHRINK-OPT-01 — 안경 앱 보수적 R8 keep 규칙

-keep class com.balni.translator.glasses.HudActivity { *; }
-keep class com.balni.translator.glasses.HudView { *; }
-keep class com.balni.translator.shared.** { *; }
-keep class com.balni.translator.glasses.** { *; }
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, Exceptions
-dontwarn kotlinx.**
-dontwarn org.jetbrains.annotations.**
