package com.balni.translator.shared.v172

import com.balni.translator.shared.audio.ListenRangePolicy
import com.balni.translator.shared.emergency.EmergencyCardPolicy
import com.balni.translator.shared.emergency.EmergencyNumbers
import com.balni.translator.shared.engine.BackoffPolicy
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.fallback.FallbackPolicy
import com.balni.translator.shared.lang.LangRegistry
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import java.util.Locale

/**
 * v1.7.2 P0 — 폰 마이크 입력 소스(`VOICE_RECOGNITION` ↔ `MIC`) 선택 + 자동 폴백 정책(순수 Kotlin/JVM).
 *
 * · 일부 기기는 `VOICE_RECOGNITION` 소스의 이득(gain)이 아주 낮아 목소리가 문턱을 못 넘는다.
 * · `auto`(기본): `VOICE_RECOGNITION` 으로 시작해 2.5초 동안 최대 RMS 가 [LOW_GAIN_RMS] 아래면 `MIC` 로 자동 전환한다.
 * · `mic` / `vr`: 사용자가 직접 고른 소스만 쓴다.
 */
enum class MicSourceMode(val key: String, val label: String) {
    AUTO("auto", "자동 (음성인식 → MIC 폴백)"),
    VOICE_RECOGNITION("vr", "음성인식 우선"),
    MIC("mic", "일반 마이크(MIC)");

    companion object {
        fun fromKey(key: String?): MicSourceMode = entries.firstOrNull { it.key == key } ?: AUTO
        fun all(): List<MicSourceMode> = entries.toList()
    }
}

object MicSourcePolicy {
    /** Android `MediaRecorder.AudioSource.MIC` */
    const val SRC_MIC = 1
    /** Android `MediaRecorder.AudioSource.VOICE_RECOGNITION` */
    const val SRC_VOICE_RECOGNITION = 6
    const val LOW_GAIN_WINDOW_MS = 2_500
    const val LOW_GAIN_RMS = 8.0
    /** v1.7.3-VAD-NOISEFLOOR-SPIKE-TABLET-FIX-01: 약한 이득 판정 — 4초 동안 최대 RMS 가 150 아래면 기기 자체 NS/AGC 가 원거리 스피커 소리를 깎는다고 보고 MIC 로 전환 */
    const val WEAK_GAIN_WINDOW_MS = 4_000
    const val WEAK_GAIN_RMS = 150.0

    /**
     * v1.7.3: `WIDE`(주변 전체) 모드에서는 원거리·외부 스피커 음성에 유리한 **일반 마이크(MIC)를 먼저** 연다.
     * (자동 폴백 순서도 WIDE 에서는 MIC → 음성인식, 1:1 에서는 음성인식 → MIC)
     */
    fun sourcesFor(mode: MicSourceMode, hfp: Boolean = false, wide: Boolean = false): List<Int> = if (hfp) {
        // HFP 는 VOICE_COMMUNICATION(7) 단독 — 기존 동작 유지
        listOf(7)
    } else when (mode) {
        MicSourceMode.MIC -> listOf(SRC_MIC)
        MicSourceMode.VOICE_RECOGNITION -> listOf(SRC_VOICE_RECOGNITION)
        MicSourceMode.AUTO -> if (wide) listOf(SRC_MIC, SRC_VOICE_RECOGNITION) else listOf(SRC_VOICE_RECOGNITION, SRC_MIC)
    }

    /**
     * 자동 폴백: ① 2.5초 창 동안 입력이 거의 0(저이득)이면 다음 소스로 바꾼다.
     * v1.7.3: ② 4초 동안 최대 RMS 가 [WEAK_GAIN_RMS] 아래(약한 이득)여도 바꾼다 — 음성인식 소스의 AGC/NS 가 원거리 스피커를 깎는 경우.
     */
    fun shouldFallbackToMic(
        mode: MicSourceMode,
        currentSource: Int,
        elapsedMs: Int,
        maxRmsSoFar: Double,
        hfp: Boolean = false,
        wide: Boolean = false
    ): Boolean {
        if (hfp || mode != MicSourceMode.AUTO) return false
        val hasNext = if (wide) currentSource == SRC_MIC else currentSource == SRC_VOICE_RECOGNITION
        if (!hasNext) return false
        if (elapsedMs < LOW_GAIN_WINDOW_MS) return false
        if (maxRmsSoFar < LOW_GAIN_RMS) return true
        return elapsedMs >= WEAK_GAIN_WINDOW_MS && maxRmsSoFar < WEAK_GAIN_RMS
    }

