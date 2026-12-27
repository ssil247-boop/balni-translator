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

/**
 * **소음 적응형 VAD**(v1.1 → v1.7.2 재설계) — 고정 520/800 RMS 문턱을 없앤다.
 *
 *  · v1.7.2 P0(`VAD-CONTINUOUS-SPEECH-P0-01`): **영상/말이 먼저 나오는 상태에서 번역을 시작해도 즉시 감지**한다.
 *    - 초기 [calibrationMs] 보정은 **저분산(정지된 배경 소음) 구간만** 학습한다 — 연속 음성(태블릿 영상·배경 대화)처럼
 *      에너지가 출렁이는 구간은 소음 바닥([noiseFloor])에 넣지 않는다(문턱이 목소리 위로 치솟지 않게).
 *    - 첫 [warmupFrames] 프레임은 정지/음성 판별용 통계만 모으고, 그 뒤 정지 소음이면 보정, 음성처럼 출렁이면 바로 문턱 검사.
 *    - [noiseFloor] 는 [maxNoiseFloor] 상한을 둔다 — 큰 소리가 섞여도 문턱이 무한정 올라가지 않는다.
 *  · 발화 문턱 = `max(baseThresholdRms, noiseFloor × noiseMultiplier)` — 조용한 곳의 속삭임(320)은 잡고,
 *    시끄러운 곳의 배경 소음(650)은 배경으로 남긴다.
 *  · 말이 없을 때는 정지(저분산) 구간에서만 [noiseFloor] 를 천천히 따라간다.
 *  · **짧은 기침 필터** — 0.4초 미만의 아주 큰 소리(기침·박수)는 발화로 치지 않는다.
 *  · **최소 발화 창** — 짧은 대답("Yes")은 살리고 아주 짧은 맞장구는 버린다(기본 180ms).
 */
class AdaptiveVadDetector(
    val baseThresholdRms: Double = 250.0,
    val noiseMultiplier: Double = 2.2,
    val calibrationMs: Int = 600,
    val endSilenceMs: Int = 700,
    val minSpeechMs: Int = 180,
    /** 긴 사연(25초)이 12초에서 부당하게 끊기지 않도록 25초까지 한 요청으로 보낸다(v1.1) */
    val maxUtteranceMs: Int = 25_000,
    val coughMaxMs: Int = 400,
    val coughPeakRatio: Double = 6.0,
    val initialNoiseFloor: Double = 120.0,
    /** v1.7.2: 소음 바닥 상한 — 초기 보정·적응이 이 값을 넘지 않는다 */
    val maxNoiseFloor: Double = 900.0,
    /** v1.7.2: 첫 3프레임은 정지/음성 판별용 워밍업 */
    val warmupFrames: Int = 3,
    /** v1.7.2: 정지 소음 판정 — 평균 편차가 평균의 이 비율 이하이면 정지(저분산) */
    val stationaryDevRatio: Double = 0.18
) {
    enum class Event { NONE, SPEECH_START, UTTERANCE_END, TOO_LONG }

    var speaking: Boolean = false
        private set
    var noiseFloor: Double = initialNoiseFloor
        private set

    private var calibratedMs = 0
    private var speechMs = 0
    private var silenceMs = 0
    private var totalMs = 0
    private var peakRms = 0.0

    // v1.7.2: 정지(저분산) 판별 통계 — 평균과 평균 절대 편차
    private var statFrames = 0
    private var rmsAvg = 0.0
    private var devAvg = 0.0
    private var warmupDone = false

    /** 현재 발화 문턱 — 소음 바닥에 따라 움직이고 상한이 있다 */
    fun currentThreshold(): Double = maxOf(baseThresholdRms, minOf(noiseFloor, maxNoiseFloor) * noiseMultiplier)

    private val isStationary: Boolean
        get() = statFrames >= warmupFrames && devAvg <= maxOf(25.0, rmsAvg * stationaryDevRatio)

    private fun feedStats(rms: Double) {
        if (statFrames == 0) {
            rmsAvg = rms
            devAvg = 0.0
        } else {
            val dev = kotlin.math.abs(rms - rmsAvg)
            devAvg = devAvg * 0.6 + dev * 0.4
            rmsAvg = rmsAvg * 0.65 + rms * 0.35
        }
        statFrames++
        if (statFrames > warmupFrames) warmupDone = true
    }

    private fun learnNoise(rms: Double, rate: Double) {
        noiseFloor = (noiseFloor * (1.0 - rate) + rms * rate).coerceIn(20.0, maxNoiseFloor)
    }

    fun reset() {
        speaking = false
        speechMs = 0
        silenceMs = 0
        totalMs = 0
        peakRms = 0.0
        statFrames = 0
        rmsAvg = noiseFloor
        devAvg = 0.0
    }

    fun onFrame(rms: Double, frameMs: Int): Event {
        val t = frameMs.coerceAtLeast(1)
        if (!speaking) {
            feedStats(rms)
            val th = currentThreshold()
            if (!warmupDone && calibratedMs < calibrationMs && statFrames <= warmupFrames) {
                // 첫 프레임들(초기 1회만) — 아직 정지/음성 판별 전(큰 소리가 바로 시작하면 워밍업 뒤 즉시 감지)
                return Event.NONE
            }
            if (isStationary) {
                // 저분산(정지된 배경 소음) 구간만 소음 바닥으로 학습한다
                if (calibratedMs < calibrationMs) {
                    learnNoise(rms, 0.35)
                    calibratedMs += t
                    return Event.NONE
                }
                if (rms < th) {
                    learnNoise(rms, 0.05)
                    return Event.NONE
                }
            }
            // 음성처럼 출렁이는 구간(또는 이미 보정된 큰 소리) — 학습하지 않고 바로 문턱 검사
            if (rms >= th) {
                speaking = true
                speechMs = t
                silenceMs = 0
                totalMs = t
                peakRms = rms
                return Event.SPEECH_START
            }
            if (calibratedMs < calibrationMs) {
                // 보정 중인데 아직 문턱 아래 — 보정 시간만 조금 진행
                calibratedMs += t
            }
            return Event.NONE
        }
        totalMs += t
        val th = currentThreshold()
        if (rms >= th) {
            speechMs += t
            silenceMs = 0
            if (rms > peakRms) peakRms = rms
        } else {
            silenceMs += t
        }
        if (totalMs >= maxUtteranceMs) {
            reset()
            return Event.TOO_LONG
        }
        if (silenceMs >= endSilenceMs) {
            val dur = speechMs
            val cough = dur < coughMaxMs && peakRms >= th * coughPeakRatio
            val enough = dur >= minSpeechMs && !cough
            reset()
            return if (enough) Event.UTTERANCE_END else Event.NONE
        }
        return Event.NONE
    }
}
