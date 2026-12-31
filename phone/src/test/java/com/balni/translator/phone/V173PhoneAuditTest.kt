package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.7.3 (`versionCode 11`) — 3건(P0 HUD 순수 검정 원복 · P1 연속 발화 중 답변힌트 지연 · P0 VAD 노이즈플로어/태블릿 스피커) 소스 계약 감사.
 */
class V173PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun glassesSrc(name: String): String = projectFile("glasses", "src/main/java/com/balni/translator/glasses", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    @Test fun `v1_7_3 완결성 - 버전 1_7_3 code 11 · 폰·안경 동일 · R8 축소·같은 debug 서명 유지`() {
        val p = projectFile("phone", "build.gradle.kts").readText()
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(p.contains("versionCode = 19"))
        assertTrue(p.contains("versionName = \"1.8.6\""))
        assertTrue(g.contains("versionCode = 19"))
        assertTrue(g.contains("versionName = \"1.8.6\""))
        assertTrue(p.contains("isMinifyEnabled = true"))
        assertTrue(p.contains("isShrinkResources = true"))
        assertTrue(g.contains("isMinifyEnabled = false"))
        assertTrue(g.contains("isShrinkResources = false"))
        assertTrue(p.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue(g.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        val rules = projectFile("phone", "proguard-rules.pro").readText()
        assertTrue(rules.contains("com.balni.translator.phone.TranslatorFeedbackUploadWorker"))
        assertTrue(rules.contains("-keep class com.balni.translator.shared.** { *; }"))
        assertTrue(projectFile("glasses", "proguard-rules.pro").exists())
    }

    @Test fun `v1_7_3 P0 HUD 순수 검정 - HudView bgPaint drawRect 첫 줄 · 테마·레이아웃 리터럴 #000000`() {
        val hv = glassesSrc("HudView.kt")
        val drawIdx = hv.indexOf("canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)")
        assertTrue(drawIdx > 0)
        assertTrue(hv.indexOf("val frame = buildFrame(width, height)", drawIdx) > drawIdx)
        assertTrue(hv.contains("private val bgPaint = Paint().apply {"))
        assertFalse(hv.contains("setBackgroundColor(Color.TRANSPARENT)"))
        val theme = projectFile("glasses", "src/main/res/values/themes.xml").readText()
        assertTrue(theme.contains("<item name=\"android:windowBackground\">#000000</item>"))
        assertTrue(theme.contains("<item name=\"android:colorBackground\">#000000</item>"))
        // v1.8 #16: 내비 Theme.RokidGlasses 와 1:1 — windowIsTranslucent 항목 없음 · Fullscreen 스타일 추가
        assertTrue(theme.contains("<item name=\"android:windowFullscreen\">true</item>"))
        assertTrue(theme.contains("Theme.BalniTranslatorGlasses.Fullscreen"))
        val layout = projectFile("glasses", "src/main/res/layout/activity_hud.xml").readText()
        assertTrue(layout.contains("android:background=\"#000000\""))
        assertFalse(layout.contains("@android:color/transparent"))
        val engine = sharedSrc("hud/HudLayoutEngine.kt")
        assertTrue(engine.contains("val background: Int = 0xFF000000.toInt()"))
        // EcoModePolicy 밝기 값은 그대로(0.5f/1.0f/0.02f) — 바탕색·레이어를 바꾸지 않는다
        val eco = sharedSrc("hud/EcoModePolicy.kt")
        assertTrue(eco.contains("BRIGHTNESS_ECO = 0.5f"))
        assertTrue(eco.contains("BRIGHTNESS_OUTDOOR = 1.0f"))
        assertTrue(eco.contains("BRIGHTNESS_SLEEP = 0.02f"))
        val hudActivity = glassesSrc("HudActivity.kt")
        // v1.8 #16: 내비와 1:1 — 창·데코 배경 직접 지정 제거 · BrightnessSyncPolicy 연동
        assertFalse(hudActivity.contains("window.setBackgroundDrawable(ColorDrawable(Color.BLACK))"))
        assertFalse(hudActivity.contains("window.decorView.setBackgroundColor(Color.BLACK)"))
        assertTrue(hudActivity.contains("BrightnessSyncPolicy.target("))
        assertFalse(hudActivity.contains("Color.TRANSPARENT"))
    }

    @Test fun `v1_7_3 P1 연속 발화 중 답변힌트 지연 - 중간 조각·대기열·발화 중 억제 · LISTEN_OTHER 유지`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("import com.balni.translator.shared.v173.ReplyHintDeferPolicy"))
        assertTrue(rt.contains("private var pendingPartIntermediate: Boolean = false"))
        assertTrue(rt.contains("private var deferredReplyMessage: ReplyMessage? = null"))
        assertTrue(rt.contains("finalPart: Boolean = true"))
        assertTrue(rt.contains("onUtterance(turn, pcm, sampleRate, part, finalPart = false)"))
        assertTrue(rt.contains("pendingPartIntermediate = !finalPart"))
        assertTrue(rt.contains("internal fun onMicSpeechActivity(speaking: Boolean)"))
        assertTrue(rt.contains("private fun otherSpeakingNow(): Boolean = otherMicSpeaking || glassesVad.speaking"))
        assertTrue(rt.contains("partIntermediate = pendingPartIntermediate,"))
        assertTrue(rt.contains("queuePending = !utteranceQueue.isEmpty,"))
        assertTrue(rt.contains("otherSpeaking = otherSpeakingNow()"))
        assertTrue(rt.contains("ReplyHintDeferPolicy.shouldDefer("))
        assertTrue(rt.contains("ReplyHintDeferPolicy.decide("))
        assertTrue(rt.contains("ReplyHintDeferPolicy.Action.HOLD"))
        assertTrue(rt.contains("ReplyHintDeferPolicy.Action.SHOW_DEFERRED"))
        assertTrue(rt.contains("else if (deferReply) {"))
        assertTrue(rt.contains("turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)\n        } else {"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("rt.onMicSpeechActivity(vad.speaking)"))
        assertTrue(svc.contains("rt.onMicSpeechActivity(false)"))
        val policy = sharedSrc("v173/V173Policy.kt")
        assertTrue(policy.contains("object ReplyHintDeferPolicy"))
        assertTrue(policy.contains("fun shouldDefer(partIntermediate: Boolean, queuePending: Boolean, otherSpeaking: Boolean): Boolean"))
        assertTrue(policy.contains("fun decide(hasCurrentOptions: Boolean, defer: Boolean, hasDeferred: Boolean): Action"))
        assertTrue(policy.contains("object HudPureBlackPolicy"))
        assertTrue(policy.contains("const val PURE_BLACK_ARGB: Int = 0xFF000000.toInt()"))
    }

    @Test fun `v1_7_3 P0 VAD 노이즈플로어 상한 · 중간 볼륨 학습 차단 · 무음 하향 복구`() {
        val pcm = sharedSrc("audio/PcmAudio.kt")
        assertTrue(pcm.contains("const val DEFAULT_MAX_NOISE_FLOOR = 220.0"))
        assertTrue(pcm.contains("const val DEFAULT_MAX_THRESHOLD_RMS = 380.0"))
        assertTrue(pcm.contains("val maxNoiseFloor: Double = DEFAULT_MAX_NOISE_FLOOR"))
        assertTrue(pcm.contains("val maxThresholdRms: Double = DEFAULT_MAX_THRESHOLD_RMS"))
        assertTrue(pcm.contains("minOf(minOf(noiseFloor, maxNoiseFloor) * noiseMultiplier, maxThresholdRms)"))
        assertTrue(pcm.contains("if (rms > noiseFloor && rms > maxNoiseFloor) return"))
        assertTrue(pcm.contains("if (isStationary && rms <= maxNoiseFloor) {"))
        assertTrue(pcm.contains("private fun decayNoiseQuickly(rms: Double)"))
        assertTrue(pcm.contains("if (rms < noiseFloor * 0.5) decayNoiseQuickly(rms)"))
        assertTrue(pcm.contains("val thresholdCapped: Boolean"))
        assertTrue(pcm.contains("val noiseFloorCapped: Boolean"))
    }

    @Test fun `v1_7_3 P0 MIC 폴백 보강 · WIDE MIC 우선 · 음량 막대 noiseFloor·상한 표시`() {
        val policy = sharedSrc("v172/V172Policy.kt")
        assertTrue(policy.contains("const val WEAK_GAIN_WINDOW_MS = 4_000"))
        assertTrue(policy.contains("const val WEAK_GAIN_RMS = 150.0"))
        assertTrue(policy.contains("fun sourcesFor(mode: MicSourceMode, hfp: Boolean = false, wide: Boolean = false): List<Int>"))
        assertTrue(policy.contains("MicSourceMode.AUTO -> if (wide) listOf(SRC_MIC, SRC_VOICE_RECOGNITION) else listOf(SRC_VOICE_RECOGNITION, SRC_MIC)"))
        assertTrue(policy.contains("return elapsedMs >= WEAK_GAIN_WINDOW_MS && maxRmsSoFar < WEAK_GAIN_RMS"))
        assertTrue(policy.contains("const val NOISE_CEILING = 220.0"))
        assertTrue(policy.contains("const val THRESHOLD_CEILING = 380.0"))
        assertTrue(policy.contains("fun noiseStatus("))
        assertTrue(policy.contains("소음 \${nf}/\${cap}"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("val wideRange = ListenRangePolicy.normalize(rt.prefs.listeningRange) == ListenRangePolicy.WIDE"))
        assertTrue(svc.contains("MicSourcePolicy.sourcesFor(sourceMode, hfp = path == MicPath.HFP, wide = wideRange)"))
        assertTrue(svc.contains("MicSourcePolicy.shouldFallbackToMic(sourceMode, source, elapsedMs, maxRmsSoFar, hfp = path == MicPath.HFP, wide = wideRange)"))
        assertTrue(svc.contains("vad.noiseFloor, vad.maxNoiseFloor, vad.thresholdCapped"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("micNoiseFloor"))
        assertTrue(rt.contains("micThresholdCapped"))
        assertTrue(rt.contains("if (micNoiseMax > 0.0) micNoiseFloor else null"))
        assertTrue(rt.contains("glassesVad.noiseFloor, glassesVad.maxNoiseFloor, glassesVad.thresholdCapped"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("tvMicMeter.text = rt.micMeterLine()"))
    }
}
