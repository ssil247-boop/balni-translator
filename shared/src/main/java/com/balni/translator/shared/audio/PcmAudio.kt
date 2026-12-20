package com.balni.translator.shared.audio

import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * 16kHz 모노 PCM(16bit little-endian) 도우미 — 순수 Kotlin/JVM.
 *
 * · [wav] — Gemini `inlineData`(`audio/wav`)로 보낼 WAV 바이트 만들기(헤더 44바이트).
 * · [rms] — 프레임 음량(0~32767) — VAD 문턱값 비교.
 * · [VadDetector] — 발화 종료 판정: 발화 중 무음 **0.7초**가 이어지면 종료, 최소 발화 0.4초, 최대 12초.
 *   (문서의 "0.7초 무음 + 문장 끝 신호 + 최대 2.0초" 권장을 턴 방식에 맞춰 0.7초/최대 12초로 적용)
 */
object PcmAudio {

    const val DEFAULT_SAMPLE_RATE = 16000
    const val BYTES_PER_MS = 32 // 16kHz * 2bytes / 1000ms

    fun rms(pcm: ByteArray, offset: Int = 0, length: Int = pcm.size - offset): Double {
        if (length < 2) return 0.0
        val n = length / 2
        var sum = 0.0
        var i = offset
        val end = offset + n * 2
        while (i + 1 < end) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val s = (hi shl 8) or lo
            sum += s.toDouble() * s.toDouble()
            i += 2
        }
        return sqrt(sum / n)
    }

    /** 44바이트 WAV 헤더 + PCM */
    fun wav(pcm: ByteArray, sampleRate: Int = DEFAULT_SAMPLE_RATE, channels: Int = 1, bitsPerSample: Int = 16): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = pcm.size
        val totalSize = dataSize + 36
        val out = ByteArrayOutputStream(44 + dataSize)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(le32(totalSize))
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        out.write(le32(16))
        out.write(le16(1)) // PCM
        out.write(le16(channels))
        out.write(le32(sampleRate))
        out.write(le32(byteRate))
        out.write(le16(blockAlign))
        out.write(le16(bitsPerSample))
        out.write("data".toByteArray(Charsets.US_ASCII))
        out.write(le32(dataSize))
        out.write(pcm)
        return out.toByteArray()
    }

    private fun le32(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte(), ((v ushr 16) and 0xFF).toByte(), ((v ushr 24) and 0xFF).toByte())
    private fun le16(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte())

    /** ms 길이의 무음 PCM 추가(발화 앞뒤 여백용) */
    fun silenceMs(ms: Int, sampleRate: Int = DEFAULT_SAMPLE_RATE): ByteArray = ByteArray((sampleRate / 1000 * ms * 2).coerceAtLeast(0))
}

/**
 * 발화 종료 판정기 — 프레임(20~100ms) 단위 RMS 를 받아 이벤트를 돌려준다.
 *  · 발화 시작: RMS ≥ [thresholdRms] (배경 소음 아래는 무시)
 *  · 발화 종료: 발화 시작 뒤 무음이 [endSilenceMs] 이어질 때 (최소 발화 [minSpeechMs] 이상)
 *  · 최대 [maxUtteranceMs] 에서 강제 종료
 */
class VadDetector(
    val thresholdRms: Double = 520.0,
    val endSilenceMs: Int = 700,
    val minSpeechMs: Int = 400,
    val maxUtteranceMs: Int = 12_000
) {
    enum class Event { NONE, SPEECH_START, UTTERANCE_END, TOO_LONG }

    var speaking: Boolean = false
        private set
    private var speechMs = 0
    private var silenceMs = 0
    private var totalMs = 0

    fun reset() {
        speaking = false
        speechMs = 0
        silenceMs = 0
        totalMs = 0
    }

    fun onFrame(rms: Double, frameMs: Int): Event {
        val voiced = rms >= thresholdRms
        if (!speaking) {
            if (!voiced) return Event.NONE
            speaking = true
            speechMs = frameMs
            silenceMs = 0
            totalMs = frameMs
            return Event.SPEECH_START
        }
        totalMs += frameMs
        if (voiced) {
            speechMs += frameMs
            silenceMs = 0
        } else {
            silenceMs += frameMs
        }
        if (totalMs >= maxUtteranceMs) {
            reset()
            return Event.TOO_LONG
        }
        if (silenceMs >= endSilenceMs && speechMs >= minSpeechMs) {
            reset()
            return Event.UTTERANCE_END
        }
        // 발화가 너무 짧고 무음이 길면(맞장구·소음) 조용히 초기화
        if (speechMs < minSpeechMs && silenceMs >= endSilenceMs) {
            reset()
            return Event.NONE
        }
        return Event.NONE
    }
}
