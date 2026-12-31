package com.balni.translator.shared

import com.balni.translator.shared.v18.LiveProtocol
import com.balni.translator.shared.v185.BoundedSendQueue
import com.balni.translator.shared.v186.CrashNoticePolicy
import com.balni.translator.shared.v186.GlassesBrightnessCurveV186
import com.balni.translator.shared.v186.KanaHangulV186
import com.balni.translator.shared.v186.LiveAudioTuningV186
import com.balni.translator.shared.v186.LiveDualPrewarmPolicy
import com.balni.translator.shared.v186.LiveLatencyTracker
import com.balni.translator.shared.v186.LiveSpeechRatePolicy
import com.balni.translator.shared.v186.LiveSubtitleThrottleV186
import com.balni.translator.shared.v186.MineTurnAudioPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

/**
 * v1.8.6 (`versionCode 19`) 공용 정책 —
 *  ① 이중 Live 세션 프리웜(기본 OFF · 단일 폴백) ② 부분 자막 스로틀 35ms ③ 백로그 300ms · 50ms 청크 토글
 *  ④ 지연 계측(첫 글자·첫 음성·백로그) ⑤ 음성 배속(기본 1.15× · 미지원 1.0× 폴백 · 간결 구어체 지시문)
 *  ⑥ 밝기 폴백 내비 곡선(주간 1.0 / 야간 0.40) ⑦ 송신 스레드 인터럽트 크래시 가드 ⑧ 내 말 턴 출력 정책
 *  ⑨ 가나→한글 즉시 변환 + 한자 독음 경량 보강
 */
class V186SharedFeatureTest {

    // ── ① 이중 세션 프리웜 ─────────────────────────────────────────

    @Test fun `v1_8_6 ① LiveDualPrewarmPolicy - 기본 OFF · 주_보조 대상 · 승격 조건 · 단일 폴백`() {
        assertFalse("기본 OFF", LiveDualPrewarmPolicy.ENABLED_BY_DEFAULT)
        assertEquals("other → ko", "ko", LiveDualPrewarmPolicy.primaryTarget("other", "ja"))
        assertEquals("me → activeTargetLang", "ja", LiveDualPrewarmPolicy.primaryTarget("me", "ja"))
        assertEquals("주 세션이 ko 면 웜은 대상어", "ja", LiveDualPrewarmPolicy.warmTargetFor("ko", "ja"))
        assertEquals("주 세션이 ja 면 웜은 ko", "ko", LiveDualPrewarmPolicy.warmTargetFor("ja", "ja"))
        assertTrue(LiveDualPrewarmPolicy.canPromote(true, "ja", "ja"))
        assertFalse("준비 전에는 승격하지 않는다", LiveDualPrewarmPolicy.canPromote(false, "ja", "ja"))
        assertFalse("대상이 다르면 승격하지 않는다", LiveDualPrewarmPolicy.canPromote(true, "ko", "ja"))
        assertTrue("어떤 보조 세션 오류든 단일 세션으로 폴백", LiveDualPrewarmPolicy.shouldFallbackToSingle(429))
        assertTrue(LiveDualPrewarmPolicy.shouldFallbackToSingle(400))
        assertTrue(LiveDualPrewarmPolicy.ignoreOutput(isActive = false))
        assertFalse(LiveDualPrewarmPolicy.ignoreOutput(isActive = true))
        assertTrue(LiveDualPrewarmPolicy.PROMOTE_NOTICE.contains("즉시"))
        assertTrue(LiveDualPrewarmPolicy.SINGLE_FALLBACK_NOTICE.contains("단일 세션"))
    }

    // ── ② 부분 자막 스로틀 35ms ────────────────────────────────────

    @Test fun `v1_8_6 ② LiveSubtitleThrottleV186 - 80ms → 35ms`() {
        assertEquals(35L, LiveSubtitleThrottleV186.SUBTITLE_THROTTLE_MS)
        assertEquals(80L, LiveSubtitleThrottleV186.PREVIOUS_THROTTLE_MS)
        assertTrue(LiveSubtitleThrottleV186.SUBTITLE_THROTTLE_MS < LiveSubtitleThrottleV186.PREVIOUS_THROTTLE_MS)
        val throttle = com.balni.translator.shared.turn.HudSendThrottle(LiveSubtitleThrottleV186.SUBTITLE_THROTTLE_MS)
        assertTrue(throttle.shouldSend("가", 1_000L))
        assertFalse("35ms 전에는 막힌다", throttle.shouldSend("가나", 1_010L))
        assertTrue("35ms 뒤에는 통과", throttle.shouldSend("가나", 1_035L))
        assertEquals(34L, throttle.remainingMs(1_036L))
    }

