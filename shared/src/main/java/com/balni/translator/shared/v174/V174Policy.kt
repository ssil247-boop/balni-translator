package com.balni.translator.shared.v174

import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.v172.MicSourcePolicy
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * v1.7.4 (`versionCode 12`) **Wave 1** 정책 — 순수 Kotlin/JVM.
 *
 * ① [ServiceTokenPolicy] — `v1.7.4-RESTART-RACE-MIC-FIX-01`: 서비스 토큰이 최신일 때만 세션 종료.
 * ② [MicReleaseLatchPolicy] — 같은 항목: `AudioRecord` release 완료를 마이크 워커에서만 최대 250ms 대기.
 * ③ [SubtitleWaitingPolicy] — `v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01`: 안경 대기 화면 실제 설치 버전 표기 · 세션 중 조기 clear 레이스 가드.
 * ④ [ChunkerTailPolicy] — `v1.7.4-CHUNKER-TAIL-SILENCE-REQ-01`: chunk 뒤 남은 침묵만 있는 final 중복 전송 차단.
 * ⑤ [TtsTimerPolicy] — `v1.7.4-TTS-LOCKED-TIMER-STUCK-01`: TTS(`LOCKED`) 중 만료된 표시/답장 타이머는 소모하지 않고 재예약.
 * ⑥ [SoftGainPolicy] — `v1.7.4-SOFT-VOICE-GAIN-THRESHOLD-01`: 소프트 게인(1~6×, 게인 도메인 1개) · 300ms 프리롤 링버퍼.
 * ⑦ [NoisyEnvPolicy] — `v1.7.4-NOISY-ENV-SNR-GATE-01`: SNR 2프레임 연속 게이트 · 평탄 지속 소음만 세션 적응 상한.
 * ⑧ [MicDeathPolicy] — `v1.7.4-MIC-DEATH-RECOVER-01`: `rec.read < 0`/예외 시 세대 토큰 검사 후 자동 재개.
 * ⑨ [MicSourceFallbackPolicy] — `v1.7.4-MIC-SOURCE-FALLBACK-RESET-01`: 발화가 있을 때만 폴백 · 일시정지 뒤 원소스 회귀 방지.
 */
object ServiceTokenPolicy {
    /** 서비스 토큰이 지금 살아 있는 최신 토큰과 같은가(0 은 검사 생략용 레거시 값) */
    fun isCurrent(serviceToken: Long, activeToken: Long): Boolean =
        serviceToken == 0L || serviceToken == activeToken

    fun isStale(serviceToken: Long, activeToken: Long): Boolean = !isCurrent(serviceToken, activeToken)
}

object MicReleaseLatchPolicy {
    /** 재시작 직전 이전 `AudioRecord` release 완료를 기다리는 최대 시간 — 메인 스레드가 아니라 단일 마이크 워커에서만 대기 */
    const val MAX_WAIT_MS = 250L

    /** 대기 후 새 `AudioRecord` 를 열어도 되는가 — release 완료(latch 0) 이거나 250ms 시간 초과 */
    fun mayOpenAfterWait(released: Boolean, waitedMs: Long): Boolean = released || waitedMs >= MAX_WAIT_MS
}

object SubtitleWaitingPolicy {
    const val CLEAR_RACE_GRACE_MS = 1_500L

    /** 안경 `통역 대기 중` 화면 구석에 표시할 실제 설치 버전 — 예: `v1.7.4 · b12` */
    fun versionLabel(versionName: String, versionCode: Int): String = "v$versionName · b$versionCode"

    /**
     * 안경이 `clear` 를 받았을 때 바로 지우지 않아도 되는가 —
     * 세션이 살아 있고 방금(1.5초 안) 자막을 받은 직후라면 조기 clear 레이스로 보고 무시한다.
     */
    fun shouldIgnoreClear(sessionActive: Boolean, subtitleShownAtMs: Long, nowMs: Long, graceMs: Long = CLEAR_RACE_GRACE_MS): Boolean {
        if (!sessionActive || subtitleShownAtMs <= 0L) return false
        val elapsed = nowMs - subtitleShownAtMs
        return elapsed in 0..graceMs
    }
}

object ChunkerTailPolicy {
    const val MIN_VOICED_MS = 150

    /**
     * `UTTERANCE_END` 에서 final 을 보낼지 — 이번 버퍼에 유성 프레임이 [minVoicedMs] 이상 있어야 한다.
     * 이미 chunk 를 보낸 발화(partsSent>0)의 남은 꼬리 침묵(0.4~0.8초)은 보내지 않는다.
     */
    fun shouldSendFinal(voicedMsInBuffer: Int, partsSent: Int, minVoicedMs: Int = MIN_VOICED_MS): Boolean =
        partsSent == 0 || voicedMsInBuffer >= minVoicedMs
}

