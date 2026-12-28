package com.balni.translator.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.7.2 (`versionCode 10`) — P0 53~56 · 전 세계 점검 P1~P3 소스 계약 감사.
 */
class V172PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun glassesSrc(name: String): String = projectFile("glasses", "src/main/java/com/balni/translator/glasses", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    @Test fun `v1_7_2 완결성 - 버전 1_7_2 code 10 · 폰·안경 동일 · R8 축소 · 같은 debug 서명 유지`() {
        val p = projectFile("phone", "build.gradle.kts").readText()
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(p.contains("versionCode = 11"))
        assertTrue(p.contains("versionName = \"1.7.3\""))
        assertTrue(g.contains("versionCode = 11"))
        assertTrue(g.contains("versionName = \"1.7.3\""))
        // v1.7.2-RELEASE-R8-SHRINK-OPT-01
        assertTrue(p.contains("isMinifyEnabled = true"))
        assertTrue(p.contains("isShrinkResources = true"))
        assertTrue(p.contains("proguard-rules.pro"))
        assertTrue(g.contains("isMinifyEnabled = true"))
        assertTrue(g.contains("isShrinkResources = true"))
        // 같은 debug 서명(덮어쓰기 설치)
        assertTrue(p.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue(g.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        // 보수적 keep 규칙
        val rules = projectFile("phone", "proguard-rules.pro").readText()
        assertTrue(rules.contains("com.balni.translator.phone.TranslatorFeedbackUploadWorker"))
        assertTrue(rules.contains("-keep class com.balni.translator.shared.** { *; }"))
        assertTrue(projectFile("glasses", "proguard-rules.pro").exists())
    }

    @Test fun `v1_7_2 P0 - 연속 음성 VAD 재설계 · 적응형 문턱 상한 · 언어별 VAD 청커`() {
        val pcm = sharedSrc("audio/PcmAudio.kt")
        assertTrue(pcm.contains("maxNoiseFloor"))
        assertTrue(pcm.contains("stationaryDevRatio"))
        assertTrue(pcm.contains("warmupFrames"))
        assertTrue(pcm.contains("fun currentThreshold(): Double"))
        val lrp = sharedSrc("audio/ListenRangePolicy.kt")
        assertTrue(lrp.contains("LONG_CLAUSE_SILENCE_MS = 1_100"))
        assertTrue(lrp.contains("fun vadParams(key: String?, lang: String? = null): VadParams"))
        assertTrue(lrp.contains("fun chunkParams(lang: String?): Pair<Int, Int>"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("ListenRangePolicy.vadParams(rt.prefs.listeningRange, listenLang)"))
        assertTrue(svc.contains("UtteranceChunker(minChunkMs = chunkMin, maxChunkMs = chunkMax)"))
        // 반복 청커가 아니라 언어별 파라미터로 매 발화 새로 만든다
        assertFalse(svc.contains("private val chunker = UtteranceChunker("))
        val sp = sharedSrc("audio/SpeechStreamPolicy.kt")
        assertTrue(sp.contains("sentenceEndWindowMs"))
        assertTrue(sp.contains("sentenceEndDipMs"))
    }

    @Test fun `v1_7_2 P0 - 마이크 소스 자동 폴백 · 실시간 음량 막대·문턱·수집 상태 · 비차단 정지`() {
        val svc = phoneSrc("TranslatorService.kt")
        // v1.7.3: WIDE 모드 MIC 우선·약한 이득 폴백 인자(wide) 추가로 호출부가 확장됨
        assertTrue(svc.contains("MicSourcePolicy.sourcesFor(sourceMode, hfp = path == MicPath.HFP, wide = wideRange)"))
        assertTrue(svc.contains("MicSourcePolicy.shouldFallbackToMic(sourceMode, source, elapsedMs, maxRmsSoFar, hfp = path == MicPath.HFP, wide = wideRange)"))
        assertTrue(svc.contains("rt.updateMicMeter(\n                rms, th, state, MicSourcePolicy.sourceLabel(activeMicSource),\n                vad.noiseFloor, vad.maxNoiseFloor, vad.thresholdCapped\n            )"))
        assertTrue(svc.contains("MicMeterPolicy.captureState("))
        // v1.7.2-SUSPEND-MIC-NONBLOCK-01: join(500) 제거 · 세대 토큰
        assertFalse(svc.contains("?.join("))
        assertTrue(svc.contains("micGeneration.incrementAndGet()"))
        assertTrue(svc.contains("gen == micGeneration.get()"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("internal fun updateMicMeter("))
        assertTrue(rt.contains("micNoiseFloor") && rt.contains("micThresholdCapped"))
        assertTrue(rt.contains("fun micMeterLine(): String"))
        assertTrue(rt.contains("MicMeterPolicy.line(\n            micRms,"))
        assertTrue(rt.contains("MicMeterPolicy.captureState("))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("tvMicMeter"))
        assertTrue(main.contains("rt.micMeterLine()"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("micSourceButtons"))
        assertTrue(settings.contains("prefs.micSourceMode = mode"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("var micSourceMode"))
        assertTrue(prefs.contains("var speakerGender"))
    }

    @Test fun `v1_7_2 P0 - 안경 SPP seq 갭 재동기화 · 주변 전체(WIDE) 상대 듣기 유지`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("GlassesSeqTracker()"))
        assertTrue(rt.contains("glassesSeq.accept(chunk.seq)"))
        assertTrue(rt.contains("GlassesSeqTracker.Decision.RESYNC"))
        assertTrue(rt.contains("glassesSeq.reset()"))
        // P0-56
        assertTrue(rt.contains("if (AmbientTurnPolicy.keepListeningOther(prefs.listeningRange)) {"))
        assertTrue(rt.contains("if (AmbientTurnPolicy.autoContinueToMe(prefs.listeningRange)) {"))
        assertTrue(rt.contains("AmbientTurnPolicy.keepListeningOther(prefs.listeningRange))"))
        val policy = sharedSrc("v172/V172Policy.kt")
        assertTrue(policy.contains("object AmbientTurnPolicy"))
        assertTrue(policy.contains("fun autoContinueToMe(mode: String?): Boolean = !keepListeningOther(mode)"))
    }

    @Test fun `v1_7_2 - 번역 중 캡처 유지 · APK 전송 실패 확인 · 짧은 통화 자동 OFF · 비정상 종료 초기화`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("MicCapturePolicy.shouldArm(translatingMic, vad.speaking, out != null)"))
        assertTrue(svc.contains("MicCapturePolicy.shouldKeep(captureArmedWhileTranslating, vad.speaking, out != null)"))
        assertTrue(svc.contains("if (link.broadcast(TranslatorCodec.encodeApkChunk(i, b64)) <= 0)"))
        assertTrue(svc.contains("val maxTotalMs = 90_000L"))
        assertTrue(svc.contains("rt.onCallEndedAutoOff()"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("fun onCallEndedAutoOff()"))
        assertTrue(rt.contains("v1.7.2-ABNORMAL-STOP-WIPE-01"))
        assertTrue(rt.contains("wipeRecentData()"))
    }

    @Test fun `v1_7_2 - WAV 백그라운드 인코딩 · 캡티브 포털 복원 · 차단망 학습 · 화자 성별 전달 · 자동감지 오프라인 폴백`() {
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("NET_CAPABILITY_CAPTIVE_PORTAL"))
        assertTrue(repo.contains("BlockedNetPolicy.attemptsFor("))
        assertTrue(repo.contains("BlockedNetPolicy.recordFailure("))
        assertTrue(repo.contains("BlockedNetPolicy.autoLangFirstOfflineTurn("))
        assertTrue(repo.contains("val audioWav = audioPcm?.let { Base64.encodeToString(PcmAudio.wav(it), Base64.NO_WRAP) }"))
        assertTrue(repo.contains("speakerGender = prefs.speakerGender"))
        val proto0 = sharedSrc("engine/GeminiProtocol.kt")
        assertTrue(proto0.contains("val speakerGender: String = \"auto\""))
        val proto = sharedSrc("engine/GeminiProtocol.kt")
        assertTrue(proto.contains("val speakerGender: String = \"auto\""))
        assertTrue(proto.contains("fun genderRegionalInstruction("))
        assertTrue(proto.contains("StringBuilder(4096 + (request.audioWavBase64?.length ?: 0))"))
        assertTrue(proto.contains("'u' -> {"))
    }

    @Test fun `v1_7_2 - 턴 고착 방지 · 직접 말하기 TTS 현지어 · 세션 무관 팩 가져오기 · 스트림 스로틀 · 타이머 범위`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("TurnBootstrap.ensureState(turnMachine, turn)"))
        assertTrue(rt.contains("TranslatorService.speak(\n                    appContext, ttsText,\n                    rate = TtsVoice.speedRate(prefs.ttsSpeed),\n                    lang = activeTargetLang(),"))
        assertTrue(rt.contains("val sessionWasActive = sessionActive"))
        assertTrue(rt.contains("streamingThrottle.shouldSend("))
        assertTrue(rt.contains("private fun startSessionTimers()"))
        assertTrue(rt.contains("private fun stopSessionTimers()"))
        assertFalse("init 에서 상시 타이머 제거", rt.contains("initialized = true\n            // v1.5: 보존 기간이 지난 기록함 파일 자동 정리 + 건수 갱신\n            try { archiveCleanupExpired() } catch (_: Exception) {}\n            main.postDelayed(silenceCheckRunnable"))
        assertTrue(rt.contains("autoDetectedLang = \"\""))
        assertTrue(rt.contains("fun onCallEndedAutoOff()"))
        assertTrue(rt.contains("fun runPretripPrep(lang: String)"))
        assertTrue(rt.contains("fun effectiveOfflineLang(): String = activeTargetLang()"))
        assertTrue(rt.contains("continueOtherFromReply(pcm, sampleRate)"))
    }

    @Test fun `v1_7_2 - 기록함 비동기 쓰기 · API 키 캐시 · 설정 프리트립 카드 · 응급 국가 선택 · 상대 안내 기록함 조건`() {
        val store = phoneSrc("HistoryArchiveStore.kt")
        assertTrue(store.contains("Executors.newSingleThreadExecutor"))
        assertTrue(store.contains("writer.execute"))
        assertTrue(store.contains("countCache"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("apiKeyCache"))
        assertTrue(prefs.contains("var emergencyCountryCode"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("PretripOfflinePolicy.CARD_TITLE"))
        assertTrue(settings.contains("TranslatorRuntime.runPretripPrep(lang)"))
        assertTrue(settings.contains("genderButtons"))
        assertTrue(settings.contains("rt.effectiveOfflineLang()"))
        assertTrue(settings.contains("fun refreshPretripStatus()"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("fun showEmergencyCountryPicker(lang: String)"))
        assertTrue(main.contains("EmergencyCardPolicy.medicalCardText(card, lang)"))
        assertTrue(main.contains("PartnerNotice.text(noticeLang, prefs.sessionLogOn || prefs.archiveOn)"))
        assertTrue(main.contains("PartnerNotice.text(lang, prefs.sessionLogOn || prefs.archiveOn)"))
        val em = sharedSrc("emergency/EmergencyCardPolicy.kt")
        assertTrue(em.contains("fun resolve(lang: String?, countryCode: String? = null)"))
        assertTrue(em.contains("fun lines(lang: String?)"))
        assertTrue(em.contains("1733"))
        assertFalse(em.contains("예시"))
    }

    @Test fun `v1_7_2 - HUD 말풍선 글자 크기 · 발음 카드 · 상태줄 ASCII · 상대 원문 페이지 · RTL · TTS 상태`() {
        val hud = sharedSrc("hud/HudLayoutEngine.kt")
        assertTrue(hud.contains("fun bubbleFontFor(fontSizeKey: String): Float"))
        assertTrue(hud.contains("PronunciationGuide.decode(subtitle.pronGuide)?.hasMarkers == true"))
        assertTrue(hud.contains("HudGlyphPolicy.sanitizeForHud(mic)"))
        assertTrue(hud.contains("fun lineFactor(text: String): Float"))
        assertTrue(hud.contains("fun addReply(text: String, baseline: Float, size: Float, bold: Boolean, shade: HudShade)"))
        assertTrue(hud.contains("rtlStrip"))
        assertTrue(hud.contains("if (replyCount >= 3)"))
        assertTrue(hud.contains("pageWrap(subtitle.main, maxW, fontSize, maxLines)"))
        val bubble = sharedSrc("hud/BubblePagePolicy.kt")
        assertTrue(bubble.contains("fun paginateMine(ko: String, foreign: String, pron: String, origLang: String = \"\", fontSizeKey: String = \"auto\"): MinePages"))
        assertTrue(bubble.contains("fun paginateOther(text: String, hasReplies: Boolean, fontSizeKey: String = \"auto\")"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("BubblePagePolicy.paginateOtherOriginal(r.targetText, origLang)"))
        assertTrue(rt.contains("main = mp.pronText(idx).ifBlank { mp.origText(idx) }"))
        val gl = glassesSrc("HudView.kt")
        assertTrue(gl.contains("frameCache"))
        val rec = glassesSrc("GlassesMicRecorder.kt")
        assertTrue(rec.contains("CHUNK_BYTES = 6400"))
    }

    @Test fun `v1_7_2 - 비밀키 하드코딩 없음 · 새 위험 권한 없음`() {
        val dirs = listOf("phone", "glasses", "shared")
        for (m in dirs) {
            val src = projectFile(m, "src/main").walkTopDown().filter { it.isFile && (it.name.endsWith(".kt") || it.name.endsWith(".xml")) }
            for (f in src) {
                val t = f.readText()
                assertFalse("AIza 키 하드코딩: ${f.name}", Regex("AIza[0-9A-Za-z_\\-]{20,}").containsMatchIn(t))
                assertFalse("GitHub 토큰 하드코딩: ${f.name}", Regex("ghp_[0-9A-Za-z]{20,}").containsMatchIn(t))
            }
        }
        val pm = projectFile("phone", "src/main/AndroidManifest.xml").readText()
        assertFalse(pm.contains("android.permission.CAMERA"))
        assertFalse(pm.contains("android.permission.ACCESS_FINE_LOCATION"))
        val gm = projectFile("glasses", "src/main/AndroidManifest.xml").readText()
        assertFalse(gm.contains("android.permission.CAMERA"))
        val p = projectFile("phone", "build.gradle.kts").readText()
        assertEquals(true, p.contains("applicationId = \"com.balni.translator.phone\""))
    }
}