    // ── ③ 백로그 300ms · 50ms 청크 토글 ────────────────────────────

    @Test fun `v1_8_6 ③ LiveAudioTuningV186 - 300ms 기본 · 600ms 토글 · 100ms 기본 청크 · 50ms 실험 토글`() {
        assertEquals(300L, LiveAudioTuningV186.MAX_BACKLOG_MS)
        assertEquals(600L, LiveAudioTuningV186.MAX_BACKLOG_MS_LEGACY)
        assertEquals(300L, LiveAudioTuningV186.maxBacklogMsFor(true))
        assertEquals(600L, LiveAudioTuningV186.maxBacklogMsFor(false))
        assertEquals(14_400, LiveAudioTuningV186.MAX_BACKLOG_BYTES_LOW)
        assertEquals(28_800, LiveAudioTuningV186.MAX_BACKLOG_BYTES_LEGACY)

        assertEquals(100, LiveAudioTuningV186.frameMsFor(false))
        assertEquals(3_200, LiveAudioTuningV186.frameBytesFor(false))
        assertEquals(50, LiveAudioTuningV186.frameMsFor(true))
        assertEquals(1_600, LiveAudioTuningV186.frameBytesFor(true))
        // 300ms 상한 — 300ms 초과 · 뒤에 새 조각이 있을 때만 건너뛴다
        assertFalse(com.balni.translator.shared.v185.LiveAudioBacklogPolicy.shouldDropBacklog(300L, maxMs = 300L))
        assertTrue(com.balni.translator.shared.v185.LiveAudioBacklogPolicy.shouldDropBacklog(301L, maxMs = 300L))
        assertFalse(com.balni.translator.shared.v185.LiveAudioBacklogPolicy.shouldDropBacklog(900L, maxMs = 300L, hasNewer = false))
        // 50ms 청크 프레이머도 1,600B 단위로 자른다
        val framer = com.balni.translator.shared.v18.LiveAudioFramer(LiveAudioTuningV186.frameBytesFor(true))
        val frames = framer.push(ByteArray(3_200))
        assertEquals(2, frames.size)
        assertEquals(1_600, frames[0].size)
    }

    // ── ④ 지연 계측 ───────────────────────────────────────────────

    @Test fun `v1_8_6 ④ LiveLatencyTracker - 첫 글자 · 첫 음성 · 백로그 ms 실측과 한 줄 표기`() {
        val t = LiveLatencyTracker()
        assertEquals("발화 전에는 —", "첫 글자 — · 첫 음성 — · 백로그 0ms", t.line())
        t.onSpeechAudio(1_000L)
        t.onSpeechAudio(1_050L) // 같은 발화 — 시작 시각을 바꾸지 않는다
        t.onFirstText(1_420L)
        t.onFirstText(1_500L) // 첫 글자만 기록
        t.onFirstAudio(1_810L)
        t.onBacklog(96L)
        assertEquals(420L, t.firstTextMs())
        assertEquals(810L, t.firstAudioMs())
        assertEquals(96L, t.backlog())
        assertEquals("첫 글자 420ms · 첫 음성 810ms · 백로그 96ms", t.line())

        // 문장이 끝나면 다음 발화를 재기 시작한다 — 직전 수치는 새 발화 전까지 남는다
        t.onTurnComplete()
        assertEquals(420L, t.firstTextMs())
        t.onSpeechAudio(5_000L)
        assertEquals(-1L, t.firstTextMs())
        assertEquals("첫 글자 — · 첫 음성 — · 백로그 96ms", t.line())

        t.reset()
        assertEquals(0L, t.backlog())
        assertEquals("—", LiveLatencyTracker.formatMs(-1L))
        assertEquals("350ms", LiveLatencyTracker.formatMs(350L))
    }

    // ── ⑤ 음성 배속 + 간결 구어체 지시문 ──────────────────────────

