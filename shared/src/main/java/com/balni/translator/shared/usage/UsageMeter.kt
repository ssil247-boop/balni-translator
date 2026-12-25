package com.balni.translator.shared.usage

import com.balni.translator.shared.engine.GeminiModelPolicy
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * 무료 한도(RPD) · 원화 비용 미터 — 순수 Kotlin/JVM.
 *
 *  · Gemini 무료 한도는 태평양 자정에 초기화된다(한국 시간 16~17시). [pacificDayKey] 로 날짜를 나눈다.
 *  · 무료 `gemini-3.5-flash-lite` 는 **500 RPD**(하루 약 250회 주고받기), `gemini-3.8-flash` 는 **20 RPD**.
 *    80%([WARN_RATIO])에서 경고, 100%에서 초과 → 오프라인(ML Kit) 폴백 안내.
 *  · 비용 어림(2026-12-21 공식 가격표): 오디오 25토큰/초 · 시스템 프롬프트·스키마·컨텍스트 약 1,240토큰(리포트 1,360토큰 기준) · 출력 약 70토큰 → Flash-Lite 턴당 **약 0.8원**.
 *  · 키·대화 원문은 저장하지 않는다 — 날짜·횟수·토큰 합계만 센다.
 */
data class DailyUsage(
    val dayKey: String = "",
    val requests: Int = 0,
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val lastModel: String = GeminiModelPolicy.DEFAULT_MODEL,
    /** v1.2: 이번 달 누적 (같은 달의 날짜가 바뀌어도 유지) */
    val monthKey: String = "",
    val monthRequests: Int = 0,
    val monthInputTokens: Long = 0L,
    val monthOutputTokens: Long = 0L
) {
    val estimatedCostUsd: Double get() = UsageMeter.estimateCostUsd(inputTokens, outputTokens, lastModel)
    val estimatedCostKrw: Double get() = estimatedCostUsd * UsageMeter.KRW_PER_USD
    val monthEstimatedCostKrw: Double get() = UsageMeter.estimateCostKrw(monthInputTokens, monthOutputTokens, lastModel)
}

object UsageMeter {

    const val WARN_RATIO = 0.80
    const val KRW_PER_USD = 1400.0
    const val AUDIO_TOKENS_PER_SEC = 25.0
    const val PROMPT_OVERHEAD_TOKENS = 1240
    const val TYPICAL_OUTPUT_TOKENS = 70

    private val DAY_FORMAT = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("America/Los_Angeles")
    }

    /** 태평양 시간(PT) 기준 날짜 키 — 무료 한도 초기화 경계 */
    fun pacificDayKey(nowMs: Long): String = synchronized(DAY_FORMAT) { DAY_FORMAT.format(Date(nowMs)) }

    /** 지금 PT 시각이 속한 날짜가 끝나기까지 남은 ms (한국어 안내용 아님, 테스트용) */
    fun msUntilPacificMidnight(nowMs: Long): Long {
        val tz = TimeZone.getTimeZone("America/Los_Angeles")
        val cal = Calendar.getInstance(tz, Locale.US).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis - nowMs
    }

    fun estimateInputTokens(audioSec: Double, promptChars: Int = 0, contextChars: Int = 0): Long =
        (audioSec.coerceAtLeast(0.0) * AUDIO_TOKENS_PER_SEC).toLong() +
            PROMPT_OVERHEAD_TOKENS +
            (promptChars / 3).toLong() + (contextChars / 3).toLong()

    fun estimateOutputTokens(text: String): Long =
        (text.length / 1.5).toLong().coerceAtLeast(16L)

    fun estimateCostUsd(inputTokens: Long, outputTokens: Long, modelId: String?): Double {
        val price = GeminiModelPolicy.priceUsdPerMillion(modelId)
        return inputTokens * price[0] / 1_000_000.0 + outputTokens * price[1] / 1_000_000.0
    }

    fun estimateCostKrw(inputTokens: Long, outputTokens: Long, modelId: String?): Double =
        estimateCostUsd(inputTokens, outputTokens, modelId) * KRW_PER_USD

    /** 한 턴(발화 4초 · 출력 70토큰)의 어림 비용(원) — Flash-Lite 약 0.8원 */
    fun typicalTurnCostKrw(modelId: String?): Double =
        estimateCostKrw(estimateInputTokens(4.0), TYPICAL_OUTPUT_TOKENS.toLong(), modelId)

    /** 원화 표시 — 1원 미만은 소수 첫째 자리 */
    fun formatKrw(krw: Double): String = when {
        krw <= 0.0 -> "0원"
        krw < 10.0 -> "약 ${((krw * 10).roundToInt() / 10.0)}원"
        else -> "약 ${krw.roundToInt()}원"
    }

    /** PT 기준 날짜의 달 키(yyyy-MM) */
    fun pacificMonthKey(dayKey: String): String = dayKey.take(7)

    /** v1.5-RESET-LOCAL-01: 기기 현재 시간대 기준으로 무료 한도 초기화 시각을 안내한다(고정 KST 문구 제거) */
    fun resetNote(nowMs: Long = 0L, tz: TimeZone = TimeZone.getDefault()): String {
        if (nowMs <= 0L) return "무료 사용은 오후 4~5시에 다시 채워져요."
        val remain = msUntilPacificMidnight(nowMs)
        val resetAt = nowMs + remain
        val fmt = SimpleDateFormat("a h:mm", Locale.KOREA).apply { timeZone = tz }
        val resetText = fmt.format(Date(resetAt)).replace("AM", "오전").replace("PM", "오후")
        val span = fmt.format(Date(resetAt - 60 * 60_000L)).replace("AM", "오전").replace("PM", "오후")
        return "무료 사용은 이 기기 시간으로 약 $span~$resetText 에 다시 채워져요."
    }
}