    fun sourceLabel(source: Int): String = when (source) {
        SRC_MIC -> "MIC"
        SRC_VOICE_RECOGNITION -> "음성인식"
        else -> "HFP"
    }
}

/**
 * v1.7.2 P0 — 폰 메인 화면 **실시간 마이크 입력 음량(RMS) 막대 + 현재 문턱** 표시 + 수집 상태 문구(순수 Kotlin/JVM).
 */
object MicMeterPolicy {
    const val SEGMENTS = 10
    /** v1.7.3: AdaptiveVadDetector 기본 상한과 동기화 — 소음 바닥 220 · 최종 문턱 380 RMS */
    const val NOISE_CEILING = 220.0
    const val THRESHOLD_CEILING = 380.0

    fun thresholdFor(noiseFloor: Double, base: Double, multiplier: Double): Double =
        maxOf(base, minOf(minOf(noiseFloor, NOISE_CEILING) * multiplier, THRESHOLD_CEILING))

    fun bar(rms: Double, threshold: Double): String {
        val top = maxOf(threshold * 1.5, 400.0)
        val filled = ((rms.coerceAtLeast(0.0) / top) * SEGMENTS).toInt().coerceIn(0, SEGMENTS)
        val sb = StringBuilder(SEGMENTS)
        for (i in 0 until SEGMENTS) sb.append(if (i < filled) '▮' else '▯')
        return sb.toString()
    }

    fun isOver(rms: Double, threshold: Double): Boolean = rms >= threshold && threshold > 0.0

    /** v1.7.3: 음량 막대 옆 디버깅용 소음 바닥/상한 도달 표시 — `소음 172/220 · 문턱상한` */
    fun noiseStatus(noiseFloor: Double, maxNoiseFloor: Double = NOISE_CEILING, thresholdCapped: Boolean = false): String {
        val nf = noiseFloor.toInt().coerceAtLeast(0)
        val cap = maxNoiseFloor.toInt()
        return when {
            thresholdCapped -> "소음 ${nf}/${cap} · 문턱상한"
            noiseFloor >= maxNoiseFloor - 0.5 -> "소음 ${nf}/${cap} · 바닥상한"
            else -> "소음 ${nf}/${cap}"
        }
    }

    /** `🎚 입력 ▮▮▮▯▯▯▯▯▯▯ 420 / 문턱 250 · 소음 120/220 · 소리 감지됨 · 음성인식` */
    fun line(
        rms: Double,
        threshold: Double,
        state: String,
        sourceLabel: String = "음성인식",
        noiseFloor: Double? = null,
        maxNoiseFloor: Double = NOISE_CEILING,
        thresholdCapped: Boolean = false
    ): String {
        val noise = if (noiseFloor != null) " · ${noiseStatus(noiseFloor, maxNoiseFloor, thresholdCapped)}" else ""
        return "🎚 입력 ${bar(rms, threshold)} ${rms.toInt()} / 문턱 ${threshold.toInt()}$noise · $state · $sourceLabel"
    }
    /** 듣는 중 / 소리 감지됨 / 일시정지 — 폰·안경 경로 공통 */
    fun captureState(
        sessionActive: Boolean,
        idlePaused: Boolean,
        feedbackMicActive: Boolean,
        micShouldBeOpen: Boolean,
        pendingRequest: Boolean,
        readingLocked: Boolean,
        ttsPlaying: Boolean,
        callActive: Boolean,
        speaking: Boolean,
        rms: Double,
        threshold: Double,
        translating: Boolean = false
    ): String = when {
        !sessionActive -> "대기"
        feedbackMicActive -> "일시정지 (음성제보 녹음)"
        idlePaused -> "일시정지 (무음 대기)"
        callActive -> "일시정지 (통화 중)"
        ttsPlaying || readingLocked -> "일시정지 (마이크 잠금)"
        translating || pendingRequest -> "소리 감지됨 → 번역 중"
        !micShouldBeOpen -> "일시정지 (내 말 차례 아님)"
        speaking || isOver(rms, threshold) -> "소리 감지됨"
        else -> "듣는 중"
    }
}

