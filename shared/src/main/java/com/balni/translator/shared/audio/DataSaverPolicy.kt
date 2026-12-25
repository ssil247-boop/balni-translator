package com.balni.translator.shared.audio

import java.util.Locale

/**
 * v1.5-DATA-SAVER-01 — 로밍·데이터 절약 감지 + **텍스트 우선 모드**.
 *
 *  · `NET_CAPABILITY_NOT_METERED` 가 없거나(`metered=true`) `TelephonyManager.isNetworkRoaming` 이면 데이터 절약을 제안한다.
 *  · 절약 모드에서는 (a) 온디바이스 STT 로 받아쓴 **글자만** Gemini 로 보내고(음성 WAV ≈ 0.8~1.0MB 대신 ≈ 1KB),
 *    STT 를 쓸 수 없을 때만 음성을 보낸다. (b) 발화 25초 → 15초 상한. (c) 타임아웃 재시도 때 같은 WAV 를 다시 보내지 않는다(1회 전송).
 *  · byte estimate indicator — 폰 카드에 `이번 발화 전송량 약 0.9 KB (음성 1.1 MB 대신)` 를 보여 준다.
 */
data class NetInfo(
    val hasInternet: Boolean = false,
    val validated: Boolean = false,
    val metered: Boolean = true,
    val roaming: Boolean = false
)

object DataSaverPolicy {

    const val AUDIO_BYTES_PER_MS = 32L   // 16kHz × 16bit × 모노
    const val WAV_HEADER_BYTES = 44L
    const val BASE64_RATIO = 1.37
    const val MAX_UTTERANCE_MS_DEFAULT = 25_000
    const val MAX_UTTERANCE_MS_SAVER = 15_000
    const val PROMPT_OVERHEAD_BYTES = 900L

    fun shouldSuggest(info: NetInfo): Boolean {
        if (!info.hasInternet) return false
        return info.roaming || info.metered
    }

    fun suggestionText(info: NetInfo): String = when {
        info.roaming -> "로밍망입니다 — 데이터 절약을 켜면 음성(약 1MB) 대신 글자(약 1KB)로 보냅니다"
        info.metered && info.hasInternet -> "데이터 요금망입니다 — 데이터 절약을 켜면 음성 대신 글자로 보냅니다"
        else -> ""
    }

    /** 16kHz 16bit 모노 PCM → WAV 바이트 */
    fun wavBytes(audioSec: Double): Long = (audioSec.coerceAtLeast(0.0) * AUDIO_BYTES_PER_MS * 1000.0 / 1000.0).toLong().let {
        (audioSec.coerceAtLeast(0.0) * 1000.0 * AUDIO_BYTES_PER_MS).toLong() + WAV_HEADER_BYTES
    }

    /** Base64 로 감싼 실제 업로드 어림 바이트 */
    fun uploadBytes(audioSec: Double): Long = (wavBytes(audioSec) * BASE64_RATIO).toLong()

    /** 글자만 보낼 때 업로드 어림 바이트 */
    fun textUploadBytes(text: String): Long = (text.length.toLong() * 3L + PROMPT_OVERHEAD_BYTES)

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1_000_000L -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
        bytes >= 1_000L -> String.format(Locale.US, "%.1f KB", bytes / 1_000.0)
        else -> "$bytes B"
    }

    /** 폰 카드 한 줄 — 이번 발화가 글자로 가는지 음성으로 가는지와 예상 바이트 */
    fun estimateLine(audioSec: Double, textFirst: Boolean, textLen: Int = 0): String =
        if (textFirst) "데이터 절약 · 이번 발화 전송량 약 ${formatBytes(textUploadBytes("가".repeat(textLen.coerceAtLeast(4))))} (음성 ${formatBytes(uploadBytes(audioSec))} 대신)"
        else "데이터 절약 켜짐 · 음성 ${formatBytes(uploadBytes(audioSec))} 전송 (1회만 — 같은 음성 재전송 안 함)"

    fun maxUtteranceMs(dataSaverOn: Boolean, base: Int): Int =
        if (dataSaverOn) minOf(base, MAX_UTTERANCE_MS_SAVER) else base

    /** 데이터 절약 중에는 타임아웃·네트워크 실패 때 같은 WAV 를 다시 보내지 않는다(1회) */
    fun maxAttempts(dataSaverOn: Boolean): Int = if (dataSaverOn) 1 else 3
}