    @Test fun `v1_8_6 ⑤ LiveSpeechRatePolicy - v1_8_7 확장 1_0~1_65 · 기본 1_35 · 미지원 1_0 폴백 · TTS 연동`() {
        assertEquals(listOf("1.0", "1.15", "1.25", "1.35", "1.5", "1.65"), LiveSpeechRatePolicy.RATES)
        assertEquals("1.35", LiveSpeechRatePolicy.DEFAULT_RATE_KEY)
        assertEquals("1.35", LiveSpeechRatePolicy.normalize(null))
        assertEquals("1.35", LiveSpeechRatePolicy.normalize("9.9"))
        assertEquals("1.35", LiveSpeechRatePolicy.normalize("1.35"))
        assertEquals("1.5", LiveSpeechRatePolicy.normalize("1.5"))
        assertEquals("1.65", LiveSpeechRatePolicy.normalize("1.65"))
        assertEquals(1.15f, LiveSpeechRatePolicy.rate("1.15"), 0.0001f)
        assertEquals(1.0f, LiveSpeechRatePolicy.rate("1.0"), 0.0001f)
        assertEquals(1.65f, LiveSpeechRatePolicy.rate("1.65"), 0.0001f)
        assertEquals("1.35× (권장)", LiveSpeechRatePolicy.label("1.35"))
        assertEquals("1.25×", LiveSpeechRatePolicy.label("1.25"))
        // 미지원·비정상 값은 1.0× 안전 폴백
        assertEquals(1.0f, LiveSpeechRatePolicy.safeRate(1.35f, supported = false), 0.0001f)
        assertEquals(1.35f, LiveSpeechRatePolicy.safeRate(1.35f, supported = true), 0.0001f)
        assertEquals(1.0f, LiveSpeechRatePolicy.safeRate(Float.NaN, supported = true), 0.0001f)
        // 비-Live TextToSpeech.setSpeechRate = 기존 TTS 속도 × Live 배속
        assertEquals(1.15f, LiveSpeechRatePolicy.combinedTtsRate(1.0f, "1.15"), 0.0001f)
        assertEquals(1.25f, LiveSpeechRatePolicy.combinedTtsRate(1.0f, "1.25"), 0.0001f)
        assertEquals(1.6875f, LiveSpeechRatePolicy.combinedTtsRate(1.25f, "1.35"), 0.0001f)
        assertEquals(1.65f, LiveSpeechRatePolicy.combinedTtsRate(1.0f, "1.65"), 0.0001f)
        // 간결 구어체 지시문이 setup systemInstruction 에 들어간다(ko·ja 두 방향 모두)
        assertTrue(LiveSpeechRatePolicy.conciseStyleClause().contains("conversational"))
        assertTrue(LiveSpeechRatePolicy.CONCISE_STYLE_CLAUSE.contains("concise"))
        val koSetup = LiveProtocol.buildSetupMessage("ko", "ja")
        val jaSetup = LiveProtocol.buildSetupMessage("ja", "ko")
        assertTrue(koSetup.contains("conversational"))
        assertTrue(jaSetup.contains("conversational"))
        assertTrue("기존 지시문 유지", jaSetup.contains("Japanese"))
    }

    // ── ⑥ 밝기 폴백 내비 곡선 ─────────────────────────────────────

