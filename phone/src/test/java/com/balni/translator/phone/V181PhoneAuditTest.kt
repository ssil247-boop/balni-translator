package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.1 (`versionCode 14`) 소스 계약 감사 —
 *  ① `v1.8.1-GEMINI-LIVE-SETUP-FIX-01` (setup 공식 스키마 · 실패 코드 표시)
 *  ② `v1.8.1-GLASSES-SIGNAL-NOISE-PARITY-01` (안경 4가지 내비 통일)
 *  ③ `v1.8.1-STOP-FLUSH-TTS-QUEUE-01` (정지·세대 변경 시 TTS·Live 오디오 큐 즉시 폐기 + TTL 폐기)
 */
class V181PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun glassesSrc(name: String): String = projectFile("glasses", "src/main/java/com/balni/translator/glasses", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    @Test fun `v1_8_1 완결성 - 버전 1_8_1 code 14 · 폰 R8 유지 · 안경 비축소 · 같은 debug 서명`() {
        val p = projectFile("phone", "build.gradle.kts").readText()
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(p.contains("versionCode = 20"))
        assertTrue(p.contains("versionName = \"1.8.7\""))
        assertTrue(g.contains("versionCode = 20"))
        assertTrue(g.contains("versionName = \"1.8.7\""))
        assertTrue("폰은 R8 축소 유지", p.contains("isMinifyEnabled = true") && p.contains("isShrinkResources = true"))
        assertTrue("안경은 내비와 동일 비축소", g.contains("isMinifyEnabled = false") && g.contains("isShrinkResources = false"))
        assertTrue(p.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue(g.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue("안경 minSdk 28", g.contains("minSdk = 28"))
        assertTrue("shared minSdk 28", projectFile("shared", "build.gradle.kts").readText().contains("minSdk = 28"))
    }

    @Test fun `v1_8_1 ① Gemini Live setup - 전사 설정 setup 최상위 · translationConfig · realtimeInputConfig 제거 · 실패 코드 안내`() {
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        // 순서: generationConfig 블록이 닫힌 뒤 전사 설정이 형제(sibling)로 온다
        val body = lp.substringAfter("fun buildSetupMessage(").substringBefore("fun languageName")
        val genIdx = body.indexOf("\\\"generationConfig\\\"")
        val inIdx = body.indexOf("\\\"inputAudioTranscription\\\":{}")
        val outIdx = body.indexOf("\\\"outputAudioTranscription\\\":{}")
        assertTrue("generationConfig 존재", genIdx >= 0)
        assertTrue("inputAudioTranscription 은 setup 최상위", inIdx >= 0)
        assertTrue("outputAudioTranscription 은 setup 최상위", outIdx >= 0)
        val genSeg = body.substring(genIdx, body.indexOf("\\\"echoTargetLanguage\\\""))
        assertFalse("전사 설정은 generationConfig 안에 없다", genSeg.contains("inputAudioTranscription") || genSeg.contains("outputAudioTranscription"))
        assertTrue("translationConfig 포함", body.contains("\\\"translationConfig\\\":{\\\"targetLanguageCode\\\":"))
        // v1.8.5 LIVE-TARGET-LANG-BY-TURN-01 계약 변경(의도적): echoTargetLanguage 하드코딩 true 제거 → 파라미터 기본 false
        assertFalse("echoTargetLanguage true 하드코딩 제거", body.contains("\\\"echoTargetLanguage\\\":true"))
        assertTrue("echoTargetLanguage 는 파라미터", body.contains("echoTargetLanguage: Boolean = LiveTurnPolicy.ECHO_TARGET_LANGUAGE"))
        assertTrue("echoTargetLanguage 를 값으로 넣는다", body.contains("\\\"echoTargetLanguage\\\":\").append(if (echoTargetLanguage)"))
        assertFalse("에이전트용 automaticActivityDetection 제거", body.contains("automaticActivityDetection"))
        assertFalse("realtimeInputConfig 제거", lp.substringAfter("fun buildSetupMessage(").substringBefore("fun languageName").contains("realtimeInputConfig"))
        assertTrue("BCP-47 대상 코드 정규화", lp.contains("fun targetLanguageCode(raw: String?): String"))
        // 실패 코드 안내
        assertTrue(lp.contains("fun failureCodeTag(code: Int): String"))
        assertTrue(lp.contains("fun fallbackNoticeForReason(reason: String): String"))
        assertTrue(lp.contains("종료 \$code"))
        assertTrue(lp.contains("Live \$code"))

        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue("CLOSE 프레임 종료 코드 파싱", client.contains("private fun closeCodeOf(payload: ByteArray): Int"))
        assertTrue(client.contains("val closeCode = closeCodeOf(frame.payload)"))
        assertTrue(client.contains("listener.onError(closeCode,"))
        assertTrue("업그레이드 실패 HTTP 코드 전달", client.contains("listener.onError(code,"))
    }

    @Test fun `v1_8_1 ③ 정지·세대 변경 TTS 즉시 폐기 - 에포크·tts stop·pendingTts·타임아웃·TTL`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("@Volatile private var ttsEpoch = 0"))
        assertTrue(svc.contains("fun flushTts(context: Context)"))
        assertTrue(svc.contains("fun flushTtsQueue()"))
        assertTrue(svc.contains("ttsEpoch += 1"))
        assertTrue(svc.contains("try { tts?.stop() } catch (_: Exception) {}"))
        assertTrue(svc.contains("pendingTts = null"))
        assertTrue(svc.contains("ttsTimeout?.let { mainHandler.removeCallbacks(it) }"))
        assertTrue(svc.contains("if (epoch != svc.ttsEpoch) return@post"))
        assertTrue(svc.contains("if (utteranceId != null && !TtsQueueTtlPolicy.isCurrentEpoch(utteranceId, ttsEpoch)) return"))
        assertTrue(svc.contains("val id = TtsQueueTtlPolicy.utteranceId(ttsEpoch, ttsCounter.incrementAndGet())"))
        assertTrue("TTL 초과 문장은 재생하지 않고 버린다", svc.contains("TtsQueueTtlPolicy.isStale(createdAtMs, System.currentTimeMillis())"))
        assertTrue(svc.contains("PendingTts(text, rate, lang, pitch, fallbackText, append, createdAtMs)"))
        assertTrue("서비스 종료(cleanupAudio)에서도 즉시 비움", svc.contains("private fun cleanupAudio() {\n        // v1.8.1 STOP-FLUSH-TTS-QUEUE-01"))
    }

    @Test fun `v1_8_1 ③ 정지·세션 종료 경로 전부 flushTts · Live 오디오 가드 · TTL drain · 종료 사유`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        // stopSession (정지)
        val stop = rt.substringAfter("fun stopSession()").substringBefore("private fun wipeRecentData")
        assertTrue("stopSession 에서 flushTts 호출", stop.contains("TranslatorService.flushTts(appContext)"))
        // 비정상 종료 경로
        assertTrue("abortSessionForPermission 에서 flushTts", rt.substringAfter("fun abortSessionForPermission").substringBefore("internal fun onServiceStartFailed").contains("TranslatorService.flushTts(appContext)"))
        assertTrue("onServiceStartFailed 에서 flushTts", rt.substringAfter("internal fun onServiceStartFailed").substringBefore("internal fun onServiceStopped()").contains("TranslatorService.flushTts(appContext)"))
        assertTrue("onServiceStopped 에서 flushTts", rt.substringAfter("internal fun onServiceStopped(serviceToken: Long)").take(2_000).contains("TranslatorService.flushTts(appContext)"))

        // Live 오디오 콜백은 세션·liveActive 확인 뒤에만 재생
        assertTrue(rt.contains("if (!liveActive || !sessionActive || pendingRequest) return"))
        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue("LiveAudioPlayer released 가드", client.contains("@Volatile private var released = false"))
        assertTrue(client.contains("fun flush()"))
        assertTrue(client.contains("if (released) return"))
        assertTrue("release 에서 버퍼 flush·트랙 해제", client.contains("fun release()") && client.contains("released = true") && client.contains("releaseTrackLocked()"))

        // TTL drain
        assertTrue(rt.contains("ttsHoldQueue.addAll(sentences, now)"))
        assertTrue(rt.contains("val toRead = ttsHoldQueue.drainAll(now)"))
        // 실패 사유·코드
        assertTrue(rt.contains("private var liveLastCloseReason: String = \"\""))
        assertTrue(rt.contains("LiveSessionPolicy.fallbackNoticeForReason(liveLastCloseReason)"))
        assertTrue(rt.contains("LiveSessionPolicy.fallbackNotice(code)"))
        assertTrue("정지 뒤 오류 콜백 무시", rt.contains("private fun onLiveError(code: Int, message: String) {\n        Log.w(TAG, \"Live 오류 code=\$code\")\n        if (!liveActive) return"))

        // 정책 파일
        val policy = sharedSrc("v181/V181Policy.kt")
        assertTrue(policy.contains("object TtsQueueTtlPolicy"))
        assertTrue(policy.contains("const val TTL_MS = 10_000L"))
        assertTrue(policy.contains("object LiveSetupSchemaPolicy"))
        assertTrue(policy.contains("object GlassesNaviParityPolicy"))
        assertTrue(policy.contains("const val NAVI_MIN_SDK = 28"))
        assertTrue(policy.contains("const val NAVI_GLASSES_MINIFY = false"))
        val v18 = sharedSrc("v18/V18Policy.kt")
        assertTrue("TtsSentenceQueue 가 생성 시각을 보관", v18.contains("private data class Item(val text: String, val createdAtMs: Long)"))
        assertTrue(v18.contains("fun drainAll(nowMs: Long = 0L): List<String>"))
    }

    @Test fun `v1_8_1 ② 안경 HudView super onDraw 순서 · shared 밝기 패스스루`() {
        val hv = glassesSrc("HudView.kt")
        val onDraw = hv.substringAfter("override fun onDraw(canvas: Canvas)").substringBefore("val frame = buildFrame")
        assertTrue(onDraw.indexOf("super.onDraw(canvas)") in 0 until onDraw.indexOf("canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)"))
        val bsp = sharedSrc("hud/BrightnessSyncPolicy.kt")
        assertTrue(bsp.contains("GlassesNaviParityPolicy.shouldApplyPresets(sleeping, lowBattery, outdoor)"))
        assertTrue(bsp.contains("applyPresets(base, ecoOn = false, sleeping = sleeping, lowBattery = lowBattery, outdoor = outdoor)"))
    }
}