object TtsTimerPolicy {
    const val LOCKED_RETRY_MS = 400L

    enum class Action { FIRE, RESCHEDULE, DROP }

    /** `scheduleDisplayDone` 타이머 만료 시 — LOCKED(TTS 재생)면 소모하지 말고 재예약 */
    fun onDisplayDone(state: TurnState): Action = when (state) {
        TurnState.LOCKED -> Action.RESCHEDULE
        TurnState.SHOW_OTHER, TurnState.REPLY_WAIT -> Action.FIRE
        else -> Action.DROP
    }

    /** `scheduleReplyTimeout` 타이머 만료 시 — LOCKED 면 재예약, REPLY_WAIT + 답장 있음이면 실행 */
    fun onReplyTimeout(state: TurnState, hasReply: Boolean): Action = when {
        state == TurnState.LOCKED -> Action.RESCHEDULE
        state == TurnState.REPLY_WAIT && hasReply -> Action.FIRE
        else -> Action.DROP
    }
}

/**
 * 소프트 게인 — 조용한 방의 작은 목소리(RMS 50~120)도 문턱을 넘게 입력을 증폭한다.
 *  · 게인 도메인 1개: 마이크 프레임을 증폭한 뒤 **VAD·RMS·전송 PCM·폴백 판정** 모두 같은 증폭값으로 계산한다.
 *  · 게인 = `TARGET_NOISE_RMS / max(원본 소음 바닥, 12)` 를 1.0~6.0× 로 제한.
 *    조용한 방(소음 20)이면 3.5× → 증폭 뒤 소음은 약 70 RMS 로 일정해지고, 목소리는 그만큼 커진다.
 */
object SoftGainPolicy {
    const val MIN_GAIN = 1.0
    const val MAX_GAIN = 6.0
    const val TARGET_NOISE_RMS = 70.0
    const val MIN_NOISE_FOR_BOOST = 12.0
    const val INITIAL_RAW_NOISE = 60.0
    const val NOISE_TRACK_RATE = 0.08

    fun gainFor(rawNoiseFloor: Double): Double =
        (TARGET_NOISE_RMS / maxOf(rawNoiseFloor, MIN_NOISE_FOR_BOOST)).coerceIn(MIN_GAIN, MAX_GAIN)

    /** 원본(게인 전) 소음 바닥 추적 — 말 중이 아닐 때만 천천히 따라간다 */
    fun trackNoise(currentRawNoise: Double, rawRms: Double, speaking: Boolean, rate: Double = NOISE_TRACK_RATE): Double {
        if (speaking) return currentRawNoise
        val capped = rawRms.coerceAtMost(TARGET_NOISE_RMS * 8.0)
        return (currentRawNoise * (1.0 - rate) + capped * rate).coerceAtLeast(1.0)
    }

    /** int16 PCM 에 게인을 곱해 새 배열로 복사(클리핑 포함) */
    fun applyGain(src: ByteArray, offset: Int, length: Int, gain: Double): ByteArray {
        val g = gain.coerceIn(MIN_GAIN, MAX_GAIN)
        val count = length / 2
        val dst = ByteArray(count * 2)
        var o = offset
        for (i in 0 until count) {
            val lo = src[o].toInt() and 0xFF
            val hi = src[o + 1].toInt()
            val s = ((hi shl 8) or lo).toShort().toInt()
            val scaled = (s * g).roundToInt().coerceIn(-32768, 32767)
            dst[i * 2] = (scaled and 0xFF).toByte()
            dst[i * 2 + 1] = ((scaled shr 8) and 0xFF).toByte()
            o += 2
        }
        return dst
    }
}

/**
 * 실제 프리롤 링버퍼 — 발화가 시작되기 직전 **최근 300ms 의 실제 PCM** 을 보관했다가 `SPEECH_START` 때 앞에 붙인다.
 * (v1.7.3 까지는 디지털 무음 150ms 를 붙여 첫 음절이 잘렸다)
 */
class PrerollBuffer(val capacityMs: Int = 300) {
    private data class Entry(val bytes: ByteArray, val ms: Int)
    private val entries = ArrayDeque<Entry>()
    var totalMs: Int = 0
        private set

