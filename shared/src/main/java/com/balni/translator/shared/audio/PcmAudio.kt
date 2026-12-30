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
 * **소음 적응형 VAD**(v1.1 → v1.7.2 재설계 → v1.7.3 노이즈플로어 상한 → v1.7.4 작은 소리·소음 게이트) — 고정 520/800 RMS 문턱을 없앤다.
 *
 *  · v1.7.2 P0(`VAD-CONTINUOUS-SPEECH-P0-01`): **영상/말이 먼저 나오는 상태에서 번역을 시작해도 즉시 감지**한다.
 *    - 초기 [calibrationMs] 보정은 **저분산(정지된 배경 소음) 구간만** 학습한다 — 연속 음성(태블릿 영상·배경 대화)처럼
 *      에너지가 출렁이는 구간은 소음 바닥([noiseFloor])에 넣지 않는다(문턱이 목소리 위로 치솟지 않게).
 *  · v1.7.3 P0(`v1.7.3-VAD-NOISEFLOOR-SPIKE-TABLET-FIX-01`): 태블릿 등 일정 볼륨 외부 스피커 음성(400~1,200 RMS)을
 *    "정지 소음"으로 학습해 금방 무시하던 문제를 막는다. `maxNoiseFloor = 220` · `maxThresholdRms = 380`.
 *  · v1.7.4 `v1.7.4-SOFT-VOICE-GAIN-THRESHOLD-01` — 작은 소리 감지:
 *    - 문턱 하한을 `max(70~90, 소음 바닥 × 1.9)` 로 낮춘다(기본 80 · 1.9×). 소프트 게인(1~6×)은 마이크 캡처 루프에서
 *      입력에 먼저 적용해 **VAD·RMS·전송 PCM 이 같은 게인 도메인**을 쓴다([com.balni.translator.shared.v174.SoftGainPolicy]).
 *    - **히스테리시스 0.65** — 말 중에는 `max(45, 문턱 × 0.65)` 이상이면 유성으로 유지해 꼬리 음절이 덜 끊긴다.
 *    - `minSpeechMs 150`(런타임 `ListenRangePolicy.vadParams`)으로 "Yes" 같은 짧은 대답을 살린다.
 *  · v1.7.4 `v1.7.4-NOISY-ENV-SNR-GATE-01` — 식당·거리 소음 차단:
 *    - **SNR 게이트** — `rms ≥ 문턱 && rms ≥ noiseFloor × 1.5 + 40` 이 [snrGateFrames] 프레임 연속일 때만 발화 시작
 *      (앱 캡처 루프는 50ms 프레임 × 2 = 100ms 연속. 기본 1 은 기존 즉시 감지와 같은 레거시 동작).
 *    - **평탄 지속 소음만 세션 적응 상한** — 캡처 루프가 평탄 소음을 판정해 [applyFlatNoiseCeiling] 을 부르면
 *      저분산(평탄) 신호에만 그 상한 미만을 무시한다. 변조 있는 태블릿 스피커 음성(400~1,200 RMS)에는 적용되지 않는다.
 *  · **짧은 기침 필터** — 0.4초 미만의 아주 큰 소리(기침·박수)는 발화로 치지 않는다.
 */