    @Test fun `v1_8_6 ⑥ GlassesBrightnessCurveV186 - 주간 1_0 · 야간 0_40 (내비 HudBrightnessPolicy 곡선)`() {
        assertEquals(1.0f, GlassesBrightnessCurveV186.DAY_BRIGHTNESS, 0.0001f)
        assertEquals(0.40f, GlassesBrightnessCurveV186.NIGHT_BRIGHTNESS, 0.0001f)
        assertEquals(4, GlassesBrightnessCurveV186.MIN_BRIGHTNESS_LEVEL)
        assertEquals(10, GlassesBrightnessCurveV186.MAX_BRIGHTNESS_LEVEL)
        assertTrue("일출 전은 밤", GlassesBrightnessCurveV186.isNight(5 * 60, 7 * 60 + 40, 17 * 60 + 20))
        assertFalse("정오는 낮", GlassesBrightnessCurveV186.isNight(12 * 60, 7 * 60 + 40, 17 * 60 + 20))
        assertTrue("일몰 후는 밤", GlassesBrightnessCurveV186.isNight(19 * 60, 7 * 60 + 40, 17 * 60 + 20))
        assertEquals(1.0f, GlassesBrightnessCurveV186.brightnessAt(12 * 60, 7 * 60, 17 * 60), 0.0001f)
        assertEquals(0.40f, GlassesBrightnessCurveV186.brightnessAt(2 * 60, 7 * 60, 17 * 60), 0.0001f)
        // 실제 날짜(12월 31일 · 172일 차) — 정오는 주간 1.0, 새벽 3시는 야간 0.40
        val ss = GlassesBrightnessCurveV186.sunriseSunsetMinutes(365)
        assertNotNull(ss)
        assertEquals(1.0f, GlassesBrightnessCurveV186.fallbackBrightness(12 * 60, 365), 0.0001f)
        assertEquals(0.40f, GlassesBrightnessCurveV186.fallbackBrightness(3 * 60, 365), 0.0001f)
        assertEquals(4, GlassesBrightnessCurveV186.brightnessLevel(0.40f))
        assertEquals(10, GlassesBrightnessCurveV186.brightnessLevel(1.0f))
        assertEquals(4, GlassesBrightnessCurveV186.brightnessLevel(0.1f))
    }

    // ── ⑦ 송신 스레드 인터럽트 크래시 가드 ────────────────────────

    @Test fun `v1_8_6 ⑦ BoundedSendQueue - poll 대기 중 인터럽트가 와도 예외로 스레드를 죽이지 않는다`() {
        val q = BoundedSendQueue<String>()
        val result = AtomicReference<String>("not-run")
        val failure = AtomicReference<Throwable?>(null)
        val th = Thread({
            try {
                result.set(q.poll(10_000L) ?: "null")
            } catch (e: Throwable) {
                failure.set(e)
            }
        }, "test-send-loop")
        th.start()
        Thread.sleep(80L)
        th.interrupt() // runLoop finally 의 senderThread.interrupt() 와 같은 상황
        th.join(3_000L)
        assertFalse("스레드가 살아 있다(인터럽트로 죽지 않음)", th.isAlive)
        assertNull("UncaughtException 없음 — InterruptedException 을 잡는다", failure.get())
        assertEquals("poll 은 null 반환", "null", result.get())
        // 큐는 계속 정상 동작
        assertEquals(0, q.offer("f1"))
        assertEquals("f1", q.poll(10L))
    }

    @Test fun `v1_8_6 ⑦ CrashNoticePolicy - 새 크래시 기록이 있을 때만 재기동 안내`() {
        assertTrue(CrashNoticePolicy.restartNotice(2, 0).contains("2건"))
        assertTrue(CrashNoticePolicy.restartNotice(2, 0).contains("자가 크래시 기록"))
        assertEquals("", CrashNoticePolicy.restartNotice(2, 2))
        assertEquals("", CrashNoticePolicy.restartNotice(0, 0))
        assertEquals("", CrashNoticePolicy.restartNotice(1, 5))
    }

    // ── ⑧ 내 말 턴 출력 정책 ──────────────────────────────────────

    @Test fun `v1_8_6 ⑧ MineTurnAudioPolicy - me 턴 안경 스피커 차단 · 끄기 기본 · 폰 스피커만 · 상대 턴은 그대로`() {
        assertEquals("mute", MineTurnAudioPolicy.DEFAULT_MODE)
        assertEquals("mute", MineTurnAudioPolicy.normalize(null))
        assertEquals("mute", MineTurnAudioPolicy.normalize("이상한값"))
        assertEquals("끄기 (자막만)", MineTurnAudioPolicy.label("mute"))
        assertEquals("폰 스피커만 (상대방용)", MineTurnAudioPolicy.label("phone"))
        assertEquals("안경 스피커", MineTurnAudioPolicy.label("glasses"))
        // me 턴
        assertTrue(MineTurnAudioPolicy.shouldSilence(true, "mute"))
        assertFalse(MineTurnAudioPolicy.shouldSilence(true, "phone"))
        assertFalse(MineTurnAudioPolicy.shouldSilence(true, "glasses"))
        assertTrue(MineTurnAudioPolicy.preferBuiltinSpeaker(true, "phone"))
        assertFalse(MineTurnAudioPolicy.preferBuiltinSpeaker(true, "glasses"))
        assertFalse("me 턴은 안경 스피커 금지(끄기·폰 스피커만)", MineTurnAudioPolicy.allowsGlassesSpeaker(true, "mute"))
        assertFalse(MineTurnAudioPolicy.allowsGlassesSpeaker(true, "phone"))
        assertTrue(MineTurnAudioPolicy.allowsGlassesSpeaker(true, "glasses"))
        assertFalse(MineTurnAudioPolicy.shouldPlay(true, "mute"))
        // other 턴 — 설정과 무관하게 기존처럼 안경 스피커
        for (m in MineTurnAudioPolicy.MODES) {
            assertFalse("other 턴은 끄지 않는다", MineTurnAudioPolicy.shouldSilence(false, m))
            assertTrue("other 턴은 안경 스피커 유지", MineTurnAudioPolicy.allowsGlassesSpeaker(false, m))
            assertFalse("other 턴은 폰 스피커 고정 아님", MineTurnAudioPolicy.preferBuiltinSpeaker(false, m))
            assertTrue(MineTurnAudioPolicy.shouldPlay(false, m))
        }
    }

