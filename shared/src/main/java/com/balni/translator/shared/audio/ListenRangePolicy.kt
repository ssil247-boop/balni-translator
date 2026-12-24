package com.balni.translator.shared.audio

/**
 * v1.4 #19 — 듣기 범위 프리셋 (`앞사람 1:1` vs `주변 전체`).
 *
 * 폰 마이크 단독으로는 방향 빔포밍을 할 수 없다. 그래서 프리셋은 VAD 문턱·발화 종료 대기·최대 발화 길이를 바꾼다.
 *  · `one`  — 앞사람 1:1: 주변 소음에 덜 반응(문턱 높게), 짧은 무음(0.7초)에도 발화 종료 → 응답 빠름.
 *  · `wide` — 주변 전체(안내방송·테이블): 문턱 낮게, 발화 종료 대기 길게(1.1초), 최대 발화 30초.
 *  · 읽기 잠금 상한은 어느 모드에서도 [READING_LOCK_CAP_MS] 30초.
 *  · 모드 이름은 평문 그대로 — 개발 용어를 쓰지 않는다.
 */
object ListenRangePolicy {

    const val ONE = "one"
    const val WIDE = "wide"
    const val READING_LOCK_CAP_MS = 30_000L

    data class VadParams(
        val baseThresholdRms: Double,
        val noiseMultiplier: Double,
        val endSilenceMs: Int,
        val minSpeechMs: Int,
        val maxUtteranceMs: Int
    )

    fun normalize(key: String?): String = if (key == WIDE) WIDE else ONE

    fun label(key: String?): String = if (normalize(key) == WIDE) "주변 전체" else "앞사람 1:1"

    fun chipLabel(key: String?): String = if (normalize(key) == WIDE) "주변 전체 (안내방송·테이블)" else "앞사람 1:1 (기본)"

    fun note(key: String?): String = if (normalize(key) == WIDE) {
        "주변 전체 — 문턱을 낮추고 발화 종료 대기(1.1초)·최대 길이(30초)를 늘립니다. 안내방송·여러 사람이 있는 테이블에."
    } else {
        "앞사람 1:1 — 주변 소음에 덜 반응하고 짧은 무음(0.7초)에 발화를 끝내 응답이 빠릅니다."
    }

    fun vadParams(key: String?): VadParams = if (normalize(key) == WIDE) {
        VadParams(baseThresholdRms = 180.0, noiseMultiplier = 1.8, endSilenceMs = 1_100, minSpeechMs = 200, maxUtteranceMs = 30_000)
    } else {
        VadParams(baseThresholdRms = 250.0, noiseMultiplier = 2.2, endSilenceMs = 700, minSpeechMs = 200, maxUtteranceMs = 25_000)
    }

    /** 읽기 잠금을 30초 상한으로 자른다 */
    fun capReadingLockMs(ms: Long): Long = ms.coerceIn(2_500L, READING_LOCK_CAP_MS)
}
