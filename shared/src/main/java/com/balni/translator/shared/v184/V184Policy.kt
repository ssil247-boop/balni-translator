package com.balni.translator.shared.v184

import com.balni.translator.shared.MiniJson

/**
 * v1.8.4 (`versionCode 17`) 정책 — 순수 Kotlin/JVM.
 *
 *  ① `v1.8.4-LIVE-SETUP-FIRST-GATE-01` — [LiveSetupOrderPolicy]: Gemini Live WebSocket 스트림의
 *     **첫 프레임은 반드시 `setup`(OP_TEXT · FIN · 마스킹)** 이어야 하고, `setup` 을 실제로 쓴 뒤에만 `out` 을 열며,
 *     `setupComplete` 를 받기 전에는 `feedAudio` 오디오 프레임을 **한 건도** 보내지 않는다.
 *     (실기기 100% 확정: `1007: First message in the stream must be a setup message` — 마이크 스레드가 setup 보다 먼저
 *      realtimeInput.audio 를 보내던 레이스 버그)
 *  ② `v1.8.4-GLASSES-PERIODIC-REDRAW-01` — [HudPeriodicRedrawPolicy]: 안경 HudView 가 화면에 붙어 있고
 *     잠들지 않았을 때만 700ms(500~1000ms 범위) 간격으로 주기적으로 `postInvalidate()` 한다.
 */
object LiveSetupOrderPolicy {
    /** 클라이언트 첫 프레임 첫 바이트 — FIN=1(0x80) | OP_TEXT(0x1) = 0x81 */
    const val FIRST_BYTE_FIN_TEXT = 0x81
    /** 두 번째 바이트의 마스킹 비트(클라이언트 → 서버 프레임은 항상 마스킹) */
    const val MASK_BIT = 0x80

    data class FrameInspection(
        val firstByte: Int,
        val maskBitSet: Boolean,
        val payload: ByteArray,
        val json: String,
        val topLevelKeys: List<String>
    ) {
        val isFinText: Boolean get() = firstByte == FIRST_BYTE_FIN_TEXT
        val isSetupMessage: Boolean get() = topLevelKeys == listOf("setup")
        val isValidSetupFirstFrame: Boolean get() = isFinText && maskBitSet && isSetupMessage
    }

    /**
     * v1.8.4 `LIVE-SETUP-FIRST-GATE-01`: 오디오를 보내도 되는가 —
     *  · `running` 이고
     *  · `setup` 프레임을 소켓에 실제로 다 쓴 뒤(`setupSent`) 이고
     *  · 서버가 `setupComplete` 를 돌려준 뒤(`setupComplete`) 에만 true.
     * 셋 중 하나라도 false면 `feedAudio` 는 프레임을 **0건** 보낸다.
     */
    fun canSendAudio(running: Boolean, setupSent: Boolean, setupComplete: Boolean): Boolean =
        running && setupSent && setupComplete

    /** 클라이언트가 보낸(마스킹된) WebSocket 프레임 바이트를 풀어 헤더·payload·JSON 최상위 키를 검사한다 */
    fun inspectClientFrame(frame: ByteArray): FrameInspection {
        if (frame.size < 6) return FrameInspection(0, false, ByteArray(0), "", emptyList())
        val first = frame[0].toInt() and 0xFF
        val second = frame[1].toInt() and 0xFF
        val masked = (second and MASK_BIT) != 0
        var len = second and 0x7F
        var pos = 2
        if (len == 126) {
            if (frame.size < pos + 2) return FrameInspection(first, masked, ByteArray(0), "", emptyList())
            len = ((frame[pos].toInt() and 0xFF) shl 8) or (frame[pos + 1].toInt() and 0xFF)
            pos += 2
        } else if (len == 127) {
            if (frame.size < pos + 8) return FrameInspection(first, masked, ByteArray(0), "", emptyList())
            var l = 0L
            for (i in 0 until 8) l = (l shl 8) or (frame[pos + i].toLong() and 0xFF)
            if (l < 0L || l > 16_000_000L) return FrameInspection(first, masked, ByteArray(0), "", emptyList())
            len = l.toInt()
            pos += 8
        }
        if (!masked) {
            if (frame.size < pos + len) return FrameInspection(first, false, ByteArray(0), "", emptyList())
            val payload = frame.copyOfRange(pos, pos + len)
            val json = String(payload, Charsets.UTF_8)
            return FrameInspection(first, false, payload, json, topLevelKeysOf(json))
        }
        if (frame.size < pos + 4 + len) return FrameInspection(first, masked, ByteArray(0), "", emptyList())
        val mask = frame.copyOfRange(pos, pos + 4)
        pos += 4
        val payload = ByteArray(len)
        for (i in 0 until len) payload[i] = (frame[pos + i].toInt() xor mask[i and 3].toInt()).toByte()
        val json = String(payload, Charsets.UTF_8)
        return FrameInspection(first, masked, payload, json, topLevelKeysOf(json))
    }

    /** JSON 문자열의 최상위 키 목록 — 파싱 실패하면 빈 목록 */
    fun topLevelKeysOf(json: String): List<String> =
        runCatching { MiniJson.parseObject(json)?.keys?.toList() }.getOrNull() ?: emptyList()

    /** 첫 프레임 바이트가 유효한 `setup` 프레임인가 (0x81 · 마스킹 비트 · 최상위 키가 정확히 `setup`) */
    fun isValidSetupFirstFrame(frame: ByteArray): Boolean = inspectClientFrame(frame).isValidSetupFirstFrame
}

object HudPeriodicRedrawPolicy {
    /** 주기적 갱신 간격 — 500~1000ms 범위 안 (배터리 부담 최소화) */
    const val INTERVAL_MS = 700L
    const val MIN_INTERVAL_MS = 500L
    const val MAX_INTERVAL_MS = 1000L
    /**
     * v1.8.5 `GLASSES-GREEN-NOISE-NEXT-CHECK-01` (D5): v1.8.4 에서 700ms 주기 `postInvalidate()` 를 켰으나
     * 옅은 녹색 지글지글에 변화가 없었다. `Balni 내비` 는 주기 갱신을 하지 않으므로 내비와 1:1 로 **기본 끔**.
     */
    const val ENABLED = false

    /** 화면에 붙어 있고(`attached`) 잠들지 않았고(`allowed`) 주기 갱신이 켜져 있을 때만 다시 그린다 */
    fun shouldRedraw(attached: Boolean, allowed: Boolean): Boolean = ENABLED && attached && allowed

    fun nextDelayMs(): Long = INTERVAL_MS
}