    // ── ⑨ 가나 → 한글 독음 + 한자 보강 ────────────────────────────

    @Test fun `v1_8_6 ⑨ KanaHangulV186 - 가나 즉시 변환(히라가나_가타카나_촉음_발음_장음_요음)`() {
        assertTrue(KanaHangulV186.containsKana("ありがとう"))
        assertTrue(KanaHangulV186.containsKana("ラーメン"))
        assertFalse(KanaHangulV186.containsKana("한국어"))
        assertEquals("기계적 독음(う 는 그대로 우)", "아리가토우고자이마스", KanaHangulV186.transcribe("ありがとうございます"))
        assertEquals("아리가토", KanaHangulV186.transcribe("アリガト"))
        assertEquals("갓코우", KanaHangulV186.transcribe("がっこう"))
        assertEquals("혼", KanaHangulV186.transcribe("ほん"))
        assertEquals("라멘", KanaHangulV186.transcribe("ラーメン"))
        assertEquals("코히", KanaHangulV186.transcribe("コーヒー"))
        assertEquals("교우", KanaHangulV186.transcribe("きょう"))
        assertEquals("쇼", KanaHangulV186.transcribe("しょ"))
        assertEquals("게토", KanaHangulV186.transcribe("ゲート"))
        assertEquals("스미마센", KanaHangulV186.transcribe("すみません"))
        assertTrue(KanaHangulV186.hasHangulReading("아리가토"))
        assertFalse(KanaHangulV186.hasHangulReading("123?"))
    }

    @Test fun `v1_8_6 ⑨ 한자 독음 경량 보강 - 일본어 · 한자 있을 때만 · 요청 JSON · 응답 파싱`() {
        assertTrue(KanaHangulV186.containsKanji("予約しました"))
        assertFalse(KanaHangulV186.containsKanji("ありがとう"))
        assertTrue("ja + 한자 → 보강 필요", KanaHangulV186.needsReadingHint("予約しましたか？", "ja"))
        assertFalse("가나만 있으면 보강 불필요", KanaHangulV186.needsReadingHint("ありがとう", "ja"))
        assertFalse("일본어가 아니면 보강하지 않는다", KanaHangulV186.needsReadingHint("予約しました", "en"))
        assertTrue(KanaHangulV186.needsReadingHint("予約しました", "ja-JP"))

        val body = KanaHangulV186.buildReadingRequestJson("予約しましたか？")
        assertTrue(body.contains("contents"))
        assertTrue(body.contains("予約しましたか？"))
        // 가나 즉시 변환본(한자는 남는다)
        assertEquals("予約시마시타카？", KanaHangulV186.transcribe("予約しましたか？"))

        val gemini = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"요야쿠시마시타카?\"}]}}]}"
        assertEquals("요야쿠시마시타카?", KanaHangulV186.parseReadingText(gemini))
        assertEquals("빈 응답", "", KanaHangulV186.parseReadingText("not json"))
        assertEquals("", KanaHangulV186.parseReadingText("{}"))
        assertEquals("후리가나 아닌 라틴은 거부", "", KanaHangulV186.parseReadingText("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"yoyaku\"}]}}]}"))
    }
}