    fun push(pcm: ByteArray, offset: Int, length: Int, ms: Int) {
        if (length <= 0 || ms <= 0) return
        entries.addLast(Entry(pcm.copyOfRange(offset, offset + length), ms))
        totalMs += ms
        while (totalMs > capacityMs && entries.isNotEmpty()) {
            totalMs -= entries.removeFirst().ms
        }
    }

    fun snapshot(): ByteArray {
        var size = 0
        for (e in entries) size += e.bytes.size
        val out = ByteArray(size)
        var p = 0
        for (e in entries) {
            System.arraycopy(e.bytes, 0, out, p, e.bytes.size)
            p += e.bytes.size
        }
        return out
    }

    fun clear() {
        entries.clear()
        totalMs = 0
    }
}

object NoisyEnvPolicy {
    /** SNR 게이트 — 문턱을 넘어도 소음 바닥의 1.5배 + 40 RMS 이상이어야 후보로 본다 */
    const val SNR_MULT = 1.5
    const val SNR_MARGIN = 40.0
    const val SNR_GATE_FRAMES = 2

    /** 평탄 지속 소음 판정 — 프레임 RMS 변동계수(CV)가 이 값 이하면 변조 없는 평탄 신호 */
    const val FLAT_CV_MAX = 0.18
    const val FLAT_MIN_MS = 3_000
    const val ADAPT_FACTOR = 1.15
    const val ADAPT_CAP = 900.0

    const val NOISY_NOTICE = "주변이 너무 시끄러워요 — 폰을 말하는 사람 가까이 두거나 1:1 모드로 바꿔 주세요"

    fun snrLine(noiseFloor: Double): Double = noiseFloor * SNR_MULT + SNR_MARGIN

    data class FlatNoiseVerdict(val isFlatNoise: Boolean, val meanRms: Double, val cv: Double)

    /** 이번 발화 버퍼의 프레임 RMS 들로 평탄 지속 소음인지 판정 */
    fun analyze(frameRms: List<Double>, frameMs: Int): FlatNoiseVerdict {
        if (frameRms.isEmpty()) return FlatNoiseVerdict(false, 0.0, 1.0)
        val mean = frameRms.average()
        val durationMs = frameRms.size * frameMs
        if (durationMs < FLAT_MIN_MS || mean <= 1.0) return FlatNoiseVerdict(false, mean, 1.0)
        var varSum = 0.0
        for (v in frameRms) varSum += (v - mean) * (v - mean)
        val cv = sqrt(varSum / frameRms.size) / mean
        return FlatNoiseVerdict(cv <= FLAT_CV_MAX, mean, cv)
    }

    /** 평탄 소음이 감지됐을 때 그 발화를 버릴지 */
    fun shouldDrop(verdict: FlatNoiseVerdict): Boolean = verdict.isFlatNoise

    /** 세션 적응 상한 — 평탄 소음의 평균 × 1.15 (최대 900) */
    fun ceilingFor(meanRms: Double): Double = (meanRms * ADAPT_FACTOR).coerceAtMost(ADAPT_CAP)
}

object MicDeathPolicy {
    const val MAX_RECOVER = 2
    const val NOTICE_RECOVERED = "마이크가 끊겨 자동으로 다시 연결했어요"
    const val NOTICE_FAILED = "마이크가 끊겼어요 — 통역을 다시 시작해 주세요"

    /** `rec.read < 0`/예외 뒤 자동 재개 허용 — 같은 세대·녹음 중·복구 횟수 남음 */
    fun shouldRecover(recoverCount: Int, recording: Boolean, genStillCurrent: Boolean): Boolean =
        recording && genStillCurrent && recoverCount < MAX_RECOVER
}

object MicSourceFallbackPolicy {
    /**
     * 자동 소스 폴백 허용 —
     *  · 입력이 아예 죽었으면(2.5초 최대 RMS 8 미만) 발화가 없어도 기존처럼 폴백.
     *  · 약한 이득(4초 150 미만) 폴백은 **이 소스에서 발화가 한 번이라도 잡혔을 때만** —
     *    조용한 방에서 말이 없는데 4초마다 소스가 바뀌며 보정이 재시작되던 문제를 막는다.
     */
    fun allowed(sawSpeechInSource: Boolean, maxRmsSoFar: Double): Boolean =
        sawSpeechInSource || maxRmsSoFar < MicSourcePolicy.LOW_GAIN_RMS

    /** 일시정지 뒤 재개 때 마지막 성공 소스부터 시작 — 원래 소스로 회귀하지 않는다 */
    fun startIndex(sources: List<Int>, preferredSource: Int): Int {
        val idx = sources.indexOf(preferredSource)
        return if (idx >= 0) idx else 0
    }
}
