package com.balni.translator.shared

import com.balni.translator.shared.audio.AdaptiveVadDetector
import com.balni.translator.shared.audio.ListenRangePolicy
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import com.balni.translator.shared.v172.MicMeterPolicy
import com.balni.translator.shared.v172.MicSourceMode
import com.balni.translator.shared.v172.MicSourcePolicy
import com.balni.translator.shared.v173.HudPureBlackPolicy
import com.balni.translator.shared.v173.ReplyHintDeferPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.7.3 (`versionCode 11`) 신규 계약 회귀 테스트.
 *
 * ① `v1.7.3-HUD-FORCE-PURE-BLACK-01` — HUD 바탕 불투명 순수 검정 #000000(0xFF000000)
 * ② `v1.7.3-CONTINUOUS-TRANSLATE-DEFER-REPLY-01` — 연속 3조각 발화 중 답변힌트 지연 · 마지막 1회 REPLY_WAIT
 * ③ `v1.7.3-VAD-NOISEFLOOR-SPIKE-TABLET-FIX-01` — 소음 바닥/문턱 상한 · 중간 볼륨 상승 학습 차단 · 무음 하향 복구 ·
 *    일정 볼륨 외부 스피커(400~1,200 RMS) 60초 시뮬레이션 초반·중반·후반 감지 · WIDE MIC 우선·약한 이득 폴백 · 음량 막대 소음/상한 표시
 */
class V173SharedFeatureTest {

    // ── ③ VAD: 일정 볼륨 외부 스피커 60초 시뮬레이션 ─────────────────────────────

    /** 400~1,200 RMS 일정 볼륨 스피커 음성 패턴(말소리처럼 출렁이되 볼륨은 일정) */
    private val speakerPattern = doubleArrayOf(480.0, 860.0, 520.0, 1120.0, 610.0, 990.0, 430.0, 1180.0)

    private fun simulate60s(
        vad: AdaptiveVadDetector,
        speechFrames: Int,
        silenceFrames: Int
    ): List<Int> {
        val starts = ArrayList<Int>()
        val cycle = speechFrames + silenceFrames
        var t = 0
        var frame = 0
        while (t < 60_000) {
            val pos = if (cycle > 0) frame % cycle else 0
            val rms = if (silenceFrames == 0 || pos < speechFrames) speakerPattern[frame % speakerPattern.size] else 40.0
            if (vad.onFrame(rms, 100) == AdaptiveVadDetector.Event.SPEECH_START) starts.add(t)
            t += 100
            frame++
        }
        return starts
    }

    private fun assertEarlyMiddleLate(starts: List<Int>, label: String) {
        assertTrue("$label 초반(0~20초) SPEECH_START: $starts", starts.any { it < 20_000 })
        assertTrue("$label 중반(20~40초) SPEECH_START: $starts", starts.any { it in 20_000 until 40_000 })
        assertTrue("$label 후반(40~60초) SPEECH_START: $starts", starts.any { it >= 40_000 })
    }

    @Test fun `v1_7_3 P0 VAD - 일정 볼륨 외부 스피커(400~1200 RMS) 60초 연속 발화에도 초반·중반·후반 SPEECH_START`() {
        val vad = AdaptiveVadDetector()
        // 끊김 없는 60초(영상이 계속 말함) — 25초 TOO_LONG 뒤에도 즉시 다시 감지
        val starts = simulate60s(vad, speechFrames = 1000, silenceFrames = 0)
        assertEarlyMiddleLate(starts, "1:1 연속")
        assertTrue("문턱이 스피커 음성(400~1200)을 삼키지 않는다: ${vad.currentThreshold()}", vad.currentThreshold() <= 400.0)
        assertTrue("문턱 상한 이내: ${vad.currentThreshold()}", vad.currentThreshold() <= vad.maxThresholdRms)
        assertTrue("소음 바닥 상한 이내: ${vad.noiseFloor}", vad.noiseFloor <= vad.maxNoiseFloor)

        // 문장 사이 짧은 침묵(1.6초)이 있는 태블릿 영상 — 1:1 · WIDE 모두 초반·중반·후반 감지
        val one = AdaptiveVadDetector()
        assertEarlyMiddleLate(simulate60s(one, speechFrames = 32, silenceFrames = 16), "1:1 간헐")

        val p = ListenRangePolicy.vadParams(ListenRangePolicy.WIDE)
        val wide = AdaptiveVadDetector(
            baseThresholdRms = p.baseThresholdRms,
            noiseMultiplier = p.noiseMultiplier,
            endSilenceMs = p.endSilenceMs,
            minSpeechMs = p.minSpeechMs,
            maxUtteranceMs = p.maxUtteranceMs
        )
        assertEarlyMiddleLate(simulate60s(wide, speechFrames = 32, silenceFrames = 16), "WIDE 간헐")
        assertTrue("WIDE 문턱 ≤ 380: ${wide.currentThreshold()}", wide.currentThreshold() <= 380.0)
    }