/** 하루 사용량 추적기 — 메모리(또는 SharedPreferences 스냅샷)로 날짜별 횟수·토큰만 센다 */
class UsageTracker(initial: DailyUsage = DailyUsage()) {

    var usage: DailyUsage = initial
        private set

    /** 앱 재시작 때 저장해 둔 사용량을 복원한다 */
    fun restore(saved: DailyUsage) {
        usage = saved
    }

    private fun rollover(nowMs: Long) {
        val key = UsageMeter.pacificDayKey(nowMs)
        val mKey = UsageMeter.pacificMonthKey(key)
        if (usage.dayKey != key) {
            val sameMonth = usage.monthKey == mKey
            usage = if (sameMonth) {
                usage.copy(dayKey = key, requests = 0, inputTokens = 0L, outputTokens = 0L)
            } else {
                usage.copy(
                    dayKey = key, requests = 0, inputTokens = 0L, outputTokens = 0L,
                    monthKey = mKey, monthRequests = 0, monthInputTokens = 0L, monthOutputTokens = 0L
                )
            }
        } else if (usage.monthKey != mKey) {
            usage = usage.copy(monthKey = mKey, monthRequests = 0, monthInputTokens = 0L, monthOutputTokens = 0L)
        }
    }

    fun current(nowMs: Long): DailyUsage {
        rollover(nowMs)
        return usage
    }

    fun record(nowMs: Long, modelId: String?, inputTokens: Long, outputTokens: Long): DailyUsage {
        rollover(nowMs)
        usage = usage.copy(
            requests = usage.requests + 1,
            inputTokens = usage.inputTokens + inputTokens.coerceAtLeast(0L),
            outputTokens = usage.outputTokens + outputTokens.coerceAtLeast(0L),
            lastModel = GeminiModelPolicy.normalize(modelId),
            monthRequests = usage.monthRequests + 1,
            monthInputTokens = usage.monthInputTokens + inputTokens.coerceAtLeast(0L),
            monthOutputTokens = usage.monthOutputTokens + outputTokens.coerceAtLeast(0L)
        )
        return usage
    }

    fun limit(modelId: String?): Int = GeminiModelPolicy.freeRpdLimit(modelId)

    fun remaining(nowMs: Long, modelId: String?): Int =
        (limit(modelId) - current(nowMs).requests).coerceAtLeast(0)

    fun isExhausted(nowMs: Long, modelId: String?): Boolean = remaining(nowMs, modelId) <= 0

    fun percent(nowMs: Long, modelId: String?): Int {
        val lim = limit(modelId).coerceAtLeast(1)
        return ((current(nowMs).requests * 100.0) / lim).toInt().coerceIn(0, 100)
    }

    fun shouldWarn(nowMs: Long, modelId: String?): Boolean {
        val lim = limit(modelId).coerceAtLeast(1)
        return current(nowMs).requests >= (lim * UsageMeter.WARN_RATIO).toInt()
    }

    /** 메인 배지 — `오늘 42번 사용 (500번까지)` (비용은 설정 사용량 화면에만) */
    fun badgeText(nowMs: Long, modelId: String?): String {
        val u = current(nowMs)
        val lim = limit(modelId)
        return "오늘 ${u.requests}번 사용 (${lim}번까지)"
    }

    /** 설정 사용량 카드 — 이번 달 호출·토큰·예상 비용(추정치)·오늘 무료 한도 대비 */
    fun usageReportText(nowMs: Long, modelId: String?): String {
        val u = current(nowMs)
        val lim = limit(modelId).coerceAtLeast(1)
        val pct = (u.requests * 100.0 / lim).toInt().coerceIn(0, 100)
        val cost = UsageMeter.formatKrw(u.monthEstimatedCostKrw)
        return "이번 달 호출 ${u.monthRequests}회 · 입력 ${u.monthInputTokens} 토큰 · 출력 ${u.monthOutputTokens} 토큰\n" +
            "예상 비용 $cost (추정치 — 실제 청구액과 다를 수 있음)\n" +
            "오늘 ${u.requests}번 / 무료 한도 ${lim}번 (${pct}%) · 남은 ${remaining(nowMs, modelId)}번" +
            if (shouldWarn(nowMs, modelId)) " · 무료 한도에 가까워요" else ""
    }

    /** 80% 경고 줄 — 경고 전이면 빈 문자열 */
    fun warningText(nowMs: Long, modelId: String?): String = when {
        isExhausted(nowMs, modelId) ->
            "오늘 무료 한도(${limit(modelId)}회)를 다 썼어요 — 오프라인 번역(ML Kit)으로 진행합니다. ${UsageMeter.resetNote(nowMs)}"
        shouldWarn(nowMs, modelId) ->
            "무료 한도의 ${percent(nowMs, modelId)}% 를 썼어요 — 남은 ${remaining(nowMs, modelId)}회. ${UsageMeter.resetNote(nowMs)}"
        else -> ""
    }
}