/**
 * v1.7.2 P0 — 안경 직접 녹음 블루투스 SPP `chunk.seq` 추적기(순수 Kotlin/JVM).
 *
 * · 이전(v1.7.1): 1조각만 유실돼도 새 `seq=0` 이 올 때까지 이후 모든 외국어 소리를 **영구 드롭**했다.
 * · 지금: 갭(누락)을 감지하면 즉시 `expected = seq + 1` 로 재동기화하고 그 조각부터 계속 수신한다.
 *    · `seq=0,1,2,4,5` → 0,1,2 ACCEPT · 4 RESYNC(버퍼만 정리) · 5 ACCEPT.
 *    · 중간부터 들어온 첫 조각(seq≠0)은 새 시작(seq=0)을 기다린다(WAIT_START).
 *    · 이미 지나간 seq(중복·재전송)는 DROP_DUPLICATE.
 */
class GlassesSeqTracker {
    enum class Decision { ACCEPT, RESYNC, WAIT_START, DROP_DUPLICATE }

    var active: Boolean = false
        private set
    var expectedSeq: Int = 0
        private set

    fun reset() {
        active = false
        expectedSeq = 0
    }

    fun accept(seq: Int): Decision {
        if (seq < 0) return Decision.DROP_DUPLICATE
        if (!active) {
            if (seq != 0) return Decision.WAIT_START
            active = true
            expectedSeq = 1
            return Decision.ACCEPT
        }
        if (seq == expectedSeq) {
            expectedSeq = seq + 1
            return Decision.ACCEPT
        }
        if (seq == 0) {
            expectedSeq = 1
            return Decision.RESYNC
        }
        if (seq < expectedSeq) return Decision.DROP_DUPLICATE
        // 갭 — 즉시 재동기화(버퍼만 정리하고 계속 수신)
        expectedSeq = seq + 1
        return Decision.RESYNC
    }
}

/**
 * v1.7.2 P0 — `주변 전체`([ListenRangePolicy.WIDE]) 모드에서는 외국어 문장이 끝나고 답장 대기(10초)가 지나도
 * 자동으로 내 차례(LISTEN_ME)로 넘어가지 않고 **상대 듣기(LISTEN_OTHER)를 유지**한다.
 * (내 말은 폰 버튼·안경 1탭으로 즉시 전환 / 1:1 대화 모드는 기존 동작 유지)
 */
object AmbientTurnPolicy {
    fun keepListeningOther(mode: String?): Boolean = ListenRangePolicy.normalize(mode) == ListenRangePolicy.WIDE

    /** 표시 종료·답장 대기 만료 때 어떤 이벤트로 갈지 — WIDE 면 상대 듣기 유지(LONG_PRESS_OTHER) */
    fun displayDoneEvent(mode: String?, state: TurnState): TurnEvent =
        if (keepListeningOther(mode) && (state == TurnState.SHOW_OTHER || state == TurnState.REPLY_WAIT)) TurnEvent.LONG_PRESS_OTHER
        else TurnEvent.DISPLAY_DONE

    /** 3초 자동 이어듣기 타임아웃이 와도 WIDE 면 내 차례로 바꾸지 않는다 */
    fun autoContinueToMe(mode: String?): Boolean = !keepListeningOther(mode)
}

/**
 * v1.7.2 P1 — 차단망(중국 등) 학습·기억. 1회 타임아웃 뒤 N분간 온라인 재시도를 1회로 줄인다(매 턴 21.5초 대기 제거).
 * 자동 감지+오프라인 첫 턴에서는 기본 `en` 강제 대신 언어 선택 안내 + ML Kit 4개(ko↔en/ja/zh) 순차 폴백.
 */
object BlockedNetPolicy {
    const val WINDOW_MS = 5 * 60_000L
    const val MAX_AUDIO_ATTEMPTS = 2
    val AUTO_LANG_OFFLINE_CANDIDATES: List<String> = listOf("en", "ja", "zh")