    @Test fun `v1_7_3 P0 VAD - 최악의 일정 400 RMS 평탄 음성 60초도 초반·중반·후반 감지`() {
        val vad = AdaptiveVadDetector()
        val starts = ArrayList<Int>()
        var t = 0
        while (t < 60_000) {
            if (vad.onFrame(400.0, 100) == AdaptiveVadDetector.Event.SPEECH_START) starts.add(t)
            t += 100
        }
        assertEarlyMiddleLate(starts, "평탄 400")
        assertTrue(vad.currentThreshold() <= 400.0)
    }

    @Test fun `v1_7_3 P0 VAD - 정지 중간 볼륨(650·900 RMS) 상승 학습 차단 · 문턱 상한 380 · 소음 바닥 상한 220`() {
        val d = AdaptiveVadDetector()
        var started = false
        repeat(30) { if (d.onFrame(900.0, 100) == AdaptiveVadDetector.Event.SPEECH_START) started = true }
        assertTrue("정지 900 도 문턱 상한 아래라 감지된다", started)
        assertEquals("중간 볼륨은 소음 바닥으로 흡수하지 않는다", 120.0, d.noiseFloor, 0.001)
        assertTrue("noiseFloor ≤ 220", d.noiseFloor <= d.maxNoiseFloor)
        assertTrue("문턱 ≤ 380", d.currentThreshold() <= d.maxThresholdRms)
        assertEquals(220.0, AdaptiveVadDetector.DEFAULT_MAX_NOISE_FLOOR, 0.001)
        assertEquals(380.0, AdaptiveVadDetector.DEFAULT_MAX_THRESHOLD_RMS, 0.001)

        // 소음 바닥이 비정상적으로 높게 시작해도 최종 문턱은 380 으로 잘린다(이전 900×2.2=1,980)
        val capped = AdaptiveVadDetector(initialNoiseFloor = 900.0)
        assertEquals("최종 문턱 상한 380", 380.0, capped.currentThreshold(), 0.001)
        assertTrue("문턱 상한 도달 표시", capped.thresholdCapped)
        assertTrue("소음 바닥 상한 도달 표시", capped.noiseFloorCapped)
    }

    @Test fun `v1_7_3 P0 VAD - 무음 복귀 시 소음 바닥 빠른 하향 복구`() {
        val d = AdaptiveVadDetector()
        repeat(7) { d.onFrame(180.0, 100) } // 조용한 배경 보정으로 소음 바닥 상승
        val raised = d.noiseFloor
        assertTrue("보정으로 소음 바닥이 올라간다: $raised", raised > 150.0)
        repeat(4) { d.onFrame(30.0, 100) } // 무음 복귀
        assertTrue("무음 4프레임 만에 빠르게 하향: ${d.noiseFloor}", d.noiseFloor < raised * 0.6)
    }

    // ── ③ MIC 폴백 · 음량 막대 디버깅 표시 ───────────────────────────────────────

    @Test fun `v1_7_3 P0 MIC 폴백 - WIDE 는 MIC 우선 · 약한 이득(4초 150 미만)이면 MIC 전환`() {
        assertEquals(
            listOf(MicSourcePolicy.SRC_VOICE_RECOGNITION, MicSourcePolicy.SRC_MIC),
            MicSourcePolicy.sourcesFor(MicSourceMode.AUTO)
        )
        assertEquals(
            "WIDE 자동은 MIC 우선",
            listOf(MicSourcePolicy.SRC_MIC, MicSourcePolicy.SRC_VOICE_RECOGNITION),
            MicSourcePolicy.sourcesFor(MicSourceMode.AUTO, wide = true)
        )
        assertEquals(listOf(MicSourcePolicy.SRC_MIC), MicSourcePolicy.sourcesFor(MicSourceMode.MIC, wide = true))
        // 약한 이득(원거리 스피커를 AGC/NS 가 깎는 경우) — 4초 뒤 MIC 로 폴백
        assertTrue(MicSourcePolicy.shouldFallbackToMic(MicSourceMode.AUTO, MicSourcePolicy.SRC_VOICE_RECOGNITION, 4_100, 120.0))
        assertFalse("3초 시점엔 아직 약한 이득 판정 전", MicSourcePolicy.shouldFallbackToMic(MicSourceMode.AUTO, MicSourcePolicy.SRC_VOICE_RECOGNITION, 3_000, 120.0))
        assertFalse("입력이 충분하면 유지", MicSourcePolicy.shouldFallbackToMic(MicSourceMode.AUTO, MicSourcePolicy.SRC_VOICE_RECOGNITION, 5_000, 400.0))
        assertTrue("저이득(2.5초 8 미만)은 기존대로 즉시 폴백", MicSourcePolicy.shouldFallbackToMic(MicSourceMode.AUTO, MicSourcePolicy.SRC_VOICE_RECOGNITION, 2_600, 2.0))
        // WIDE: MIC 우선이라 MIC 가 죽었으면 음성인식으로 폴백, MIC 가 살아 있으면 유지
        assertTrue(MicSourcePolicy.shouldFallbackToMic(MicSourceMode.AUTO, MicSourcePolicy.SRC_MIC, 2_600, 1.0, wide = true))
        assertFalse(MicSourcePolicy.shouldFallbackToMic(MicSourceMode.AUTO, MicSourcePolicy.SRC_MIC, 5_000, 400.0, wide = true))
        assertFalse("1:1 에서 MIC 는 다음 소스 없음", MicSourcePolicy.shouldFallbackToMic(MicSourceMode.AUTO, MicSourcePolicy.SRC_MIC, 5_000, 1.0))
        assertFalse("수동 모드는 자동 폴백 없음", MicSourcePolicy.shouldFallbackToMic(MicSourceMode.VOICE_RECOGNITION, MicSourcePolicy.SRC_VOICE_RECOGNITION, 9_000, 0.0))
    }

