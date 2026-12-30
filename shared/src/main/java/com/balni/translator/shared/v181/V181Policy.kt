package com.balni.translator.shared.v181

/**
 * v1.8.1 (`versionCode 14`) 정책 — 순수 Kotlin/JVM.
 *
 *  ① `v1.8.1-STOP-FLUSH-TTS-QUEUE-01` — [TtsQueueTtlPolicy]: 정지·세션 세대 변경 시 대기 TTS 큐·지연 콜백을
 *     에포크(utteranceId)로 즉시 무효화하고, 생성 시각 기준 TTL 을 넘긴 문장은 재생하지 않고 버린다.
 *  ② `v1.8.1-GEMINI-LIVE-SETUP-FIX-01` — [LiveSetupSchemaPolicy]: `gemini-4-live-translate` 공식 setup 스키마
 *     (setup 최상위 전사 설정 · generationConfig.translationConfig · realtimeInputConfig 없음) 고정.
 *  ③ `v1.8.1-GLASSES-SIGNAL-NOISE-PARITY-01` — [GlassesNaviParityPolicy]: 내비와 1:1 맞춘 4가지
 *     (기본 밝기 패스스루 · super.onDraw 먼저 · minSdk 28 · 비축소 빌드) 값을 한 곳에서 고정.
 */
object TtsQueueTtlPolicy {
    /** 대기 문장이 이보다 오래되면 버린다 — 뒤늦은 버스트 재생 방지 */
    const val TTL_MS = 10_000L

    /** 생성 시각(ms)이 유효하고 지금이 TTL 을 넘겼는가 */
    fun isStale(createdAtMs: Long, nowMs: Long, ttlMs: Long = TTL_MS): Boolean =
        createdAtMs > 0L && nowMs > 0L && nowMs - createdAtMs > ttlMs

    /** 세션 세대(에포크)가 붙은 발화 ID — 예: `utt-3-17` */
    fun utteranceId(epoch: Int, seq: Int): String = "utt-$epoch-$seq"

    /** 발화 ID 에서 에포크를 읽는다 — 형식이 다르면 -1 */
    fun epochOf(utteranceId: String?): Int {
        val parts = utteranceId?.split("-") ?: return -1
        if (parts.size != 3 || parts[0] != "utt") return -1
        return parts[1].toIntOrNull() ?: -1
    }

    /** 정지·세대 변경 뒤 늦게 도착한 콜백인가 — 에포크가 다르면 무시 */
    fun isCurrentEpoch(utteranceId: String?, epoch: Int): Boolean = epochOf(utteranceId) == epoch

    /**
     * 지금 이 TTS 요청을 실제로 재생해야 하는가 —
     * 세션 살아 있음 · 세대 일치 · TTL 미초과 를 모두 만족할 때만.
     */
    fun shouldPlay(
        createdAtMs: Long,
        nowMs: Long,
        sessionActive: Boolean,
        epochMatches: Boolean,
        ttlMs: Long = TTL_MS
    ): Boolean = sessionActive && epochMatches && !isStale(createdAtMs, nowMs, ttlMs)
}

object LiveSetupSchemaPolicy {
    /** setup 최상위에 있어야 하는 전사 설정 키 */
    val SETUP_TOP_LEVEL_KEYS = listOf("model", "systemInstruction", "inputAudioTranscription", "outputAudioTranscription", "generationConfig")

    /** generationConfig 안에 있어야 하는 키 */
    val GENERATION_CONFIG_KEYS = listOf("responseModalities", "translationConfig")

    /** gemini-4-live-translate 에서 쓰지 않는(에이전트용) 키 — setup 어디에도 없어야 한다 */
    const val FORBIDDEN_KEY = "realtimeInputConfig"

    /** 공식 문서의 setup 예시에 있는 최소 필수 키인가(단순 목록 검사) */
    fun hasAllRequiredSetupKeys(keys: Set<String>): Boolean = SETUP_TOP_LEVEL_KEYS.all { keys.contains(it) }
}

object GlassesNaviParityPolicy {
    /** Balni 내비(rokid-maps) 안경 앱과 맞춘 값 */
    const val NAVI_MIN_SDK = 28
    const val NAVI_GLASSES_MINIFY = false

    /**
     * 밝기 프리셋(저전력 0.2 · 야외 1.0)을 지금 얹어야 하는가 —
     * 저전력·야외일 때만. 기본에서는 내비처럼 시스템 기본 밝기 그대로.
     * v1.8.5 `GLASSES-GREEN-NOISE-NEXT-CHECK-01` (H1): **수면(잠듦)은 프리셋에서 빠졌다** — 무음 9초 뒤 0.02 로 내려가던
     * 유일한 밝기 격차를 제거(내비는 잠그지 않고 0.40 아래로 안 내려간다).
     */
    fun shouldApplyPresets(sleeping: Boolean, lowBattery: Boolean, outdoor: Boolean): Boolean =
        lowBattery || outdoor

    /** HudView.onDraw 에서 super.onDraw 가 배경 drawRect 보다 먼저인가 */
    fun isSuperOnDrawFirst(superIndex: Int, drawRectIndex: Int): Boolean =
        superIndex >= 0 && drawRectIndex >= 0 && superIndex < drawRectIndex
}
