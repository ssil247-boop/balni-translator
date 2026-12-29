package com.balni.translator.shared

import com.balni.translator.shared.audio.AdaptiveVadDetector
import com.balni.translator.shared.audio.ListenRangePolicy
import com.balni.translator.shared.audio.UtteranceChunker
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import com.balni.translator.shared.v172.MicSourcePolicy
import com.balni.translator.shared.v174.ChunkerTailPolicy
import com.balni.translator.shared.v174.MicDeathPolicy
import com.balni.translator.shared.v174.MicReleaseLatchPolicy
import com.balni.translator.shared.v174.MicSourceFallbackPolicy
import com.balni.translator.shared.v174.NoisyEnvPolicy
import com.balni.translator.shared.v174.PrerollBuffer
import com.balni.translator.shared.v174.ServiceTokenPolicy
import com.balni.translator.shared.v174.SoftGainPolicy
import com.balni.translator.shared.v174.SubtitleWaitingPolicy
import com.balni.translator.shared.v174.TtsTimerPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/**
 * v1.7.4 (`versionCode 12`) **Wave 1** 신규 계약 회귀 테스트 — 순수 정책·시뮬레이션.
 *
 * ① `v1.7.4-RESTART-RACE-MIC-FIX-01` — 서비스 토큰 · release latch 250ms
 * ② `v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01` — 대기 화면 버전 표기 · 세션 중 조기 clear 가드 · 상태 `sa` 필드
 * ③ `v1.7.4-CHUNKER-TAIL-SILENCE-REQ-01` — chunk 뒤 꼬리 침묵 final 차단 시뮬레이션(5초·10초·3초)
 * ④ `v1.7.4-TTS-LOCKED-TIMER-STUCK-01` — TTS(LOCKED) 중 타이머 재예약 가상 시계 시뮬레이션(6초 TTS)
 * ⑤ `v1.7.4-SOFT-VOICE-GAIN-THRESHOLD-01` — 소프트 게인(1~6×) · 작은 소리 50/80/120 RMS · 150ms "Yes" · 300ms 실제 프리롤
 * ⑥ `v1.7.4-NOISY-ENV-SNR-GATE-01` — SNR 2프레임 게이트 · 식당 평탄 소음 30초 0전송 · 변조 있는 태블릿 스피커 400/800/1200 회귀 보존
 * ⑦ `v1.7.4-MIC-DEATH-RECOVER-01` · `v1.7.4-MIC-SOURCE-FALLBACK-RESET-01` — 복구 토큰 · 발화 있을 때만 폴백 · 선호 소스
 */
class V174SharedFeatureTest {

    // ── ① 서비스 토큰 · release latch ─────────────────────────────────────────

    @Test fun `v1_7_4 P0 서비스 토큰 - 최신 토큰일 때만 세션 종료 · 늦게 온 구 서비스 onDestroy 무시`() {
        assertTrue(ServiceTokenPolicy.isCurrent(2L, 2L))
        assertFalse(ServiceTokenPolicy.isCurrent(1L, 2L))
        assertTrue(ServiceTokenPolicy.isStale(1L, 2L))
        assertFalse(ServiceTokenPolicy.isStale(2L, 2L))
        assertTrue("토큰 0 은 검사 생략(레거시)", ServiceTokenPolicy.isCurrent(0L, 2L))
        assertTrue(ServiceTokenPolicy.isCurrent(5L, 5L))
        assertEquals(250L, MicReleaseLatchPolicy.MAX_WAIT_MS)
        assertTrue("release 완료되면 즉시 개방", MicReleaseLatchPolicy.mayOpenAfterWait(true, 10L))
        assertFalse("아직 release 안 됐고 250ms 미만이면 대기", MicReleaseLatchPolicy.mayOpenAfterWait(false, 249L))
        assertTrue("250ms 지나면 대기 해제", MicReleaseLatchPolicy.mayOpenAfterWait(false, 250L))
    }

    // ── ② 안경 대기 화면 버전 표기 · 조기 clear 가드 ─────────────────────────

    @Test fun `v1_7_4 P0 안경 대기 화면 - 실제 설치 버전 v1_7_4 · b12 표기 · 겹침 0건`() {
        assertEquals("v1.7.4 · b12", SubtitleWaitingPolicy.versionLabel("1.7.4", 12))
        val frame = HudLayoutEngine.build(
            subtitle = null,
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "other", sessionActive = true),
            connected = true,
            batteryPercent = 66,
            versionLabel = SubtitleWaitingPolicy.versionLabel("1.7.4", 12)
        )
        val label = frame.texts.firstOrNull { it.text == "v1.7.4 · b12" }
        assertTrue("대기 화면에 버전 표기 있음: ${frame.texts.map { it.text }}", label != null)
        assertEquals("작게(13px)", 13f, label!!.sizePx, 0.01f)
        assertTrue("겹침 0건: ${HudOverlapChecker.check(frame)}", HudOverlapChecker.check(frame).isEmpty())
        assertEquals("배경 순수 검정", 0xFF000000.toInt(), frame.background)