    @Test fun `v1_7_3 P0 음량 막대 - 현재 noiseFloor 와 상한 도달 상태를 함께 표시`() {
        val normal = MicMeterPolicy.line(120.0, 264.0, "듣는 중", "음성인식", noiseFloor = 120.0, maxNoiseFloor = 220.0, thresholdCapped = false)
        assertTrue(normal.contains("소음 120/220"))
        assertFalse(normal.contains("상한"))
        val capped = MicMeterPolicy.line(600.0, 380.0, "소리 감지됨", "MIC", noiseFloor = 220.0, maxNoiseFloor = 220.0, thresholdCapped = true)
        assertTrue(capped.contains("소음 220/220"))
        assertTrue(capped.contains("문턱상한"))
        assertEquals("소음 220/220 · 바닥상한", MicMeterPolicy.noiseStatus(220.0, 220.0, thresholdCapped = false))
        assertEquals(380.0, MicMeterPolicy.thresholdFor(900.0, 250.0, 2.2), 0.001)
        assertEquals(220.0, MicMeterPolicy.NOISE_CEILING, 0.001)
    }

    // ── ② 연속 발화 중 답변힌트 지연 ─────────────────────────────────────────────

    @Test fun `v1_7_3 P1 연속 3조각 발화 - 1·2조각은 replies=null·LISTEN_OTHER 유지 · 마지막 3조각 끝 뒤 REPLY_WAIT 1회`() {
        val machine = TurnStateMachine()
        machine.handle(TurnEvent.START)
        assertEquals(TurnState.LISTEN_OTHER, machine.state)

        // (중간 조각인가, 대기열 잔여, 상대 말 중) — 3조각 연속 발화
        val chunks = listOf(
            Triple(true, false, true),   // 1조각: 분할 중간 조각 — 상대 계속 말 중
            Triple(true, true, true),    // 2조각: 중간 조각 + UtteranceQueue 잔여 + 말 중
            Triple(false, false, false)  // 3조각: 마지막 조각 — 발화 종료 · 대기열 0 · 침묵
        )
        var hasDeferred = false
        var replyWaitCount = 0
        val repliesShownPerChunk = ArrayList<Boolean>()

        chunks.forEachIndexed { idx, (intermediate, queuePending, otherSpeaking) ->
            machine.handle(TurnEvent.VAD_END)
            assertEquals("조각 ${idx + 1} 번역 중", TurnState.TRANSLATING, machine.state)
            machine.handle(TurnEvent.RESULT_OTHER)
            assertEquals("조각 ${idx + 1} 상대 결과 표시", TurnState.SHOW_OTHER, machine.state)

            val defer = ReplyHintDeferPolicy.shouldDefer(intermediate, queuePending, otherSpeaking)
            val action = ReplyHintDeferPolicy.decide(hasCurrentOptions = true, defer = defer, hasDeferred = hasDeferred)
            when (action) {
                ReplyHintDeferPolicy.Action.HOLD -> hasDeferred = true
                ReplyHintDeferPolicy.Action.SHOW_CURRENT, ReplyHintDeferPolicy.Action.SHOW_DEFERRED -> hasDeferred = false
                ReplyHintDeferPolicy.Action.NONE -> {}
            }
            val shown = action == ReplyHintDeferPolicy.Action.SHOW_CURRENT || action == ReplyHintDeferPolicy.Action.SHOW_DEFERRED
            repliesShownPerChunk.add(shown)

            if (defer) {
                assertFalse("조각 ${idx + 1}: 답변힌트 없음", shown)
                // 런타임과 같은 전이 — 답변힌트 대신 상대 듣기(LISTEN_OTHER)를 유지
                machine.handle(TurnEvent.LONG_PRESS_OTHER)
                assertEquals("조각 ${idx + 1}: LISTEN_OTHER 유지", TurnState.LISTEN_OTHER, machine.state)
                assertEquals("other", machine.turn)
            } else {
                assertTrue("마지막 조각: 답변힌트 표시", shown)
                machine.handle(TurnEvent.REPLY_WAIT_OPEN)
                if (machine.state == TurnState.REPLY_WAIT) replyWaitCount++
                assertEquals("마지막 조각 뒤 REPLY_WAIT", TurnState.REPLY_WAIT, machine.state)
            }
        }
        assertEquals("답변힌트는 마지막에 딱 1회", 1, replyWaitCount)
        assertEquals(listOf(false, false, true), repliesShownPerChunk)
    }

