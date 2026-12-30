package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8 (`versionCode 13`) 소스 계약 감사 —
 *  Wave 2 16건 (`#4 · #9 · #10 · #13 · #14 · #15 · #16-orig · #17 · #18` + `S2-T01~T06` + `#16` 안경 배경 내비 1:1)
 *  + `v1.8-GEMINI-LIVE-TRANSLATE-WS-01` (Gemini Live WebSocket 동시통역 · 토글 · 자동 폴백).
 */
class V18PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun glassesSrc(name: String): String = projectFile("glasses", "src/main/java/com/balni/translator/glasses", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    @Test fun `v1_8 완결성 - 버전 1_8 code 13 · 폰·안경 동일 · R8 축소·같은 debug 서명 유지`() {
        val p = projectFile("phone", "build.gradle.kts").readText()
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(p.contains("versionCode = 17"))
        assertTrue(p.contains("versionName = \"1.8.4\""))
        assertTrue(g.contains("versionCode = 17"))
        assertTrue(g.contains("versionName = \"1.8.4\""))
        assertTrue(p.contains("isMinifyEnabled = true"))
        assertTrue(p.contains("isShrinkResources = true"))
        assertTrue(g.contains("isMinifyEnabled = false"))
        assertTrue(g.contains("isShrinkResources = false"))
        assertTrue(p.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue(g.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
    }

    @Test fun `v1_8 4_10 동시통역 - 짧은 슬라이딩 청커 · 무음 구간 dip 무시 · 문장 큐 QUEUE_ADD · 발화 중 TTS 보류`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("val chunkSpec = ListenRangePolicy.chunkSpec(listenLang)"))
        assertTrue(svc.contains("minChunkMs = chunkSpec.minChunkMs"))
        assertTrue(svc.contains("dipFramesMs = chunkSpec.dipFramesMs"))
        assertTrue(svc.contains("dipRatio = chunkSpec.dipRatio"))
        assertTrue(svc.contains("maxChunkMs = chunkSpec.maxChunkMs"))
        assertTrue(svc.contains("chunker.onFrame(rms, frameMs, vad.currentThreshold(), inSilence = vad.silenceMsNow > 0)"))
        assertTrue("문장 단위 QUEUE_ADD — append 파라미터", svc.contains("append: Boolean = false"))
        assertTrue(svc.contains("if (append) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH"))
        assertTrue("큐 소진 시에만 게이트 해제", svc.contains("if (TtsTimeoutPolicy.shouldEndGate(ttsPendingUtterances)) endTtsGate()"))
        assertTrue(svc.contains("private fun onTtsUtteranceDone(utteranceId: String?)"))

        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("private val ttsHoldQueue = TtsSentenceQueue()"))
        assertTrue(rt.contains("TtsSentencePolicy.takeCompleteSentences(ttsText, ttsReadCursor)"))
        assertTrue(rt.contains("append = !firstTts"))
        assertTrue("상대 발화 중 TTS 보류", rt.contains("if (deferReply) {"))
        assertTrue("Live 모드에서는 로컬 TTS 없음", rt.contains("if (prefs.ttsOn && !liveActive) {"))
        val policy = sharedSrc("v18/V18Policy.kt")
        assertTrue(policy.contains("object SimultaneousStreamPolicy"))
        assertTrue(policy.contains("const val SHORT_MIN_CHUNK_MS = 1_500"))
        assertTrue(policy.contains("const val SHORT_MAX_CHUNK_MS = 4_000"))
        assertTrue(policy.contains("const val LONG_MIN_CHUNK_MS = 8_500"))
        assertTrue(policy.contains("object TtsSentencePolicy"))
        assertTrue(policy.contains("class TtsSentenceQueue"))
        val stream = sharedSrc("audio/SpeechStreamPolicy.kt")
        assertTrue(stream.contains("inSilence: Boolean = false"))
    }

    @Test fun `v1_8 9 지연 - 타임아웃 3s_8s · 9초 예산 · 스트림 4xx 폴백 금지 · 큐 4 · 폰 streamingPreview`() {
        val gc = phoneSrc("GeminiClient.kt")
        assertTrue(gc.contains("const val CONNECT_TIMEOUT_MS = NetLatencyPolicy.CONNECT_TIMEOUT_MS"))
        assertTrue(gc.contains("const val READ_TIMEOUT_MS = NetLatencyPolicy.READ_TIMEOUT_MS"))
        assertTrue(gc.contains("if (!NetLatencyPolicy.shouldFallbackToNonStream(code)) {"))
        assertTrue(gc.contains("429 -> FallbackPolicy.KIND_RATE_LIMIT"))
        assertTrue(gc.contains("if (NetLatencyPolicy.overBudget(callStartedAt, System.currentTimeMillis())) {"))
        assertTrue(gc.contains("if (NetLatencyPolicy.overBudget(budgetStart, System.currentTimeMillis())) {"))
        assertTrue(gc.contains("val delay = NetLatencyPolicy.delayMs(attempt)"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("utteranceQueue = UtteranceQueue<QueuedUtterance>(NetLatencyPolicy.UTTERANCE_QUEUE_CAPACITY)"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue("폰 메인 카드에 streamingPreview 표시", main.contains("if (rt.pendingRequest && rt.streamingPreview.isNotBlank()) {"))
        assertTrue(main.contains("tvMainResult.text = rt.streamingPreview"))
        val policy = sharedSrc("v18/V18Policy.kt")
        assertTrue(policy.contains("const val TOTAL_BUDGET_MS = 9_000L"))
        assertTrue(policy.contains("const val UTTERANCE_QUEUE_CAPACITY = 4"))
        assertTrue(policy.contains("fun shouldFallbackToNonStream(httpCode: Int): Boolean = httpCode !in 400..499"))
    }

    @Test fun `v1_8 13_14_15_16orig_17_18 - 턴 되돌림 차단 · 부분 자막 페이지 · 장문 경고 · replay · gateUntilMs 정리 · 보류 답변힌트`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        // #13
        assertTrue(rt.contains("TurnOverrideGuardPolicy.shouldDropStaleUtterance(turn, turnMachine.turn, now - turnOverrideAtMs)"))
        assertTrue(rt.contains("turnOverrideAtMs = System.currentTimeMillis()"))
        // #14
        assertTrue(rt.contains("pendingPages = pages\n        pageIndex = 0\n        // v1.8 #16-orig"))
        // #15
        assertTrue(rt.contains("val longWarnPending = pendingLongWarn"))
        assertTrue(rt.contains("notice = if (longWarnPending) LongUtterancePolicy.WARN_TEXT else outcome.notice"))
        assertTrue(rt.contains("pendingLongWarn = true"))
        // #18
        assertTrue(rt.contains("private fun scheduleDeferredReplyFlush()"))
        assertTrue(rt.contains("DeferredReplyPolicy.shouldFlush("))
        assertTrue(rt.contains("main.postDelayed(task, DeferredReplyPolicy.FLUSH_MS)"))
        // #16-orig replay
        val gl = phoneSrc("GlassesLink.kt")
        assertTrue(gl.contains("ReplayPartialPolicy.isPartialSubtitle(json)"))
        assertTrue(gl.contains("if (!com.balni.translator.shared.v18.ReplayPartialPolicy.isPartialSubtitle(json)) replayJson = json"))
        // #17 gateUntilMs 정리
        val te = sharedSrc("turn/TurnAndEcho.kt")
        assertFalse("미사용 gateUntilMs 제거", te.contains("var gateUntilMs"))
        assertTrue(te.contains("v1.8 #17 v1.7.4-GATE-UNTIL-MS-CLEANUP-01"))
        val policy = sharedSrc("v18/V18Policy.kt")
        assertTrue(policy.contains("object TurnOverrideGuardPolicy"))
        assertTrue(policy.contains("object DeferredReplyPolicy"))
        assertTrue(policy.contains("object ReplayPartialPolicy"))
    }

    @Test fun `v1_8 S2-T01~T06 - 안경 직접 녹음 · 설정 변경 반영 · TTS 초기화 큐 · 타임아웃 60초 · BT 지연 · clear_reply`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        // S2-T01
        assertTrue(rt.contains("private fun rebuildGlassesPolicy()"))
        assertTrue(rt.contains("MicStopFragmentPolicy.shouldDropFragment(force, voicedMs, 150)"))
        assertTrue(rt.contains("|| (pendingRequest && turnMachine.state == TurnState.TRANSLATING))"))
        assertTrue(rt.contains("glassesArmedWhileTranslating"))
        assertTrue(rt.contains("glassesChunker.onFrame(rms, frameMs, glassesVad.currentThreshold(), inSilence = glassesVad.silenceMsNow > 0)"))
        // S2-T02
        assertTrue(rt.contains("fun onMicPolicyChanged()"))
        assertTrue(rt.contains("fun onListeningRangeChanged()"))
        assertTrue(rt.contains("TranslatorService.instance?.restartPhoneMicForPolicy()"))
        assertTrue(rt.contains("onMicPolicyChanged()\n        updateGlassesMicRequest()"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("fun restartPhoneMicForPolicy()"))
        assertTrue(svc.contains("return MicLoopResult.RESTART_POLICY"))
        assertTrue(svc.contains("if (result == MicLoopResult.RESTART_POLICY) {"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("TranslatorRuntime.onListeningRangeChanged()"))
        // S2-T03
        assertTrue(svc.contains("private var pendingTts: PendingTts? = null"))
        assertTrue(svc.contains("pendingTts = PendingTts(text, rate, lang, pitch, fallbackText, append, createdAtMs)"))
        // v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 에포크 검사 뒤 createdAtMs 를 넘겨 재생한다(의도적 계약 변경)
        assertTrue(svc.contains("if (epoch == ttsEpoch) doTts(p.text, p.rate, p.lang, p.pitch, p.fallbackText, p.append, createdAtMs = p.createdAtMs)"))
        // S2-T04
        assertTrue(svc.contains("mainHandler.postDelayed(timeout, TtsTimeoutPolicy.timeoutMs(say.length, rate))"))
        // S2-T05
        assertTrue(svc.contains("rt.echoGuard.onTtsEnd(System.currentTimeMillis(), hasBluetoothAudioOutput())"))
        val te = sharedSrc("turn/TurnAndEcho.kt")
        assertTrue(te.contains("fun onTtsEnd(nowMs: Long, btOutput: Boolean = false)"))
        assertTrue(te.contains("const val BT_COOLDOWN_EXTRA_MS = 250L"))
        // S2-T06
        val ha = glassesSrc("HudActivity.kt")
        assertTrue(ha.contains("if (message != null) handler.removeCallbacks(clearSubtitleRunnable)"))
        val policy = sharedSrc("v18/V18Policy.kt")
        assertTrue(policy.contains("object MicStopFragmentPolicy"))
        assertTrue(policy.contains("object TtsTimeoutPolicy"))
        assertTrue(policy.contains("const val MAX_MS = 60_000L"))
    }

    @Test fun `v1_8 Gemini Live - WebSocket 클라이언트 · 16kHz 입력 24kHz 출력 · 60분 · goAway · 120초 · 토글 · 자동 폴백 · 고지`() {
        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue(client.contains("class GeminiLiveClient("))
        assertTrue(client.contains("LiveEndpointPolicy.buildUpgradeRequest(apiKey, wsKeyB64)"))
        assertTrue(client.contains("LiveProtocol.buildSetupMessage(targetLang, sourceLang)"))
        assertTrue(client.contains("LiveProtocol.buildResumeSetupMessage(targetLang, handle, sourceLang)"))
        assertTrue(client.contains("LiveProtocol.buildAudioMessage(Base64.encodeToString(f, Base64.NO_WRAP))"))
        assertTrue(client.contains("WebSocketFrameCodec.readServerFrame(input)"))
        assertTrue(client.contains("WebSocketFrameCodec.encodeClientFrame(opcode, payload, mask)"))
        assertTrue(client.contains("class LiveAudioPlayer {"))
        assertTrue(client.contains("AudioAttributes.USAGE_MEDIA"))

        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue(lp.contains("object LiveEndpointPolicy"))
        assertTrue(lp.contains("const val MODEL = \"gemini-4-live-translate\""))
        assertTrue(lp.contains("BidiGenerateContent"))
        assertTrue(lp.contains("const val INPUT_MIME = \"audio/pcm;rate=16000\""))
        assertTrue(lp.contains("const val OUTPUT_MIME = \"audio/pcm;rate=24000\""))
        assertTrue(lp.contains("const val MAX_SESSION_MS = 60 * 60_000L"))
        assertTrue(lp.contains("const val IDLE_TIMEOUT_MS = 120_000L"))
        assertTrue(lp.contains("API_KEY_HEADER = \"x-goog-api-key\""))
        assertTrue(lp.contains("object WebSocketFrameCodec"))
        assertTrue(lp.contains("const val PRIVACY_NOTICE ="))
        assertTrue(lp.contains("Google 제품 개선에 활용될 수 있어요"))
        assertTrue(lp.contains("object LiveSessionPolicy"))

        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("var liveActive: Boolean = false"))
        assertTrue(rt.contains("fun setLiveTranslate(on: Boolean)"))
        assertTrue(rt.contains("fun startLiveTranslator()"))
        assertTrue(rt.contains("fun stopLiveTranslator()"))
        assertTrue(rt.contains("private fun fallbackFromLive(message: String, blockMs: Long)"))
        assertTrue(rt.contains("if (prefs.liveTranslateOn) startLiveTranslator() else stopLiveTranslator()"))
        assertTrue(rt.contains("private val liveWatch = object : Runnable {"))
        assertTrue(rt.contains("LiveSessionPolicy.shouldRenewOnGoAway(timeLeftMs)"))
        assertTrue(rt.contains("LiveSessionPolicy.shouldFallbackOnError(code)"))
        assertTrue(rt.contains("LiveSessionPolicy.isIdle(now - liveLastActivityAtMs)"))
        assertTrue(rt.contains("internal fun feedLiveAudio(pcm: ByteArray"))
        assertTrue(rt.contains("stopLiveTranslator()"))
        assertTrue("Live 중 로컬 발화 번역 차단", rt.contains("if (liveActive) return"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("rt.feedLiveAudio(gained, 0, gained.size)"))
        assertTrue(rt.contains("feedLiveAudio(pcm, 0, pcm.size)"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("const val DEFAULT_LIVE_TRANSLATE_ON = true"))
        assertTrue(prefs.contains("var liveTranslateOn: Boolean"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("swLiveTranslate = newSwitch("))
        assertTrue(settings.contains("TranslatorRuntime.setLiveTranslate(checked)"))
        assertTrue(settings.contains("LiveSessionPolicy.PRIVACY_NOTICE"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("rt.liveActive && rt.liveStatus.isNotBlank()"))
        // 키 하드코딩 금지
        assertFalse(client.contains("AIza"))
        assertFalse(rt.contains("AIza"))
    }
}