class AdaptiveVadDetector(
    val baseThresholdRms: Double = 80.0,
    val noiseMultiplier: Double = 1.9,
    val calibrationMs: Int = 600,
    val endSilenceMs: Int = 700,
    val minSpeechMs: Int = 180,
    /** 긴 사연(25초)이 12초에서 부당하게 끊기지 않도록 25초까지 한 요청으로 보낸다(v1.1) */
    val maxUtteranceMs: Int = 25_000,
    val coughMaxMs: Int = 400,
    val coughPeakRatio: Double = 6.0,
    val initialNoiseFloor: Double = 120.0,
    /** v1.7.3: 소음 바닥 상한 — 이 위의 중간 볼륨/음성 대역은 정지 상태여도 소음으로 흡수하지 않는다(900 → 220) */
    val maxNoiseFloor: Double = DEFAULT_MAX_NOISE_FLOOR,
    /** v1.7.3: 최종 문턱 상한 — 문턱이 일정 볼륨 스피커 음성(400~1,200 RMS)을 삼키지 않게 380 RMS 로 제한 */
    val maxThresholdRms: Double = DEFAULT_MAX_THRESHOLD_RMS,
    /** v1.7.2: 첫 3프레임은 정지/음성 판별용 워밍업 */
    val warmupFrames: Int = 3,
    /** v1.7.2: 정지 소음 판정 — 평균 편차가 평균의 이 비율 이하이면 정지(저분산) */
    val stationaryDevRatio: Double = 0.18,
    /** v1.7.3: 무음 복귀 시 빠른 하향 복구 계수 */
    val silenceDecayRate: Double = 0.40,
    /** v1.7.4: 히스테리시스 — 말 중 유성 유지 문턱 = max(45, 문턱 × 이 비율) */
    val hysteresisRatio: Double = 0.65,
    /** v1.7.4: SNR 게이트 연속 프레임 수 — 1 은 기존 즉시 감지(레거시), 앱 캡처 루프는 2 */
    val snrGateFrames: Int = 1
) {
    enum class Event { NONE, SPEECH_START, UTTERANCE_END, TOO_LONG }

    companion object {
        const val MIN_NOISE_FLOOR = 20.0
        const val DEFAULT_MAX_NOISE_FLOOR = 220.0
        const val DEFAULT_MAX_THRESHOLD_RMS = 380.0
        const val HYSTERESIS_FLOOR = 45.0
        /** v1.7.4: 기침으로 보려면 이 절대 피크 이상이어야 한다 — 문턱을 낮춰도 짧은 큰 말소리(900)를 기침으로 오인하지 않게 */
        const val COUGH_ABS_PEAK_RMS = 1500.0
    }

    var speaking: Boolean = false
        private set
    var noiseFloor: Double = initialNoiseFloor
        private set

    /** v1.7.4: 세션 적응 상한 — 평탄 지속 소음으로 판정된 평균의 1.15배. 평탄 신호에만 적용한다 */
    var flatNoiseCeiling: Double = 0.0
        private set

    private var calibratedMs = 0
    private var speechMs = 0
    private var silenceMs = 0
    private var totalMs = 0
    private var peakRms = 0.0
    /** v1.7.4: SNR 게이트 연속 통과 프레임 수 */
    private var aboveStreak = 0

    // v1.7.2: 정지(저분산) 판별 통계 — 평균과 평균 절대 편차
    private var statFrames = 0
    private var rmsAvg = 0.0
    private var devAvg = 0.0
    private var warmupDone = false

    /** v1.8: 지금 VAD 가 종료 대기(무음) 중인지 — 청커가 꼬리 침묵에서 dip 을 세지 않게 한다 */
    val silenceMsNow: Int
        get() = silenceMs

    /** 현재 발화 문턱 — 소음 바닥에 따라 움직이고, 소음 바닥·문턱 상한이 있다 */
    fun currentThreshold(): Double = maxOf(
        baseThresholdRms,
        minOf(minOf(noiseFloor, maxNoiseFloor) * noiseMultiplier, maxThresholdRms)
    )

    /** v1.7.4: 말 중 유성 유지 문턱(히스테리시스 0.65) */
    val keepThreshold: Double
        get() = maxOf(HYSTERESIS_FLOOR, currentThreshold() * hysteresisRatio)

    /** v1.7.4: SNR 게이트 한 줄 — 문턱을 넘어도 소음 바닥의 1.5배 + 40 이상이어야 후보 */
    val snrLine: Double
        get() = noiseFloor * com.balni.translator.shared.v174.NoisyEnvPolicy.SNR_MULT +
            com.balni.translator.shared.v174.NoisyEnvPolicy.SNR_MARGIN

    /** v1.7.4: 평탄 지속 소음 판정 뒤 세션 적응 상한을 올린다(평탄 신호에만 적용) */
    fun applyFlatNoiseCeiling(meanRms: Double) {
        val c = com.balni.translator.shared.v174.NoisyEnvPolicy.ceilingFor(meanRms)
        if (c > flatNoiseCeiling) flatNoiseCeiling = c
    }

    /** v1.7.3: 최종 문턱이 상한(maxThresholdRms)에 닿았는가 — 음량 막대 옆 디버깅 표시용 */
    val thresholdCapped: Boolean
        get() = minOf(noiseFloor, maxNoiseFloor) * noiseMultiplier >= maxThresholdRms - 0.001

    /** v1.7.3: 소음 바닥이 상한(maxNoiseFloor)에 닿았는가 */
    val noiseFloorCapped: Boolean
        get() = noiseFloor >= maxNoiseFloor - 0.001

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
        // v1.7.3: 상승 학습은 조용한 대역(maxNoiseFloor 이하)에서만 — 중간 볼륨/음성 대역은 정지 상태여도 흡수하지 않는다
        if (rms > noiseFloor && rms > maxNoiseFloor) return
        noiseFloor = (noiseFloor * (1.0 - rate) + rms * rate).coerceIn(MIN_NOISE_FLOOR, maxNoiseFloor)
    }

    /** v1.7.3: 무음 복귀 시 빠른 하향 복구 — 높아진 소음 바닥이 다음 발화를 막지 않게 */
    private fun decayNoiseQuickly(rms: Double) {
        if (rms >= noiseFloor) return
        noiseFloor = (noiseFloor * (1.0 - silenceDecayRate) + rms * silenceDecayRate).coerceAtLeast(MIN_NOISE_FLOOR)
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
        aboveStreak = 0
    }

    fun onFrame(rms: Double, frameMs: Int): Event {
        val t = frameMs.coerceAtLeast(1)
        if (!speaking) {
            feedStats(rms)
            // v1.7.3: 무음 복귀 시 소음 바닥을 빠르게 하향 복구
            if (rms < noiseFloor * 0.5) decayNoiseQuickly(rms)
            val th = currentThreshold()
            if (!warmupDone && calibratedMs < calibrationMs && statFrames <= warmupFrames) {
                // 첫 프레임들(초기 1회만) — 아직 정지/음성 판별 전(큰 소리가 바로 시작하면 워밍업 뒤 즉시 감지)
                aboveStreak = 0
                return Event.NONE
            }
            if (isStationary && rms <= maxNoiseFloor) {
                // 조용한 대역의 저분산(정지된 배경 소음) 구간만 소음 바닥으로 학습한다
                if (calibratedMs < calibrationMs) {
                    learnNoise(rms, 0.35)
                    calibratedMs += t
                    aboveStreak = 0
                    return Event.NONE
                }
                if (rms < th) {
                    learnNoise(rms, 0.05)
                    aboveStreak = 0
                    return Event.NONE
                }
            }
            // v1.7.4: 평탄 지속 소음 세션 적응 상한 — 저분산(평탄) 신호에만 적용한다(변조 있는 스피커 음성은 통과)
            if (flatNoiseCeiling > 0.0 && isStationary && rms < flatNoiseCeiling) {
                aboveStreak = 0
                return Event.NONE
            }
            // 음성처럼 출렁이는 구간·중간 볼륨 이상 정지 음성(태블릿 영상 등) — 학습하지 않고 바로 문턱·SNR 검사
            val passed = rms >= th && rms >= snrLine
            if (passed) {
                aboveStreak++
                if (aboveStreak >= snrGateFrames.coerceAtLeast(1)) {
                    speaking = true
                    speechMs = aboveStreak * t
                    silenceMs = 0
                    totalMs = speechMs
                    peakRms = rms
                    aboveStreak = 0
                    return Event.SPEECH_START
                }
            } else {
                aboveStreak = 0
            }
            if (calibratedMs < calibrationMs) {
                // 보정 중인데 아직 문턱 아래 — 보정 시간만 조금 진행
                calibratedMs += t
            }
            return Event.NONE
        }
        totalMs += t
        val th = keepThreshold
        if (rms >= th) {
            speechMs += t
            silenceMs = 0
            if (rms > peakRms) peakRms = rms
        } else {
            silenceMs += t
            // v1.7.3: 무음이 이어지면 소음 바닥을 빠르게 하향 복구
            if (rms < noiseFloor * 0.5) decayNoiseQuickly(rms)
        }
        if (totalMs >= maxUtteranceMs) {
            reset()
            return Event.TOO_LONG
        }
        if (silenceMs >= endSilenceMs) {
            val dur = speechMs
            val cough = dur < coughMaxMs && peakRms >= maxOf(currentThreshold() * coughPeakRatio, COUGH_ABS_PEAK_RMS)
            val enough = dur >= minSpeechMs && !cough
            reset()
            return if (enough) Event.UTTERANCE_END else Event.NONE
        }
        return Event.NONE
    }
}