    @Test fun `v1_7_3 P1 답변힌트 지연 - 중간 결과 후보 보관 후 마지막 결과에 후보가 없으면 보관 후보를 1회 사용`() {
        assertEquals(
            ReplyHintDeferPolicy.Action.HOLD,
            ReplyHintDeferPolicy.decide(hasCurrentOptions = true, defer = true, hasDeferred = false)
        )
        assertEquals(
            ReplyHintDeferPolicy.Action.HOLD,
            ReplyHintDeferPolicy.decide(hasCurrentOptions = false, defer = true, hasDeferred = true)
        )
        assertEquals(
            ReplyHintDeferPolicy.Action.SHOW_CURRENT,
            ReplyHintDeferPolicy.decide(hasCurrentOptions = true, defer = false, hasDeferred = true)
        )
        assertEquals(
            ReplyHintDeferPolicy.Action.SHOW_DEFERRED,
            ReplyHintDeferPolicy.decide(hasCurrentOptions = false, defer = false, hasDeferred = true)
        )
        assertEquals(
            ReplyHintDeferPolicy.Action.NONE,
            ReplyHintDeferPolicy.decide(hasCurrentOptions = false, defer = false, hasDeferred = false)
        )
        assertEquals(
            ReplyHintDeferPolicy.Action.HOLD,
            ReplyHintDeferPolicy.decide(hasCurrentOptions = true, defer = true, hasDeferred = true)
        )
        assertEquals(
            ReplyHintDeferPolicy.Action.NONE,
            ReplyHintDeferPolicy.decide(hasCurrentOptions = false, defer = true, hasDeferred = false)
        )
        // 억제 조건 3가지 모두 단독으로 지연
        assertTrue(ReplyHintDeferPolicy.shouldDefer(partIntermediate = true, queuePending = false, otherSpeaking = false))
        assertTrue(ReplyHintDeferPolicy.shouldDefer(partIntermediate = false, queuePending = true, otherSpeaking = false))
        assertTrue(ReplyHintDeferPolicy.shouldDefer(partIntermediate = false, queuePending = false, otherSpeaking = true))
        assertFalse(ReplyHintDeferPolicy.shouldDefer(partIntermediate = false, queuePending = false, otherSpeaking = false))
    }

    // ── ① HUD 순수 검정 ──────────────────────────────────────────────────────────

    @Test fun `v1_7_3 P0 HUD 바탕 - 불투명 순수 검정 0xFF000000 · 겹침 0건`() {
        assertEquals(0xFF000000.toInt(), HudPureBlackPolicy.PURE_BLACK_ARGB)
        assertEquals("#000000", HudPureBlackPolicy.HEX)
        assertTrue(HudPureBlackPolicy.isPureBlack(0xFF000000.toInt()))
        assertTrue(HudPureBlackPolicy.isOpaque(HudPureBlackPolicy.PURE_BLACK_ARGB))
        assertFalse("투명은 순수 검정이 아니다", HudPureBlackPolicy.isPureBlack(0x00000000))
        assertFalse("불투명 아님", HudPureBlackPolicy.isOpaque(0x80000000.toInt()))

        val frame = HudLayoutEngine.build(
            subtitle = SubtitleMessage(main = "예약하셨나요? 창가 자리로 부탁드려요", original = "Do you have a reservation?", badge = "[EN → KO] 상대 말", turn = "other"),
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "other"),
            connected = true,
            batteryPercent = 66,
            stripText = "19:00 · 2명"
        )
        assertEquals("HUD 프레임 바탕 = 불투명 순수 검정", 0xFF000000.toInt(), frame.background)
        assertTrue("겹침 0: ${HudOverlapChecker.check(frame)}", HudOverlapChecker.check(frame).isEmpty())
    }
}
