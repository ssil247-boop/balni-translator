package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.7.4 (`versionCode 12`) **Wave 1** 소스 계약 감사 — 폰 서비스·런타임·안경 링크가 9건을 실제로 쓰는지 확인한다.
 *  ① RESTART-RACE-MIC-FIX-01 · ② GLASSES-SUBTITLE-WAIT-FIX-01 · ③ GLASSES-BLACK-OPTICAL-CHECK-01 ·
 *  ⑤ CHUNKER-TAIL-SILENCE-REQ-01 · ⑥ TTS-LOCKED-TIMER-STUCK-01 · ⑦ SOFT-VOICE-GAIN-THRESHOLD-01 ·
 *  ⑧ NOISY-ENV-SNR-GATE-01 · ⑪ MIC-DEATH-RECOVER-01 · ⑫ MIC-SOURCE-FALLBACK-RESET-01
 */
class V174PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun glassesSrc(name: String): String = projectFile("glasses", "src/main/java/com/balni/translator/glasses", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    private fun between(text: String, start: String, end: String, label: String): String {
        val a = text.indexOf(start)
        assertTrue("$label 시작 표시 없음: $start", a >= 0)
        val b = text.indexOf(end, a + start.length)
        assertTrue("$label 끝 표시 없음: $end", b > a)
        return text.substring(a, b)
    }

    @Test fun `v1_7_4 완결성 - 버전 1_7_4 code 12 · 폰·안경 동일 · R8 축소·같은 debug 서명 유지`() {
        val p = projectFile("phone", "build.gradle.kts").readText()
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(p.contains("versionCode = 21"))
        assertTrue(p.contains("versionName = \"1.8.8\""))
        assertTrue(g.contains("versionCode = 21"))
        assertTrue(g.contains("versionName = \"1.8.8\""))
        assertTrue(p.contains("isMinifyEnabled = true"))
        assertTrue(p.contains("isShrinkResources = true"))
        assertTrue(g.contains("isMinifyEnabled = false"))
        assertTrue(g.contains("isShrinkResources = false"))
        assertTrue(p.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue(g.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
    }

    @Test fun `v1_7_4 P0 ① 재시작 레이스 - serviceToken 가드 · onServiceStopped(token) · 단일 마이크 워커 latch 250ms`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("private val nextServiceToken = AtomicLong(0)"))
        assertTrue(svc.contains("private val serviceToken: Long = nextServiceToken.incrementAndGet()"))
        assertTrue(svc.contains("TranslatorRuntime.onServiceCreated(serviceToken)"))
        assertTrue(svc.contains("TranslatorRuntime.onServiceStopped(serviceToken)"))
        assertTrue("새 인스턴스가 instance 를 잡았으면 옛 onDestroy 가 지우지 않는다", svc.contains("if (instance === this) instance = null"))
        assertTrue(svc.contains("private val micWorker: java.util.concurrent.ExecutorService"))
        assertTrue(svc.contains("micWorker.execute {"))
        assertTrue("워커에서만 latch 대기(최대 250ms)", svc.contains("prev.await(MicReleaseLatchPolicy.MAX_WAIT_MS, TimeUnit.MILLISECONDS)"))
        assertTrue(svc.contains("@Volatile private var micReleasedLatch: CountDownLatch? = null"))
        assertTrue(svc.contains("micReleasedLatch = CountDownLatch(1)"))
        assertTrue(svc.contains("micReleasedLatch?.countDown()"))
        assertFalse("메인 스레드 join 금지", svc.contains("?.join("))
        assertTrue("onDestroy 에서 워커 정리", svc.contains("micWorker.shutdown()"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("internal fun onServiceCreated(serviceToken: Long)"))
        assertTrue(rt.contains("internal fun onServiceStopped(serviceToken: Long): Boolean"))
        assertTrue(rt.contains("if (serviceToken != 0L && ServiceTokenPolicy.isStale(serviceToken, activeServiceToken))"))
        val policy = sharedSrc("v174/V174Policy.kt")
        assertTrue(policy.contains("object ServiceTokenPolicy"))
        assertTrue(policy.contains("object MicReleaseLatchPolicy"))
        assertTrue(policy.contains("const val MAX_WAIT_MS = 250L"))
    }

    @Test fun `v1_7_4 P0 ② 안경 대기 화면 - 마지막 자막 캐시·재전송 · 재연결 시 resendLastSubtitle · 상태 sa`() {
        val gl = phoneSrc("GlassesLink.kt")
        assertTrue(gl.contains("var lastSubtitleJson: String? = null"))
        assertTrue(gl.contains("if (kind == SppOutboundQueue.Kind.SUBTITLE) lastSubtitleJson = json"))
        assertTrue(gl.contains("fun resendLastSubtitle(): Int"))
        assertTrue(gl.contains("val json = lastSubtitleJson ?: return 0"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("if (linkConnected() && sessionActive) glassesLink?.resendLastSubtitle()"))
        assertTrue(rt.contains("sessionActive = sessionActive"))
        val codec = sharedSrc("protocol/TranslatorCodec.kt")
        assertTrue(codec.contains("const val SESSION_ACTIVE = \"sa\""))
        assertTrue(codec.contains("val sessionActive: Boolean = true"))
        val ha = glassesSrc("HudActivity.kt")
        assertTrue(ha.contains("SubtitleWaitingPolicy.shouldIgnoreClear("))
        assertTrue(ha.contains("if (!status.sessionActive && hudView.state.subtitle != null)"))
    }

    @Test fun `v1_7_4 P1 ③ 안경 순수 검정 - v1_8 #16 내비와 1_1 통일(HudView bgPaint drawRect·창 배경 직접 지정 제거)`() {
        val ha = glassesSrc("HudActivity.kt")
        // v1.8 #16 v1.7.5-GLASSES-BG-PARITY-WITH-NAVI-01: 내비와 동일 구조로 통일 — 창·데코 배경 직접 지정 제거
        assertFalse(ha.contains("window.setBackgroundDrawable(ColorDrawable(Color.BLACK))"))
        assertFalse(ha.contains("window.decorView.setBackgroundColor(Color.BLACK)"))
        assertTrue(ha.contains("BrightnessSyncPolicy.target("))
        val hv = glassesSrc("HudView.kt")
        assertTrue(hv.contains("canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)"))
        assertTrue(hv.contains("private val bgPaint = Paint().apply {"))
        assertFalse(hv.contains("canvas.drawColor(Color.BLACK)"))
    }

    @Test fun `v1_7_4 P1 ⑤ 꼬리 무음 - chunk 뒤 침묵 final 차단(폰·안경 경로)`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("ChunkerTailPolicy.shouldSendFinal(voicedMsInBuffer, utterancePart)"))
        assertTrue(svc.contains("if (rms >= vad.currentThreshold()) voicedMsInBuffer += frameMs"))
        assertTrue(svc.contains("voicedMsInBuffer = 0"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("ChunkerTailPolicy.shouldSendFinal(voicedMs, part)"))
        assertTrue(rt.contains("if (rms >= glassesVad.currentThreshold()) glassesVoicedMs += frameMs"))
        val policy = sharedSrc("v174/V174Policy.kt")
        assertTrue(policy.contains("object ChunkerTailPolicy"))
        assertTrue(policy.contains("partsSent == 0 || voicedMsInBuffer >= minVoicedMs"))
    }

    @Test fun `v1_7_4 P1 ⑥ TTS LOCKED 타이머 - 표시·답장 타이머 400ms 재예약 · 탭 타이머 유지`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("TtsTimerPolicy.onDisplayDone(turnMachine.state)"))
        assertTrue(rt.contains("TtsTimerPolicy.onReplyTimeout(turnMachine.state, pendingReplies != null)"))
        assertTrue(rt.contains("main.postDelayed(task, TtsTimerPolicy.LOCKED_RETRY_MS)"))
        assertTrue(rt.contains("replyDeadlineMs += TtsTimerPolicy.LOCKED_RETRY_MS"))
        val tap = between(rt, "fun handleTap(kind: String", "private fun confirmStripSilently", "handleTap")
        assertTrue("TTS(LOCKED) 중 탭이 표시 타이머를 지우지 않는다", tap.contains("if (turnMachine.state != TurnState.LOCKED) {\n            cancelLockTimeout()\n            cancelDisplayDone()\n        }"))
        val policy = sharedSrc("v174/V174Policy.kt")
        assertTrue(policy.contains("object TtsTimerPolicy"))
        assertTrue(policy.contains("const val LOCKED_RETRY_MS = 400L"))
        assertTrue(policy.contains("TurnState.LOCKED -> Action.RESCHEDULE"))
    }

    @Test fun `v1_7_4 P1 ⑦ 작은 소리 - 소프트 게인 1~6× · 문턱 90 70 nf×1_9 · 50ms 서브프레임 · 300ms 프리롤 · minSpeech 150`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("SoftGainPolicy.gainFor(rawNoise)"))
        assertTrue(svc.contains("SoftGainPolicy.applyGain(buf, off, n, gain)"))
        assertTrue(svc.contains("SoftGainPolicy.trackNoise(rawNoise, rawRms, vad.speaking)"))
        assertTrue(svc.contains("PrerollBuffer(300)"))
        assertTrue(svc.contains("val pre = preroll.snapshot()"))
        assertTrue(svc.contains("preroll.push(gained, 0, gained.size, frameMs)"))
        assertFalse("디지털 무음 150ms 프리롤 제거", svc.contains("PcmAudio.silenceMs(150)"))
        assertTrue("100ms 를 50ms 서브프레임 2개로", svc.contains("processFrame(0, 1600)"))
        assertTrue(svc.contains("processFrame(1600, 1600)"))
        assertTrue(svc.contains("noiseMultiplier = range.noiseMultiplier"))
        assertTrue(svc.contains("minSpeechMs = range.minSpeechMs"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("SoftGainPolicy.gainFor(glassesRawNoise)"))
        assertTrue(rt.contains("PrerollBuffer(300)"))
        assertTrue(rt.contains("minSpeechMs = 150"))
        val lrp = sharedSrc("audio/ListenRangePolicy.kt")
        assertTrue(lrp.contains("VadParams(baseThresholdRms = 70.0, noiseMultiplier = 1.9, endSilenceMs = 1_100, minSpeechMs = 150, maxUtteranceMs = 30_000)"))
        assertTrue(lrp.contains("VadParams(baseThresholdRms = 90.0, noiseMultiplier = 1.9, endSilenceMs = 700, minSpeechMs = 150, maxUtteranceMs = 25_000)"))
        val pcm = sharedSrc("audio/PcmAudio.kt")
        assertTrue(pcm.contains("val hysteresisRatio: Double = 0.65"))
        assertTrue(pcm.contains("val snrGateFrames: Int = 1"))
        assertTrue(pcm.contains("val keepThreshold: Double"))
        val policy = sharedSrc("v174/V174Policy.kt")
        assertTrue(policy.contains("object SoftGainPolicy"))
        assertTrue(policy.contains("const val MAX_GAIN = 6.0"))
        assertTrue(policy.contains("class PrerollBuffer(val capacityMs: Int = 300)"))
    }

    @Test fun `v1_7_4 P1 ⑧ 소음 SNR 게이트 - 2프레임 연속 · 평탄 소음만 세션 상한 · 태블릿 변조 신호 보존`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("snrGateFrames = NoisyEnvPolicy.SNR_GATE_FRAMES"))
        assertTrue(svc.contains("val tailVerdict = NoisyEnvPolicy.analyze(segmentRms, frameMs)"))
        assertTrue(svc.contains("NoisyEnvPolicy.shouldDrop(tailVerdict)"))
        assertTrue(svc.contains("vad.applyFlatNoiseCeiling(tailVerdict.meanRms)"))
        assertTrue(svc.contains("NoisyEnvPolicy.NOISY_NOTICE"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("snrGateFrames = NoisyEnvPolicy.SNR_GATE_FRAMES"))
        assertTrue(rt.contains("glassesVad.applyFlatNoiseCeiling(verdict.meanRms)"))
        val pcm = sharedSrc("audio/PcmAudio.kt")
        assertTrue(pcm.contains("var flatNoiseCeiling: Double = 0.0"))
        assertTrue(pcm.contains("fun applyFlatNoiseCeiling(meanRms: Double)"))
        assertTrue(pcm.contains("if (flatNoiseCeiling > 0.0 && isStationary && rms < flatNoiseCeiling)"))
        assertTrue(pcm.contains("val passed = rms >= th && rms >= snrLine"))
        assertTrue(pcm.contains("if (aboveStreak >= snrGateFrames.coerceAtLeast(1))"))
        val policy = sharedSrc("v174/V174Policy.kt")
        assertTrue(policy.contains("object NoisyEnvPolicy"))
        assertTrue(policy.contains("const val SNR_GATE_FRAMES = 2"))
        assertTrue(policy.contains("const val FLAT_CV_MAX = 0.18"))
        assertTrue(policy.contains("const val FLAT_MIN_MS = 3_000"))
        assertTrue(policy.contains("fun ceilingFor(meanRms: Double): Double = (meanRms * ADAPT_FACTOR).coerceAtMost(ADAPT_CAP)"))
        val v173 = sharedSrc("v173/V173Policy.kt")
        assertTrue("v1.7.3 정책 파일 보존", v173.contains("object ReplyHintDeferPolicy"))
    }

    @Test fun `v1_7_4 P2 ⑪⑫ 마이크 사망 복구 · 소스 폴백 - 세대 토큰 검사 · 발화 있을 때만 폴백 · 선호 소스 저장`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("MicDeathPolicy.shouldRecover(recoveries, recording.get(), gen == micGeneration.get())"))
        assertTrue(svc.contains("MicDeathPolicy.NOTICE_RECOVERED"))
        assertTrue(svc.contains("MicDeathPolicy.NOTICE_FAILED"))
        assertTrue(svc.contains("if (n < 0) { micDied = true; break }"))
        assertTrue(svc.contains("MicLoopResult.MIC_DIED"))
        assertTrue(svc.contains("MicSourceFallbackPolicy.allowed(sawSpeechInSource, maxRmsSoFar)"))
        assertTrue(svc.contains("MicSourcePolicy.shouldFallbackToMic(sourceMode, source, elapsedMs, maxRmsSoFar, hfp = path == MicPath.HFP, wide = wideRange)"))
        assertTrue(svc.contains("@Volatile private var preferredMicSource: Int = -1"))
        assertTrue(svc.contains("preferredMicSource = source"))
        assertTrue(svc.contains("MicSourceFallbackPolicy.startIndex(sources, preferredMicSource)"))
        assertTrue(svc.contains("sawSpeechInSource = true"))
        val policy = sharedSrc("v174/V174Policy.kt")
        assertTrue(policy.contains("object MicDeathPolicy"))
        assertTrue(policy.contains("fun shouldRecover(recoverCount: Int, recording: Boolean, genStillCurrent: Boolean): Boolean"))
        assertTrue(policy.contains("object MicSourceFallbackPolicy"))
        assertTrue(policy.contains("sawSpeechInSource || maxRmsSoFar < MicSourcePolicy.LOW_GAIN_RMS"))
        assertTrue(policy.contains("fun startIndex(sources: List<Int>, preferredSource: Int): Int"))
    }
}
