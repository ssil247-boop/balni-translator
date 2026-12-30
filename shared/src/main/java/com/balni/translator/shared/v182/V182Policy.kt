package com.balni.translator.shared.v182

/**
 * v1.8.2 (`versionCode 15`) 정책 — 순수 Kotlin/JVM.
 *
 *  ① `v1.8.2-LIVE-AUDIO-LOW-LATENCY-01` — [LiveLowLatencyPolicy]: Live 출력 AudioTrack 버퍼를 200ms(9,600B)에서
 *     ~83ms(4,000B · 24kHz 16bit 모노)로 줄이고, 스트리밍 부분 자막 스로틀을 200ms → 80ms 최소 상한으로 낮춰
 *     "유튜브 실시간 번역처럼" 도착 즉시 자막·음성이 뜨게 한다(SPP 폭주 방지 최소 간격은 유지).
 *  ② `v1.8.2-GLASSES-BG-HARD-BLACK-01` — [HudOpaqueBlackPolicy]: 안경 HUD 바탕 순검정(`#000000`, alpha=255) 강제 계약.
 */
object LiveLowLatencyPolicy {
    /**
     * 출력 버퍼 목표 샘플 = sampleRate / 12 → 24kHz 에서 2,000샘플 = 4,000바이트 = **83ms**
     * (v1.8.1 까지: sampleRate * 2 / 5 = 9,600바이트 = 200ms)
     */
    const val BUFFER_SAMPLES_DIVISOR = 12

    /** v1.8.1 까지 쓰던 옛 버퍼 공식의 계수 (sampleRate * 2 / 5) */
    const val OLD_BUFFER_NUM = 2
    const val OLD_BUFFER_DEN = 5

    /** 목표 버퍼가 이 시간(ms)을 넘으면 실패로 본다 — "80~100ms" 기준 */
    const val MAX_TARGET_MS = 100

    /** 스트리밍 부분 자막 최소 전송 간격 (v1.7.2 의 200ms → 80ms) */
    const val PARTIAL_THROTTLE_MS = 80L

    /** 직전 버전까지 쓰던 스로틀 간격 */
    const val PREVIOUS_PARTIAL_THROTTLE_MS = 200L

    /** 16bit 모노 기준 목표 버퍼 바이트 — 24,000Hz → 4,000B */
    fun targetBufferBytes(sampleRate: Int): Int = (sampleRate.coerceAtLeast(0) / BUFFER_SAMPLES_DIVISOR) * 2

    /** 실제 AudioTrack 버퍼 — 기기의 최소 버퍼(minBuf)보다 작을 수는 없으므로 그 둘 중 큰 값 */
    fun outputBufferBytes(sampleRate: Int, minBuf: Int): Int =
        maxOf(minBuf.coerceAtLeast(0), targetBufferBytes(sampleRate))

    /** 바이트 → 재생 시간(ms). 16bit 모노 = 초당 sampleRate*2 바이트 */
    fun bufferMs(sampleRate: Int, bytes: Int): Int =
        if (sampleRate <= 0) 0 else (bytes * 1000L / (sampleRate * 2L)).toInt()

    /** v1.8.1 까지의 옛 버퍼 바이트 (회귀 비교용) */
    fun oldOutputBufferBytes(sampleRate: Int): Int =
        sampleRate.coerceAtLeast(0) * OLD_BUFFER_NUM / OLD_BUFFER_DEN

    /**
     * 스로틀에 걸려 보내지 못한 **마지막 조각**을 다시 보낼 때까지 남은 시간(ms) —
     * 창이 끝나자마자(0이면 즉시) 보낸다. 간격은 [PARTIAL_THROTTLE_MS] 를 넘지 않는다.
     */
    fun trailingDelayMs(lastSentAtMs: Long, nowMs: Long, intervalMs: Long = PARTIAL_THROTTLE_MS): Long {
        if (lastSentAtMs == Long.MIN_VALUE) return 0L
        val remain = intervalMs - (nowMs - lastSentAtMs)
        return when {
            remain <= 0L -> 0L
            remain > intervalMs -> intervalMs
            else -> remain
        }
    }
}

/** v1.8.2 `GLASSES-BG-HARD-BLACK-INVESTIGATION-01`: 안경 바탕 순검정 계약 */
object HudOpaqueBlackPolicy {
    /** 불투명 순수 검정 (alpha=255, R=G=B=0) — MicroLED 도파관 LED OFF */
    const val OPAQUE_BLACK: Int = 0xFF000000.toInt()

    /** 바탕색이 불투명 순검정인가 */
    fun isPureOpaqueBlack(argb: Int): Boolean = argb == OPAQUE_BLACK

    /** alpha 가 255 가 아닌가(합성 레이어에 비칠 수 있는 반투명 픽셀) */
    fun isTranslucent(argb: Int): Boolean = (argb ushr 24) != 0xFF

    /** 바탕으로 쓰면 안 되는 픽셀 — RGB 중 하나라도 0 보다 크면 녹색 기운이 섞인 것이다 */
    fun isBackgroundContaminated(argb: Int): Boolean = (argb and 0xFFFFFF) != 0
}
