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

    fun vadParams(key: String?, lang: String? = null): VadParams {
        // v1.7.4-SOFT-VOICE-GAIN-THRESHOLD-01: 문턱 하한 max(70~90, 소음 바닥 × 1.9) · minSpeech 150ms("Yes" 같은 짧은 대답)
        val base = if (normalize(key) == WIDE) {
            VadParams(baseThresholdRms = 70.0, noiseMultiplier = 1.9, endSilenceMs = 1_100, minSpeechMs = 150, maxUtteranceMs = 30_000)
        } else {
            VadParams(baseThresholdRms = 90.0, noiseMultiplier = 1.9, endSilenceMs = 700, minSpeechMs = 150, maxUtteranceMs = 25_000)
        }
        // v1.7.2-GERMAN-LONG-SPLIT-FIX-01: 독일어·일본어는 문장이 길고 복합어가 많아 종료 무음 1.1초로 늘린다
        return if (isLongClauseLang(lang)) base.copy(endSilenceMs = maxOf(base.endSilenceMs, LONG_CLAUSE_SILENCE_MS)) else base
    }

    const val LONG_CLAUSE_SILENCE_MS = 1_100

    /** 독일어(de)·일본어(ja) — 최소 분할을 8~10초로 늘리고 종료 무음을 1.1초로 */
    fun isLongClauseLang(lang: String?): Boolean {
        val base = com.balni.translator.shared.lang.LangRegistry.baseCode(lang).lowercase(java.util.Locale.ROOT)
        return base == "de" || base == "ja"
    }

    /** 언어별 청커(중간 분할) 파라미터 — (최소 분할 ms, 최대 강제 분할 ms)
     *  v1.8 #4 `v1.7.4-SIMULTANEOUS-STREAM-A-01`: 1:1·주변 전체는 짧은 슬라이딩 구간(1.5초~4초) — de·ja 8.5초 규칙은 그대로 유지 */
    fun chunkParams(lang: String?): Pair<Int, Int> = if (isLongClauseLang(lang)) 8_500 to 12_000 else 1_500 to 4_000

    /** v1.8: 언어별 청커 전체 설정(최소·dip·비율·최대) — `SimultaneousStreamPolicy.chunkSpec` 위임 */
    fun chunkSpec(lang: String?): com.balni.translator.shared.v18.SimultaneousStreamPolicy.ChunkSpec =
        com.balni.translator.shared.v18.SimultaneousStreamPolicy.chunkSpec(lang)

    /** 읽기 잠금을 30초 상한으로 자른다 */
    fun capReadingLockMs(ms: Long): Long = ms.coerceIn(2_500L, READING_LOCK_CAP_MS)
}