        // 안내 문구가 길어도 버전 표기가 겹치지 않는다
        val withNotice = HudLayoutEngine.build(
            subtitle = null,
            status = StatusMessage(connected = true, batteryPercent = 50, turn = "other"),
            connected = true,
            notice = "주변이 너무 시끄러워요 — 폰을 말하는 사람 가까이 두거나 1:1 모드로 바꿔 주세요",
            versionLabel = "v1.7.4 · b12"
        )
        assertTrue("안내+버전 겹침 0건: ${HudOverlapChecker.check(withNotice)}", HudOverlapChecker.check(withNotice).isEmpty())

        // 자막이 있을 때는 버전 표기를 넣지 않는다(대기 화면 전용)
        val withSub = HudLayoutEngine.build(
            subtitle = com.balni.translator.shared.protocol.SubtitleMessage(main = "예약하셨나요?", badge = "[EN → KO] 상대 말", turn = "other"),
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "other"),
            connected = true,
            versionLabel = "v1.7.4 · b12"
        )
        assertTrue(withSub.texts.none { it.text == "v1.7.4 · b12" })
        assertTrue(HudOverlapChecker.check(withSub).isEmpty())
    }

    @Test fun `v1_7_4 P0 세션 중 조기 clear 가드 - 방금 받은 자막은 1_5초 안 clear 무시 · 세션 종료면 즉시 지움`() {
        assertTrue(SubtitleWaitingPolicy.shouldIgnoreClear(sessionActive = true, subtitleShownAtMs = 10_000L, nowMs = 11_200L))
        assertFalse("1.5초 지나면 정상 clear", SubtitleWaitingPolicy.shouldIgnoreClear(sessionActive = true, subtitleShownAtMs = 10_000L, nowMs = 12_000L))
        assertFalse("세션 종료면 항상 clear", SubtitleWaitingPolicy.shouldIgnoreClear(sessionActive = false, subtitleShownAtMs = 10_000L, nowMs = 10_100L))
        assertFalse("자막 받은 적 없으면 clear", SubtitleWaitingPolicy.shouldIgnoreClear(sessionActive = true, subtitleShownAtMs = 0L, nowMs = 10_100L))
        assertEquals(1_500L, SubtitleWaitingPolicy.CLEAR_RACE_GRACE_MS)

        // 상태 메시지 sa 필드 왕복 — 새 폰은 false(세션 종료)를 보내고, 구버전 메시지(키 없음)는 true 로 본다
        val stopped = StatusMessage(text = "", connected = true, turn = "other", sessionActive = false)
        val decoded = TranslatorCodec.decodeStatus(TranslatorCodec.encodeStatus(stopped))!!
        assertFalse("sa=false 왕복", decoded.sessionActive)
        val legacy = TranslatorCodec.decodeStatus("{\"t\":\"status\",\"turn\":\"other\",\"conn\":true}")!!
        assertTrue("구버전 폰 메시지는 true", legacy.sessionActive)
        val active = TranslatorCodec.decodeStatus(TranslatorCodec.encodeStatus(StatusMessage(sessionActive = true)))!!
        assertTrue(active.sessionActive)
    }

    // ── ③ 꼬리 침묵 final 차단 ────────────────────────────────────────────────

    private data class UtteranceOutcome(val chunks: Int, val finalsSent: Int, val tailDropped: Int)

    /** 실제 캡처 루프와 같은 순서(VAD → 청커 → voiced 누적 → 정책)로 utterance 를 시뮬레이션한다 */
    private fun simulateUtterance(rmsSeq: List<Double>, frameMs: Int = 50): UtteranceOutcome {
        val p = ListenRangePolicy.vadParams(ListenRangePolicy.ONE)
        val vad = AdaptiveVadDetector(
            baseThresholdRms = p.baseThresholdRms,
            noiseMultiplier = p.noiseMultiplier,
            endSilenceMs = p.endSilenceMs,
            minSpeechMs = p.minSpeechMs,
            maxUtteranceMs = p.maxUtteranceMs,
            snrGateFrames = NoisyEnvPolicy.SNR_GATE_FRAMES
        )
        val chunker = UtteranceChunker(minChunkMs = 4_500, maxChunkMs = 12_000)
        var chunks = 0
        var finals = 0
        var dropped = 0
        var parts = 0
        var voicedMs = 0
        var speakingBuf = false
        for (rms in rmsSeq) {
            val ev = vad.onFrame(rms, frameMs)
            when (ev) {
                AdaptiveVadDetector.Event.SPEECH_START -> {
                    chunker.reset(); parts = 0; speakingBuf = true; voicedMs = frameMs
                }
                AdaptiveVadDetector.Event.UTTERANCE_END, AdaptiveVadDetector.Event.TOO_LONG -> {
                    if (speakingBuf) {
                        if (ChunkerTailPolicy.shouldSendFinal(voicedMs, parts)) finals++ else dropped++
                    }
                    chunker.reset(); parts = 0; speakingBuf = false; voicedMs = 0
                }
                else -> if (vad.speaking && speakingBuf) {
                    if (rms >= vad.currentThreshold()) voicedMs += frameMs
                    if (chunker.onFrame(rms, frameMs, vad.currentThreshold())) {
                        chunks++
                        parts++
                        voicedMs = 0
                    }
                }
            }
        }
        return UtteranceOutcome(chunks, finals, dropped)
    }

    @Test fun `v1_7_4 P1 꼬리 무음 - 5초·10초 발화는 chunk 1건 + 꼬리 침묵 final 0건 · 3초 발화는 final 1건`() {
        val warmup = List(20) { 40.0 }
        val tail = List(18) { 40.0 } // 900ms
        val five = simulateUtterance(warmup + List(100) { 600.0 } + tail)
        assertEquals("5초: chunk 1건", 1, five.chunks)
        assertEquals("5초: 꼬리 침묵 final 0건", 0, five.finalsSent)
        assertEquals("5초: 꼬리 버퍼 버림 1건", 1, five.tailDropped)

        val ten = simulateUtterance(warmup + List(200) { 600.0 } + tail)
        // 12초 maxChunk 전에 끝 침묵에서 dip 로 한 번에 잘린다
        assertEquals("10초: chunk 1건", 1, ten.chunks)
        assertEquals("10초: 꼬리 침묵 final 0건", 0, ten.finalsSent)

        val three = simulateUtterance(warmup + List(60) { 600.0 } + tail)
        assertEquals("3초: chunk 0건", 0, three.chunks)
        assertEquals("3초: 정상 final 1건", 1, three.finalsSent)

        // 4.5초를 넘긴 뒤 쉼 없이 2초 더 말하면 chunk 뒤 유성 있는 final 은 살린다
        val chunkThenSpeech = simulateUtterance(warmup + List(100) { 600.0 } + List(4) { 40.0 } + List(40) { 600.0 } + tail)
        assertTrue("chunk 1건 이상: $chunkThenSpeech", chunkThenSpeech.chunks >= 1)
        assertTrue("유성 있는 final 은 유지", chunkThenSpeech.finalsSent >= 1)

        // 정책 단독
        assertTrue(ChunkerTailPolicy.shouldSendFinal(0, 0))
        assertFalse(ChunkerTailPolicy.shouldSendFinal(0, 1))
        assertFalse(ChunkerTailPolicy.shouldSendFinal(100, 1))
        assertTrue(ChunkerTailPolicy.shouldSendFinal(150, 1))
    }

    // ── ④ TTS 중 타이머 고착 ──────────────────────────────────────────────────

    @Test fun `v1_7_4 P1 TTS LOCKED 타이머 - 6초 TTS 중 만료된 표시 타이머는 재예약되고 TTS 끝나면 발동`() {
        assertEquals(TtsTimerPolicy.Action.RESCHEDULE, TtsTimerPolicy.onDisplayDone(TurnState.LOCKED))
        assertEquals(TtsTimerPolicy.Action.FIRE, TtsTimerPolicy.onDisplayDone(TurnState.SHOW_OTHER))
        assertEquals(TtsTimerPolicy.Action.FIRE, TtsTimerPolicy.onDisplayDone(TurnState.REPLY_WAIT))
        assertEquals(TtsTimerPolicy.Action.DROP, TtsTimerPolicy.onDisplayDone(TurnState.LISTEN_ME))
        assertEquals(TtsTimerPolicy.Action.RESCHEDULE, TtsTimerPolicy.onReplyTimeout(TurnState.LOCKED, true))
        assertEquals(TtsTimerPolicy.Action.FIRE, TtsTimerPolicy.onReplyTimeout(TurnState.REPLY_WAIT, true))
        assertEquals(TtsTimerPolicy.Action.DROP, TtsTimerPolicy.onReplyTimeout(TurnState.REPLY_WAIT, false))
        assertEquals(TtsTimerPolicy.Action.DROP, TtsTimerPolicy.onReplyTimeout(TurnState.SHOW_OTHER, true))
        assertEquals(400L, TtsTimerPolicy.LOCKED_RETRY_MS)

        // 가상 시계: 상대 말 결과(0ms) → 표시 타이머 6초 예약 + TTS 6.2초 재생(0.2s LOCKED 시작)
        val machine = TurnStateMachine()
        machine.handle(TurnEvent.START)
        machine.handle(TurnEvent.VAD_END)
        machine.handle(TurnEvent.RESULT_OTHER)
        machine.handle(TurnEvent.TTS_START)
        assertEquals(TurnState.LOCKED, machine.state)

        var now = 0L
        var timerAt = 6_000L
        val ttsEndAt = 6_200L
        var displayFiredAt = -1L
        var reschedules = 0
        while (now <= 20_000L) {
            now += 100L
            if (now >= ttsEndAt && machine.state == TurnState.LOCKED) {
                machine.handle(TurnEvent.TTS_END)
                assertEquals("TTS 끝나면 SHOW_OTHER 복귀", TurnState.SHOW_OTHER, machine.state)
            }
            if (now >= timerAt && displayFiredAt < 0L) {
                when (TtsTimerPolicy.onDisplayDone(machine.state)) {
                    TtsTimerPolicy.Action.RESCHEDULE -> { timerAt = now + TtsTimerPolicy.LOCKED_RETRY_MS; reschedules++ }
                    TtsTimerPolicy.Action.FIRE -> {
                        displayFiredAt = now
                        machine.handle(TurnEvent.DISPLAY_DONE)
                    }
                    TtsTimerPolicy.Action.DROP -> {}
                }
            }
        }
        assertEquals("LOCKED 중 재예약 1회", 1, reschedules)
        assertTrue("TTS 끝난 뒤 발동: ${displayFiredAt}ms", displayFiredAt in ttsEndAt..(ttsEndAt + 500L))
        assertEquals("마이크 열림(LISTEN_ME) 복귀", TurnState.LISTEN_ME, machine.state)
        assertTrue("LISTEN_ME 는 마이크 열림", machine.micShouldBeOpen())

        // REPLY_WAIT 10초 타이머가 TTS 8초를 넘겨 10초에 만료돼도 재예약 후 발동
        val m2 = TurnStateMachine()
        m2.handle(TurnEvent.START)
        m2.handle(TurnEvent.VAD_END)
        m2.handle(TurnEvent.RESULT_OTHER)
        m2.handle(TurnEvent.REPLY_WAIT_OPEN)
        m2.handle(TurnEvent.TTS_START)
        var now2 = 0L
        var replyTimerAt = 10_000L
        var fired = -1L
        while (now2 <= 20_000L) {
            now2 += 100L
            if (now2 >= 12_000L && m2.state == TurnState.LOCKED) m2.handle(TurnEvent.TTS_END)
            if (now2 >= replyTimerAt && fired < 0L) {
                when (TtsTimerPolicy.onReplyTimeout(m2.state, true)) {
                    TtsTimerPolicy.Action.RESCHEDULE -> replyTimerAt = now2 + TtsTimerPolicy.LOCKED_RETRY_MS
                    TtsTimerPolicy.Action.FIRE -> { fired = now2; m2.handle(TurnEvent.DISPLAY_DONE) }
                    TtsTimerPolicy.Action.DROP -> {}
                }
            }
        }
        assertTrue("답장 타이머(10초)가 12초 TTS 중 만료돼도 TTS 뒤 발동: ${fired}ms", fired in 12_000L..12_500L)
        assertEquals(TurnState.LISTEN_ME, m2.state)
    }

    // ── ⑤ 소프트 게인 · 작은 소리 · 프리롤 ─────────────────────────────────────

    /** 실제 캡처 루프와 같은 게인 도메인 시뮬레이션 — 원본 RMS 시퀀스를 소프트 게인·VAD 로 통과시킨다 */
    private class GainVadSim(snrGateFrames: Int = NoisyEnvPolicy.SNR_GATE_FRAMES) {
        val p = ListenRangePolicy.vadParams(ListenRangePolicy.ONE)
        val vad = AdaptiveVadDetector(
            baseThresholdRms = p.baseThresholdRms,
            noiseMultiplier = p.noiseMultiplier,
            endSilenceMs = p.endSilenceMs,
            minSpeechMs = p.minSpeechMs,
            maxUtteranceMs = p.maxUtteranceMs,
            snrGateFrames = snrGateFrames
        )
        var rawNoise = SoftGainPolicy.INITIAL_RAW_NOISE
        var started = 0
        var ended = 0
        var lastGain = 1.0

        fun feed(rawRms: Double, frameMs: Int = 50): AdaptiveVadDetector.Event {
            val gain = SoftGainPolicy.gainFor(rawNoise)
            lastGain = gain
            val rms = rawRms * gain
            rawNoise = SoftGainPolicy.trackNoise(rawNoise, rawRms, vad.speaking)
            val ev = vad.onFrame(rms, frameMs)
            if (ev == AdaptiveVadDetector.Event.SPEECH_START) started++
            if (ev == AdaptiveVadDetector.Event.UTTERANCE_END) ended++
            return ev
        }
    }

    @Test fun `v1_7_4 P1 소프트 게인 - 1~6배 제한 · 게인 도메인 통일 · int16 클리핑`() {
        assertEquals(1.0, SoftGainPolicy.MIN_GAIN, 0.001)
        assertEquals(6.0, SoftGainPolicy.MAX_GAIN, 0.001)
        assertEquals("소음 20 → 3.5배(70/20)", 3.5, SoftGainPolicy.gainFor(20.0), 0.001)
        assertEquals("소음 12 미만은 70/12≈5.83배(최대 6배 상한 안)", 70.0 / 12.0, SoftGainPolicy.gainFor(1.0), 0.001)
        assertEquals("시끄러우면 1배", 1.0, SoftGainPolicy.gainFor(200.0), 0.001)
        assertEquals("소음 0 도 70/12 상한", 70.0 / 12.0, SoftGainPolicy.gainFor(0.0), 0.001)

        // int16 PCM × 3배 · 클리핑
        fun pcmOf(vararg samples: Int): ByteArray {
            val b = ByteArray(samples.size * 2)
            for ((i, s) in samples.withIndex()) {
                b[i * 2] = (s and 0xFF).toByte()
                b[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
            }
            return b
        }
        val src = pcmOf(1000, -1000, 20000, -20000, 0)
        val out = SoftGainPolicy.applyGain(src, 0, src.size, 3.0)
        fun sampleAt(b: ByteArray, i: Int): Int = ((b[i * 2 + 1].toInt() shl 8) or (b[i * 2].toInt() and 0xFF)).toShort().toInt()
        assertEquals(3000, sampleAt(out, 0))
        assertEquals(-3000, sampleAt(out, 1))
        assertEquals("양수 클리핑 32767", 32767, sampleAt(out, 2))
        assertEquals("음수 클리핑 -32768", -32768, sampleAt(out, 3))
        assertEquals(0, sampleAt(out, 4))

        // 원본 소음 추적 — 말 중에는 올라가지 않는다
        var nf = SoftGainPolicy.INITIAL_RAW_NOISE
        repeat(100) { nf = SoftGainPolicy.trackNoise(nf, 20.0, speaking = false) }
        assertTrue("조용한 방 소음 20 으로 수렴: $nf", nf < 25.0)
        val held = SoftGainPolicy.trackNoise(nf, 2000.0, speaking = true)
        assertEquals("말 중에는 소음 추적 고정", nf, held, 0.0001)
    }

    @Test fun `v1_7_4 P1 작은 소리 - 조용한 방(20~25 RMS)의 50·80·120 RMS 발화 감지 · 150ms Yes 통과`() {
        val sim = GainVadSim()
        repeat(40) { sim.feed(20.0) } // 2초 조용한 방 보정
        assertEquals("조용한 방에서 오발화 없음", 0, sim.started)
        assertTrue("게인이 올라간다: ${sim.lastGain}", sim.lastGain >= 2.5)

        for (voice in listOf(50.0, 80.0, 120.0)) {
            val before = sim.started
            repeat(12) { sim.feed(voice) } // 600ms 작은 말소리
            repeat(25) { sim.feed(20.0) }  // 1.25초 침묵
            assertEquals("${voice} RMS 감지", before + 1, sim.started)
            assertEquals("${voice} RMS 발화 종료", before + 1, sim.ended)
        }

        // 150ms "Yes" — 50ms 프레임 3개(120 RMS) → minSpeech 150 통과
        val yes = GainVadSim()
        repeat(40) { yes.feed(25.0) }
        var events = ArrayList<AdaptiveVadDetector.Event>()
        repeat(3) { events.add(yes.feed(120.0)) }
        repeat(25) { events.add(yes.feed(25.0)) }
        assertTrue("Yes 150ms SPEECH_START", events.contains(AdaptiveVadDetector.Event.SPEECH_START))
        assertTrue("Yes 150ms UTTERANCE_END", events.contains(AdaptiveVadDetector.Event.UTTERANCE_END))

        // 히스테리시스 0.65 — 말 중 문턱의 0.65배 이상이면 유성 유지
        val p = ListenRangePolicy.vadParams(ListenRangePolicy.ONE)
        assertEquals(90.0, p.baseThresholdRms, 0.001)
        assertEquals(1.9, p.noiseMultiplier, 0.001)
        assertEquals(150, p.minSpeechMs)
        val wp = ListenRangePolicy.vadParams(ListenRangePolicy.WIDE)
        assertEquals(70.0, wp.baseThresholdRms, 0.001)
        assertEquals(1.9, wp.noiseMultiplier, 0.001)
        assertEquals(150, wp.minSpeechMs)
        val h = AdaptiveVadDetector(initialNoiseFloor = 120.0)
        assertEquals("문턱 max(90, 120×1.9=228)", 228.0, h.currentThreshold(), 0.001)
        assertEquals("유지 문턱 0.65배", 148.2, h.keepThreshold, 0.001)
        assertEquals(0.65, h.hysteresisRatio, 0.001)
    }

    @Test fun `v1_7_4 P1 실제 프리롤 링버퍼 - 최근 300ms 만 보관하고 SPEECH_START 때 앞에 붙인다`() {
        val ring = PrerollBuffer(300)
        fun frame(v: Int): ByteArray {
            val b = ByteArray(3200)
            // 첫 샘플에 값 기록(어느 프레임인지 구분)
            b[0] = (v and 0xFF).toByte()
            b[1] = ((v shr 8) and 0xFF).toByte()
            return b
        }
        ring.push(frame(1), 0, 3200, 100)
        ring.push(frame(2), 0, 3200, 100)
        ring.push(frame(3), 0, 3200, 100)
        assertEquals(300, ring.totalMs)
        ring.push(frame(4), 0, 3200, 100)
        assertEquals("300ms 초과분(가장 오래된 1)은 버린다", 300, ring.totalMs)
        val snap = ring.snapshot()
        assertEquals(9600, snap.size)
        fun firstSample(i: Int): Int = ((snap[i * 3200 + 1].toInt() shl 8) or (snap[i * 3200].toInt() and 0xFF))
        assertEquals(2, firstSample(0))
        assertEquals(3, firstSample(1))
        assertEquals(4, firstSample(2))

        // 캡처 루프 시뮬레이션: 말 전 300ms 의 실제 음성(문턱 아래 60 RMS)이 프리롤로 앞에 붙는다
        val sim = GainVadSim()
        val pre = PrerollBuffer(300)
        var capturedPrefixMs = 0
        repeat(40) { sim.feed(20.0, 50); pre.push(SoftGainPolicy.applyGain(ByteArray(1600), 0, 1600, 1.0), 0, 1600, 50) }
        // 150ms 앞소리(문턱 아래) — 아직 말 시작 전이지만 프리롤에 쌓인다
        repeat(3) { sim.feed(30.0, 50); pre.push(ByteArray(1600), 0, 1600, 50) }
        repeat(6) { sim.feed(120.0, 50) }
        assertTrue("발화 시작됨", sim.started >= 1)
        assertEquals("프리롤은 300ms(6프레임)", 300, pre.totalMs)
        capturedPrefixMs = pre.snapshot().size / 32
        assertTrue("프리롤에 실제 앞소리가 300ms 까지 담긴다: ${capturedPrefixMs}ms", capturedPrefixMs in 250..300)
        assertFalse("디지털 무음 150ms 대체 — 300ms 프리롤", capturedPrefixMs < 300)
    }

    // ── ⑥ SNR 게이트 · 평탄 소음 차단 · 태블릿 회귀 ──────────────────────────

    private class NoiseSim(val wide: Boolean = false) {
        val p = ListenRangePolicy.vadParams(if (wide) ListenRangePolicy.WIDE else ListenRangePolicy.ONE)
        val vad = AdaptiveVadDetector(
            baseThresholdRms = p.baseThresholdRms,
            noiseMultiplier = p.noiseMultiplier,
            endSilenceMs = p.endSilenceMs,
            minSpeechMs = p.minSpeechMs,
            maxUtteranceMs = p.maxUtteranceMs,
            snrGateFrames = NoisyEnvPolicy.SNR_GATE_FRAMES
        )
        val chunker = UtteranceChunker(minChunkMs = 4_500, maxChunkMs = 12_000)
        var rawNoise = SoftGainPolicy.INITIAL_RAW_NOISE
        var starts = 0
        var sentChunks = 0
        var sentFinals = 0
        var droppedNoise = 0
        var notices = 0
        val seg = ArrayList<Double>()
        var parts = 0
        var voicedMs = 0
        var speakingBuf = false
        var utteranceFlat = false

        fun feed(rawRms: Double, frameMs: Int = 50) {
            val gain = SoftGainPolicy.gainFor(rawNoise)
            val rms = rawRms * gain
            rawNoise = SoftGainPolicy.trackNoise(rawNoise, rawRms, vad.speaking)
            val ev = vad.onFrame(rms, frameMs)
            when (ev) {
                AdaptiveVadDetector.Event.SPEECH_START -> {
                    starts++; chunker.reset(); parts = 0; speakingBuf = true; voicedMs = frameMs
                    seg.clear(); seg.add(rms); utteranceFlat = false
                }
                AdaptiveVadDetector.Event.UTTERANCE_END, AdaptiveVadDetector.Event.TOO_LONG -> {
                    if (speakingBuf) {
                        val v = NoisyEnvPolicy.analyze(seg, frameMs)
                        if (utteranceFlat || NoisyEnvPolicy.shouldDrop(v)) {
                            if (v.isFlatNoise) vad.applyFlatNoiseCeiling(v.meanRms)
                            droppedNoise++; notices++
                        } else if (ChunkerTailPolicy.shouldSendFinal(voicedMs, parts)) sentFinals++
                    }
                    chunker.reset(); parts = 0; speakingBuf = false; voicedMs = 0; seg.clear(); utteranceFlat = false
                }
                else -> if (vad.speaking && speakingBuf) {
                    if (rms >= vad.currentThreshold()) voicedMs += frameMs
                    seg.add(rms)
                    if (chunker.onFrame(rms, frameMs, vad.currentThreshold())) {
                        val v = NoisyEnvPolicy.analyze(seg, frameMs)
                        if ((parts > 0 && utteranceFlat) || NoisyEnvPolicy.shouldDrop(v)) {
                            utteranceFlat = true
                            if (v.isFlatNoise) vad.applyFlatNoiseCeiling(v.meanRms)
                            droppedNoise++; notices++
                            seg.clear(); voicedMs = 0; parts++
                        } else {
                            sentChunks++; parts++; seg.clear(); voicedMs = 0
                        }
                    }
                }
            }
        }
    }

    private fun lcgNoise(seed: Long, lo: Double, hi: Double, n: Int): List<Double> {
        var x = seed
        val out = ArrayList<Double>(n)
        for (i in 0 until n) {
            x = (x * 6364136223846793005L + 1442695040888963407L)
            val u = ((x ushr 11).toDouble() / (1L shl 53).toDouble())
            out.add(lo + (hi - lo) * u)
        }
        return out
    }

    @Test fun `v1_7_4 P1 SNR 게이트 - 2프레임 연속 통과해야 시작 · 한 프레임 스파이크 무시`() {
        assertEquals(1.5, NoisyEnvPolicy.SNR_MULT, 0.001)
        assertEquals(40.0, NoisyEnvPolicy.SNR_MARGIN, 0.001)
        assertEquals(2, NoisyEnvPolicy.SNR_GATE_FRAMES)
        assertEquals("소음 120 → 220", 220.0, NoisyEnvPolicy.snrLine(120.0), 0.001)

        val p = ListenRangePolicy.vadParams(ListenRangePolicy.ONE)
        val gated = AdaptiveVadDetector(
            baseThresholdRms = p.baseThresholdRms, noiseMultiplier = p.noiseMultiplier,
            endSilenceMs = p.endSilenceMs, minSpeechMs = p.minSpeechMs, snrGateFrames = 2
        )
        repeat(40) { gated.onFrame(60.0, 50) } // 배경 보정
        assertEquals("1프레임 스파이크는 시작 안 함", AdaptiveVadDetector.Event.NONE, gated.onFrame(300.0, 50))
        assertEquals("문턱 아래면 스트릭 초기화", AdaptiveVadDetector.Event.NONE, gated.onFrame(50.0, 50))
        assertEquals("다시 1프레임", AdaptiveVadDetector.Event.NONE, gated.onFrame(300.0, 50))
        assertEquals("2프레임 연속이면 SPEECH_START", AdaptiveVadDetector.Event.SPEECH_START, gated.onFrame(300.0, 50))
        // 시작 시 speechMs 에 게이트 2프레임이 포함된다(150ms Yes 구제와 같은 원리)
        assertTrue("게이트 2프레임 포함", gated.speaking)
    }

    @Test fun `v1_7_4 P1 식당 평탄 소음(220~300·300~400·380~450 RMS) 30초 - Gemini 전송 0건 · 평탄만 세션 상한`() {
        for ((lo, hi) in listOf(220.0 to 300.0, 300.0 to 400.0, 380.0 to 450.0)) {
            val sim = NoiseSim(wide = false)
            for (rms in lcgNoise((lo * 100).toLong(), lo, hi, 600)) sim.feed(rms) // 30초
            assertEquals("${lo.toInt()}~${hi.toInt()} 소음 전송 chunk 0", 0, sim.sentChunks)
            assertEquals("${lo.toInt()}~${hi.toInt()} 소음 전송 final 0", 0, sim.sentFinals)
            assertTrue("${lo.toInt()}~${hi.toInt()} 차단+안내 발생", sim.droppedNoise >= 1 && sim.notices >= 1)
            assertTrue("세션 적응 상한 설정됨: ${sim.vad.flatNoiseCeiling}", sim.vad.flatNoiseCeiling > 0.0)
        }
        // 변조 있는 태블릿 스피커 신호는 평탄 소음이 아니다
        val speakerPattern = listOf(480.0, 860.0, 520.0, 1120.0, 610.0, 990.0, 430.0, 1180.0)
        val frames = ArrayList<Double>()
        repeat(60) { for (v in speakerPattern) frames.add(v) } // 3초분
        val modulated = NoisyEnvPolicy.analyze(frames, 50)
        assertFalse("변조 있는 스피커 음성은 평탄 아님: cv=${modulated.cv}", modulated.isFlatNoise)
        val flat = NoisyEnvPolicy.analyze(lcgNoise(777L, 300.0, 400.0, 100), 50)
        assertTrue("식당 소음은 평탄: cv=${flat.cv}", flat.isFlatNoise)
        assertEquals(3_000, NoisyEnvPolicy.FLAT_MIN_MS)
        assertEquals(0.18, NoisyEnvPolicy.FLAT_CV_MAX, 0.001)
        assertTrue(NoisyEnvPolicy.shouldDrop(flat))
        assertTrue("상한 = 평균×1.15: ${NoisyEnvPolicy.ceilingFor(400.0)}", NoisyEnvPolicy.ceilingFor(400.0) in 450.0..460.0)
        assertEquals("상한 최대 900", 900.0, NoisyEnvPolicy.ceilingFor(2000.0), 0.001)
        assertTrue(NoisyEnvPolicy.NOISY_NOTICE.contains("주변이 너무 시끄러워요"))
    }

    @Test fun `v1_7_4 P1 태블릿 스피커 400·800·1200 RMS 회귀 보존 - 60초 초반·중반·후반 모두 SPEECH_START`() {
        val speakerPattern = doubleArrayOf(480.0, 860.0, 520.0, 1120.0, 610.0, 990.0, 430.0, 1180.0)
        for (wide in listOf(false, true)) {
            val p = ListenRangePolicy.vadParams(if (wide) ListenRangePolicy.WIDE else ListenRangePolicy.ONE)
            val vad = AdaptiveVadDetector(
                baseThresholdRms = p.baseThresholdRms, noiseMultiplier = p.noiseMultiplier,
                endSilenceMs = p.endSilenceMs, minSpeechMs = p.minSpeechMs,
                maxUtteranceMs = p.maxUtteranceMs, snrGateFrames = NoisyEnvPolicy.SNR_GATE_FRAMES
            )
            val starts = ArrayList<Int>()
            var t = 0
            var frame = 0
            // WIDE 는 최대 발화 30초라 60초 연속이면 시작이 0초·30초 두 번뿐 — 문장 사이 1.6초 간헐 패턴으로 검사
            while (t < 60_000) {
                val cyclePos = frame % 96
                val rms = if (wide && cyclePos >= 64) 40.0 else speakerPattern[frame % speakerPattern.size]
                if (vad.onFrame(rms, 50) == AdaptiveVadDetector.Event.SPEECH_START) starts.add(t)
                t += 50
                frame++
            }
            val label = if (wide) "WIDE" else "1:1"
            assertTrue("$label 초반(0~20초): $starts", starts.any { it < 20_000 })
            assertTrue("$label 중반(20~40초): $starts", starts.any { it in 20_000 until 40_000 })
            assertTrue("$label 후반(40~60초): $starts", starts.any { it >= 40_000 })
            assertTrue("$label 문턱 ≤ 380: ${vad.currentThreshold()}", vad.currentThreshold() <= 380.0)
        }
        // 변조 있는 400·800·1200 RMS 경계 — SNR 게이트도 통과한다
        for (level in listOf(400.0, 800.0, 1200.0)) {
            val g = AdaptiveVadDetector(minSpeechMs = 150, snrGateFrames = 2)
            repeat(10) { g.onFrame(40.0, 50) }
            var saw = false
            val pattern = doubleArrayOf(level * 0.7, level * 1.3, level * 0.8, level * 1.2)
            repeat(20) { if (g.onFrame(pattern[it % 4], 50) == AdaptiveVadDetector.Event.SPEECH_START) saw = true }
            assertTrue("${level.toInt()} RMS 스피커 감지", saw)
        }
    }

    // ── ⑦ 마이크 사망 복구 · 소스 폴백 ────────────────────────────────────────

    @Test fun `v1_7_4 P2 마이크 사망 복구 - 같은 세대·녹음 중일 때만 최대 2회 재개`() {
        assertTrue(MicDeathPolicy.shouldRecover(0, recording = true, genStillCurrent = true))
        assertTrue(MicDeathPolicy.shouldRecover(1, recording = true, genStillCurrent = true))
        assertFalse("3번째는 중단", MicDeathPolicy.shouldRecover(2, recording = true, genStillCurrent = true))
        assertFalse("녹음 중 아니면 복구 안 함", MicDeathPolicy.shouldRecover(0, recording = false, genStillCurrent = true))
        assertFalse("옛 세대 예외는 새 마이크를 다시 열지 않는다", MicDeathPolicy.shouldRecover(0, recording = true, genStillCurrent = false))
        assertEquals(2, MicDeathPolicy.MAX_RECOVER)
        assertTrue(MicDeathPolicy.NOTICE_RECOVERED.contains("다시 연결"))
        assertTrue(MicDeathPolicy.NOTICE_FAILED.contains("다시 시작"))
    }

    @Test fun `v1_7_4 P2 소스 폴백 - 무음 중 전환 금지 · 발화 있을 때만 약한 이득 폴백 · 선호 소스부터 시작`() {
        // 조용한 방(소음 30, 발화 없음) — 4초 지나도 약한 이득 폴백 금지
        assertFalse(MicSourceFallbackPolicy.allowed(sawSpeechInSource = false, maxRmsSoFar = 30.0))
        assertTrue("죽은 입력(8 미만)은 발화 없이도 폴백", MicSourceFallbackPolicy.allowed(sawSpeechInSource = false, maxRmsSoFar = 7.9))
        assertTrue(MicSourceFallbackPolicy.allowed(sawSpeechInSource = false, maxRmsSoFar = 2.0))
        assertTrue("발화가 잡혔으면 약한 이득 폴백 허용", MicSourceFallbackPolicy.allowed(sawSpeechInSource = true, maxRmsSoFar = 120.0))
        // 정책 조합: 조용한 방에서 무음 4초 → shouldFallbackToMic 자체는 true여도 allowed 가 막는다
        assertTrue(MicSourcePolicy.shouldFallbackToMic(com.balni.translator.shared.v172.MicSourceMode.AUTO, MicSourcePolicy.SRC_VOICE_RECOGNITION, 4_100, 30.0))
        assertFalse(MicSourceFallbackPolicy.allowed(false, 30.0))
        // 선호 소스 시작 인덱스
        val sources = listOf(MicSourcePolicy.SRC_VOICE_RECOGNITION, MicSourcePolicy.SRC_MIC)
        assertEquals(0, MicSourceFallbackPolicy.startIndex(sources, -1))
        assertEquals("MIC 로 폴백했던 기기는 재개 때 MIC 부터", 1, MicSourceFallbackPolicy.startIndex(sources, MicSourcePolicy.SRC_MIC))
        assertEquals("없는 소스면 0", 0, MicSourceFallbackPolicy.startIndex(sources, 7))
    }
}