    fun isBlocked(blockedUntilMs: Long, nowMs: Long): Boolean = blockedUntilMs > nowMs

    fun recordFailure(blockedUntilMs: Long, nowMs: Long, errorKind: String?, notValidated: Boolean): Long {
        if (!notValidated) return blockedUntilMs
        return if (errorKind == FallbackPolicy.KIND_TIMEOUT || errorKind == FallbackPolicy.KIND_NETWORK) {
            maxOf(blockedUntilMs, nowMs + WINDOW_MS)
        } else blockedUntilMs
    }

    fun attemptsFor(normalAttempts: Int, blocked: Boolean, hasAudio: Boolean, dataSaver: Boolean): Int {
        var a = normalAttempts.coerceIn(1, BackoffPolicy.MAX_ATTEMPTS)
        if (hasAudio) a = minOf(a, MAX_AUDIO_ATTEMPTS)
        if (dataSaver && hasAudio) a = 1
        if (blocked) a = 1
        return a
    }

    /** 자동 감지 모드 + 오프라인인데 아직 감지된 언어가 없는 첫 턴인가 */
    fun autoLangFirstOfflineTurn(autoLang: Boolean, detected: String, offline: Boolean): Boolean =
        autoLang && detected.isBlank() && offline

    const val AUTO_LANG_OFFLINE_NOTICE =
        "자동 감지 + 오프라인 — 언어를 직접 골라 주세요 (오프라인 번역은 영어·일본어·중국어만 지원)"

    fun autoLangOfflineNotice(detected: String = ""): String =
        if (detected.isNotBlank()) "오프라인 — ${LangRegistry.label(detected)}로 번역합니다"
        else AUTO_LANG_OFFLINE_NOTICE

    /** 후보 언어별 번역 결과 중 원문과 다른 첫 결과를 고른다 — (선택 언어, 번역문) */
    fun pickOfflineAutoLang(source: String, results: List<Pair<String, String?>>): Pair<String, String>? =
        results.firstOrNull { (_, t) -> !t.isNullOrBlank() && t.trim() != source.trim() }?.let { it.first to it.second!! }
}

/**
 * v1.7.2 P2 — 번역 실패·직접 입력·답장 대기에서 턴 상태가 마이크 닫힌 채 고착되지 않도록 같은 화자 턴으로 맞춘다.
 */
object TurnBootstrap {
    fun expectedState(turn: String): TurnState = if (turn == "me") TurnState.LISTEN_ME else TurnState.LISTEN_OTHER

    /** 지금 턴 상태가 화자와 다르면 그 화자 듣기 상태로 맞춘다. 바꿨으면 true */
    fun ensureState(machine: com.balni.translator.shared.turn.TurnStateMachine, turn: String): Boolean {
        val expected = expectedState(turn)
        if (machine.state == expected) return false
        if (turn == "me") machine.handle(TurnEvent.TAP_ME) else machine.handle(TurnEvent.LONG_PRESS_OTHER)
        return true
    }
}

/**
 * v1.7.2 P2 — `TRANSLATING` 중 시작한 다음 발화가 결과가 먼저 와도 버려지지 않게 계속 캡처한다.
 */
object MicCapturePolicy {
    fun allowed(
        normalMic: Boolean,
        translatingMic: Boolean,
        continuingMic: Boolean,
        captureArmedWhileTranslating: Boolean,
        vadSpeaking: Boolean,
        bufferPresent: Boolean
    ): Boolean = normalMic || translatingMic || continuingMic ||
        (captureArmedWhileTranslating && vadSpeaking && bufferPresent)

    /** 번역 중 캡처가 시작되었는지 기록할지 */
    fun shouldArm(translatingMic: Boolean, vadSpeaking: Boolean, outPresent: Boolean): Boolean =
        translatingMic && vadSpeaking && outPresent

    /** 결과가 도착(pendingRequest=false)해도 계속 들어야 하는가 */
    fun shouldKeep(captureArmedWhileTranslating: Boolean, vadSpeaking: Boolean, outPresent: Boolean): Boolean =
        captureArmedWhileTranslating && vadSpeaking && outPresent
}

