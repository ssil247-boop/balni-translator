package com.balni.translator.shared

import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.fallback.FallbackPolicy
import com.balni.translator.shared.fallback.TranslationLane
import com.balni.translator.shared.usage.DailyUsage
import com.balni.translator.shared.usage.UsageMeter
import com.balni.translator.shared.usage.UsageTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class UsageAndFallbackTest {

    /** 2026-12-21 12:00 KST (03:00 UTC) — PT 로는 2026-12-20 19:00 (PST) */
    private fun kst(year: Int, month: Int, day: Int, hour: Int, min: Int = 0): Long {
        val c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Seoul"))
        c.set(year, month - 1, day, hour, min, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    @Test fun `태평양 자정 경계 - 한국 17시에 날짜가 바뀐다 (겨울 PST)`() {
        val before = kst(2026, 12, 22, 16, 59)
        val after = kst(2026, 12, 22, 17, 0)
        assertEquals("2026-12-21", UsageMeter.pacificDayKey(before))
        assertEquals("2026-12-22", UsageMeter.pacificDayKey(after))
        assertTrue(UsageMeter.msUntilPacificMidnight(before) in 1..60_000L)
    }

    @Test fun `무료 한도 - Flash-Lite 500 · Flash 20`() {
        val t = UsageTracker()
        val now = kst(2026, 12, 21, 12)
        assertEquals(500, t.limit("gemini-3.5-flash-lite"))
        assertEquals(20, t.limit("gemini-3.8-flash"))
        assertEquals(500, t.remaining(now, "gemini-3.5-flash-lite"))
        t.record(now, "gemini-3.5-flash-lite", 1360, 70)
        assertEquals(499, t.remaining(now, "gemini-3.5-flash-lite"))
        assertEquals(1, t.current(now).requests)
    }

    @Test fun `80 퍼센트 경고와 한도 소진`() {
        val t = UsageTracker()
        val now = kst(2026, 12, 21, 12)
        repeat(399) { t.record(now, "gemini-3.5-flash-lite", 100, 10) }
        assertFalse(t.shouldWarn(now, "gemini-3.5-flash-lite"))
        assertEquals("", t.warningText(now, "gemini-3.5-flash-lite"))
        t.record(now, "gemini-3.5-flash-lite", 100, 10) // 400
        assertTrue(t.shouldWarn(now, "gemini-3.5-flash-lite"))
        assertTrue(t.warningText(now, "gemini-3.5-flash-lite").contains("80%"))
        assertFalse(t.isExhausted(now, "gemini-3.5-flash-lite"))
        repeat(100) { t.record(now, "gemini-3.5-flash-lite", 100, 10) }
        assertTrue(t.isExhausted(now, "gemini-3.5-flash-lite"))
        assertEquals(0, t.remaining(now, "gemini-3.5-flash-lite"))
        assertTrue(t.warningText(now, "gemini-3.5-flash-lite").contains("다 썼어요"))
    }

    @Test fun `날짜가 바뀌면 사용량이 0으로 돌아간다`() {
        val t = UsageTracker()
        val before = kst(2026, 12, 22, 16, 0)
        val after = kst(2026, 12, 22, 17, 1)
        repeat(10) { t.record(before, "gemini-3.5-flash-lite", 100, 10) }
        assertEquals(10, t.current(before).requests)
        assertEquals(0, t.current(after).requests)
        assertEquals(500, t.remaining(after, "gemini-3.5-flash-lite"))
    }

    @Test fun `턴당 비용 어림 - Flash-Lite 약 0_8원`() {
        val krw = UsageMeter.typicalTurnCostKrw("gemini-3.5-flash-lite")
        assertTrue("턴당 비용: $krw", krw in 0.7..0.95)
        assertEquals("약 0.8원", UsageMeter.formatKrw(krw))
        val flash = UsageMeter.typicalTurnCostKrw("gemini-3.8-flash")
        assertTrue(flash > krw * 2.0)
        assertEquals(1340L, UsageMeter.estimateInputTokens(4.0))
        assertEquals(70L, UsageMeter.estimateOutputTokens("가".repeat(105)))
        assertEquals(0.026, UsageMeter.estimateCostUsd(86_667, 0, "gemini-3.5-flash-lite"), 0.0005)
    }

    @Test fun `배지 문구 - 오늘 횟수 · 설정 사용량(추정치)`() {
        val t = UsageTracker(DailyUsage(dayKey = "2026-12-21"))
        val now = kst(2026, 12, 21, 12)
        val badge = t.badgeText(now, "gemini-3.5-flash-lite")
        assertEquals("오늘 0번 사용 (500번까지)", badge)
        repeat(42) { t.record(now, "gemini-3.5-flash-lite", 1360, 70) }
        val b2 = t.badgeText(now, "gemini-3.5-flash-lite")
        assertEquals("오늘 42번 사용 (500번까지)", b2)
        val report = t.usageReportText(now, "gemini-3.5-flash-lite")
        assertTrue(report.contains("이번 달 호출 42회"))
        assertTrue(report.contains("입력 ${1360L * 42} 토큰"))
        assertTrue(report.contains("추정치"))
        assertTrue(report.contains("오늘 42번 / 무료 한도 500번"))
    }

    @Test fun `폴백 - 키 공란·오프라인·한도·429·503·키 오류 모두 ML Kit`() {
        val d1 = FallbackPolicy.decide(apiKeyBlank = true, targetLang = "en")
        assertEquals(TranslationLane.MLKIT, d1.lane)
        assertEquals(FallbackPolicy.KIND_NO_KEY, d1.reason)
        assertTrue(d1.userMessage.contains("ML Kit"))
        assertTrue(d1.supported)

        val d2 = FallbackPolicy.decide(online = false, targetLang = "ja")
        assertEquals(TranslationLane.MLKIT, d2.lane)
        assertEquals(FallbackPolicy.KIND_OFFLINE, d2.reason)

        val d3 = FallbackPolicy.decide(exhausted = true, targetLang = "zh", rpdLimit = 500)
        assertEquals(TranslationLane.MLKIT, d3.lane)
        assertTrue(d3.userMessage.contains("500회"))

        for (kind in listOf(
            FallbackPolicy.KIND_RATE_LIMIT, FallbackPolicy.KIND_AUTH, FallbackPolicy.KIND_SERVER,
            FallbackPolicy.KIND_TIMEOUT, FallbackPolicy.KIND_NETWORK, FallbackPolicy.KIND_EMPTY_RESPONSE,
            FallbackPolicy.KIND_BAD_REQUEST
        )) {
            val d = FallbackPolicy.decide(errorKind = kind, targetLang = "en")
            assertEquals("$kind → ML Kit", TranslationLane.MLKIT, d.lane)
            assertEquals(kind, d.reason)
        }
        val ok = FallbackPolicy.decide(errorKind = null, targetLang = "en")
        assertEquals(TranslationLane.GEMINI, ok.lane)
        assertEquals("OK", ok.reason)
    }

    @Test fun `폴백 - ML Kit 미지원 언어는 지원 안내`() {
        assertTrue(FallbackPolicy.supportsMlKit("en"))
        assertTrue(FallbackPolicy.supportsMlKit("ja-JP"))
        assertTrue(FallbackPolicy.supportsMlKit("zh"))
        assertFalse(FallbackPolicy.supportsMlKit("th"))
        val d = FallbackPolicy.decide(apiKeyBlank = true, targetLang = "th")
        assertEquals(TranslationLane.MLKIT, d.lane)
        assertFalse(d.supported)
        assertTrue(d.userMessage.contains("영어/일본어/중국어"))
        assertTrue(FallbackPolicy.mlKitNotice("en", Direction.KO_TO_TARGET).contains("한글 발음은 온라인"))
        assertTrue(FallbackPolicy.mlKitNotice("th", Direction.TARGET_TO_KO).contains("미지원"))
    }
}