/**
 * v1.7.2 편의 — 팁·세금 계산, 날짜 DD/MM ↔ MM/DD 병기, 벨기에 3개 공용어 프리셋.
 */
object LivingConveniencePolicy {
    val TIP_PERCENTS: List<Int> = listOf(15, 18, 20)

    fun tipLines(amount: Double, percents: List<Int> = TIP_PERCENTS): List<String> {
        if (amount <= 0.0) return emptyList()
        return percents.map { p ->
            val tip = Math.round(amount * p / 100.0 * 100.0) / 100.0
            val total = Math.round((amount + tip) * 100.0) / 100.0
            "%d%% = %.2f (합계 %.2f)".format(Locale.US, p, tip, total)
        }
    }

    /** `03/04` 같은 모호한 날짜에 두 해석을 병기 — DD/MM 이면 4월 3일, MM/DD 이면 3월 4일 */
    fun ambiguousDateHint(text: String): String? {
        val m = Regex("(?<!\\d)(\\d{1,2})/(\\d{1,2})(?!\\d)").find(text) ?: return null
        val a = m.groupValues[1].toIntOrNull() ?: return null
        val b = m.groupValues[2].toIntOrNull() ?: return null
        if (a !in 1..12 || b !in 1..12 || a == b) return null
        return "DD/MM = ${b}월 ${a}일 · MM/DD = ${a}월 ${b}일"
    }

    /** 일본어 결과 카드에 붙이는 후리가나 안내 — 한글 발음 줄을 후리가나처럼 참고 */
    fun japaneseFuriganaLine(pronunciation: String): String =
        if (pronunciation.isBlank()) "" else "후리가나(한글 발음): $pronunciation"

    data class BelgiumPreset(val languages: List<String> = listOf("nl", "fr", "de"), val emergency: String = "112")

    /** 벨기에 3개 공용어 — 빠른 전환 프리셋 */
    fun belgiumPreset(): BelgiumPreset = BelgiumPreset()

    fun countryPresetNote(): String = "벨기에: 네덜란드어 · 프랑스어 · 독일어 공용 (응급 112 · 경찰 101 · 의사 1733)"
}

/**
 * v1.7.2 P1 — 설정 `출국 전 오프라인 준비` 카드 정책.
 * 선택 국가별 ML Kit 모델(지원 시) · 오프라인 팩(10문장 — 30문장 확장은 토큰/한도 검토 후 보류) · 복구 문장 · 응급번호 · TTS 테스트.
 */
object PretripOfflinePolicy {
    const val CARD_TITLE = "출국 전 오프라인 준비"
    const val BUTTON_TEXT = "출국 전 오프라인 준비 시작"
    const val PHRASE_COUNT_NOTE = "오프라인 문장은 지금 10문장(토큰·무료 한도 검토 후 유지)"

    val COUNTRY_LANGS: List<String> = listOf("th", "vi", "ja", "zh", "zh-tw", "ms", "id", "fr", "de", "es", "it", "pt", "en", "en-GB", "nl", "ar")

    data class Plan(
        val lang: String,
        val label: String,
        val mlKitSupported: Boolean,
        val offlinePack: Boolean,
        val rescue: Boolean,
        val emergency: EmergencyNumbers,
        val steps: List<String>
    )

    fun plan(lang: String): Plan {
        val norm = LangRegistry.normalize(lang)
        val mlKit = FallbackPolicy.supportsMlKit(norm)
        val emergency = EmergencyCardPolicy.forLang(norm)
        val steps = ArrayList<String>()
        steps.add(if (mlKit) "① ML Kit 오프라인 모델(한↔${LangRegistry.label(norm)}) 받기" else "① ML Kit 미지원 언어 — 오프라인 문장 팩으로 준비")
        steps.add("② 오프라인 필수 문장 팩 10문장 받기")
        steps.add("③ 복구 문장(못 알아들었을 때) 미리 받기")
        steps.add("④ 응급번호 확인 — ${emergency.nameKo}: ${EmergencyCardPolicy.formatNumbers(emergency)}")
        steps.add("⑤ 현지어 TTS 목소리 테스트")
        return Plan(norm, LangRegistry.label(norm), mlKit, true, true, emergency, steps)
    }
}
