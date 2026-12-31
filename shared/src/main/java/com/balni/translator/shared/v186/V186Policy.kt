package com.balni.translator.shared.v186

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.asMap
import com.balni.translator.shared.str
import com.balni.translator.shared.v185.LiveTurnPolicy
import java.util.Locale
import kotlin.math.roundToInt

/**
 * v1.8.6 (`versionCode 19`) 정책 — 순수 Kotlin/JVM.
 *
 *  ① `v1.8.6-LIVE-DUAL-SESSION-PREWARM-01` — [LiveDualPrewarmPolicy]: `ko` 세션과 `내 말` 세션을 미리 둘 다 연결해 두고(옵션, 기본 OFF)
 *     턴이 바뀌면 준비된 세션으로 즉시 전환한다. 보조 세션이 거부/오류(무료 티어 동시 세션 제한 등)면 단일 세션으로 자동 폴백.
 *  ② `v1.8.6-LIVE-SUBTITLE-THROTTLE-30MS-01` — [LiveSubtitleThrottleV186]: 부분 자막 최소 간격 80ms → 35ms.
 *  ③ `v1.8.6-LIVE-AUDIO-LOW-BACKLOG-01` — [LiveAudioTuningV186]: 오디오 백로그 상한 600ms → 300ms(설정 토글) + 50ms 실험 청크 토글.
 *  ④ `v1.8.6-LIVE-LATENCY-TELEMETRY-01` — [LiveLatencyTracker]: 첫 글자 · 첫 음성 · 백로그(ms) 실측.
 *  ⑤ `v1.8.6-LIVE-SPEECH-PACE-SPEEDUP-01` — [LiveSpeechRatePolicy]: 번역 음성 배속(1.0/1.15/1.25/1.35× · 기본 1.15×) + 간결 구어체 지시문.
 *  ⑥ `v1.8.6-GLASSES-GREEN-RECT-REMAINING-3-AB-01` — [GlassesBrightnessCurveV186]: 내비 `HudBrightnessPolicy` 곡선(주간 1.0 / 야간 0.40) 폴백.
 *  ⑧ `v1.8.6-MINE-TURN-NO-GLASSES-AUDIO-01` — [MineTurnAudioPolicy]: 내 말(`me`) 턴 안경 스피커 차단 + 3택 설정.
 *  ⑨ `v1.8.6-LIVE-MINE-HANGUL-PRONUNCIATION-01` — [KanaHangulV186]: 가나→한글 독음 즉시 변환 + 한자 독음 경량 보강 요청/파싱.
 */
object LiveSubtitleThrottleV186 {
    /** 부분 자막 최소 전송 간격 (v1.8.2 의 80ms → 35ms) — SPP 최신값 병합 유지 */
    const val SUBTITLE_THROTTLE_MS = 35L
    const val PREVIOUS_THROTTLE_MS = 80L
}

/** ① `v1.8.6-LIVE-DUAL-SESSION-PREWARM-01` — 이중 Live 세션 프리웜(옵션, 기본 OFF) */
object LiveDualPrewarmPolicy {
    /** 기본 OFF — 무료 티어 동시 세션 제한이 있어 사용자가 켤 때만 */
    const val ENABLED_BY_DEFAULT = false

    /** 지금 턴의 세션 대상(주 세션) */
    fun primaryTarget(turn: String, activeTargetLang: String): String =
        LiveTurnPolicy.targetForTurn(turn, activeTargetLang)

    /** 반대 턴의 세션 대상(보조 · 웜 세션) — 주 세션이 ko 면 activeTargetLang, 아니면 ko */
    fun warmTargetFor(primaryTarget: String, activeTargetLang: String): String =
        if (primaryTarget == LiveTurnPolicy.KO) com.balni.translator.shared.v18.LiveProtocol.targetLanguageCode(activeTargetLang)
        else LiveTurnPolicy.KO

    /** 보조 세션 오류(무료 티어 동시 세션 거부 429·400·403·종료 등) → 단일 세션 자동 폴백 */

    /** 어떤 오류든 웜 세션은 닫고 단일 세션으로 계속한다 */
    fun shouldFallbackToSingle(code: Int): Boolean = true

    /** 준비된 웜 세션으로 즉시 전환할 수 있는가 — 대상이 맞고 setupComplete 를 받은 세션 */
    fun canPromote(warmReady: Boolean, warmTarget: String, desiredTarget: String): Boolean =
        warmReady && warmTarget == desiredTarget && desiredTarget.isNotBlank()

    /** 웜 세션 → 주 세션 승격 시 안내 문구 */
    const val PROMOTE_NOTICE = "턴 전환 — 준비된 실시간 세션으로 즉시 전환"

    /** 단일 세션 폴백 안내 */
    const val SINGLE_FALLBACK_NOTICE = "동시 세션 제한 — 단일 세션으로 계속해요"

    /** 웜 세션이 받은 텍스트·오디오를 버려야 하는가(주 세션이 아닌 세션의 출력은 쓰지 않는다) */
    fun ignoreOutput(isActive: Boolean): Boolean = !isActive
}

/** ③ `v1.8.6-LIVE-AUDIO-LOW-BACKLOG-01` — 오디오 백로그 300ms(토글) + 50ms 실험 청크 */
object LiveAudioTuningV186 {
    const val MAX_BACKLOG_MS_LOW = 300L
    const val MAX_BACKLOG_MS_LEGACY = 600L
    const val MAX_BACKLOG_MS = MAX_BACKLOG_MS_LOW
    const val OUTPUT_BYTES_PER_MS = 48
    const val MAX_BACKLOG_BYTES_LOW = MAX_BACKLOG_MS_LOW * OUTPUT_BYTES_PER_MS      // 14,400
    const val MAX_BACKLOG_BYTES_LEGACY = MAX_BACKLOG_MS_LEGACY * OUTPUT_BYTES_PER_MS // 28,800

    /** 저지연 백로그 토글 ON(기본) → 300ms · OFF → 600ms(기존) */
    fun maxBacklogMsFor(lowBacklogOn: Boolean = true): Long =
        if (lowBacklogOn) MAX_BACKLOG_MS_LOW else MAX_BACKLOG_MS_LEGACY

    const val NORMAL_CHUNK_MS = 100
    const val NORMAL_CHUNK_BYTES = 3_200
    const val FAST_CHUNK_MS = 50
    const val FAST_CHUNK_BYTES = 1_600

    /** 오디오 청크 프레임 길이(ms) — 50ms 실험 토글 OFF(기본) 면 공식 100ms 유지 */
    fun frameMsFor(fastChunk50On: Boolean = false): Int =
        if (fastChunk50On) FAST_CHUNK_MS else NORMAL_CHUNK_MS

    fun frameBytesFor(fastChunk50On: Boolean = false): Int = frameMsFor(fastChunk50On) * 32
}

/**
 * ④ `v1.8.6-LIVE-LATENCY-TELEMETRY-01` — 폰 상태 줄 실측: 발화 시작 → 첫 자막 · 첫 음성, 현재 오디오 백로그(ms).
 * 스레드 안전(수신 스레드 · 오디오 스레드 · 메인에서 호출).
 */
class LiveLatencyTracker {
    private var awaitingSpeech = true
    private var speechStartAtMs = -1L
    private var firstTextAtMs = -1L
    private var firstAudioAtMs = -1L
    private var backlogMs = 0L

    /** 마이크 오디오가 전송될 때 — 새 발화의 시작 시각을 잡는다(직전 발화가 끝난 뒤 첫 프레임) */
    @Synchronized
    fun onSpeechAudio(nowMs: Long) {
        if (!awaitingSpeech) return
        awaitingSpeech = false
        speechStartAtMs = nowMs
        firstTextAtMs = -1L
        firstAudioAtMs = -1L
    }

    @Synchronized
    fun onFirstText(nowMs: Long) {
        if (speechStartAtMs > 0L && firstTextAtMs < 0L) firstTextAtMs = nowMs
    }

    @Synchronized
    fun onFirstAudio(nowMs: Long) {
        if (speechStartAtMs > 0L && firstAudioAtMs < 0L) firstAudioAtMs = nowMs
    }

    @Synchronized
    fun onBacklog(ms: Long) {
        backlogMs = ms.coerceAtLeast(0L)
    }

    /** 한 문장이 끝나면 다음 발화 측정을 준비한다(직전 수치는 다음 발화가 시작될 때까지 보인다) */
    @Synchronized
    fun onTurnComplete() {
        awaitingSpeech = true
    }

    /** 세션 종료·턴 재연결 — 전부 비운다 */
    @Synchronized
    fun reset() {
        awaitingSpeech = true
        speechStartAtMs = -1L
        firstTextAtMs = -1L
        firstAudioAtMs = -1L
        backlogMs = 0L
    }

    @Synchronized
    fun firstTextMs(): Long = deltaMs(speechStartAtMs, firstTextAtMs)

    @Synchronized
    fun firstAudioMs(): Long = deltaMs(speechStartAtMs, firstAudioAtMs)

    @Synchronized
    fun backlog(): Long = backlogMs

    /** 예: `첫 글자 420ms · 첫 음성 810ms · 백로그 96ms` (아직 없으면 `—`) */
    @Synchronized
    fun line(): String = formatLine(firstTextMs(), firstAudioMs(), backlogMs)

    companion object {
        fun deltaMs(startMs: Long, eventMs: Long): Long =
            if (startMs <= 0L || eventMs <= 0L || eventMs < startMs) -1L else eventMs - startMs

        fun formatMs(ms: Long): String = if (ms < 0L) "—" else "${ms}ms"

        fun formatLine(firstTextMs: Long, firstAudioMs: Long, backlogMs: Long): String =
            "첫 글자 ${formatMs(firstTextMs)} · 첫 음성 ${formatMs(firstAudioMs)} · 백로그 ${backlogMs.coerceAtLeast(0L)}ms"
    }
}

/**
 * ⑤ `v1.8.6-LIVE-SPEECH-PACE-SPEEDUP-01` + v1.8.7 `LIVE-FASTEST-SPEECH-AND-TEXT-01` 확장 —
 * 번역 음성 배속(1.0 / 1.15 / 1.25 / **1.35(기본)** / 1.5 / 1.65×) + 간결 구어체 지시문.
 */
object LiveSpeechRatePolicy {
    const val RATE_1_0 = "1.0"
    const val RATE_1_15 = "1.15"
    const val RATE_1_25 = "1.25"
    const val RATE_1_35 = "1.35"
    const val RATE_1_5 = "1.5"
    const val RATE_1_65 = "1.65"
    val RATES = listOf(RATE_1_0, RATE_1_15, RATE_1_25, RATE_1_35, RATE_1_5, RATE_1_65)
    /** v1.8.7: 기본 1.35× 승격 — 실기기 "아직도 조금 느려" → 50ms+1.35× "괜찮은데" 반영 */
    const val DEFAULT_RATE_KEY = RATE_1_35
    const val MIN_RATE = 1.0f
    const val MAX_RATE = 1.65f
    const val FALLBACK_RATE = 1.0f

    fun normalize(key: String?): String {
        val k = key?.trim().orEmpty()
        return if (k in RATES) k else DEFAULT_RATE_KEY
    }

    fun rate(key: String?): Float = normalize(key).toFloat().coerceIn(MIN_RATE, MAX_RATE)

    fun label(key: String?): String {
        val k = normalize(key)
        // v1.8.8 `v1.8.8-SPEECH-RATE-DEFAULT-135-01`: 1.5×·1.65× 는 실기기에서 말이 씹혀 `(씹힘 주의)` 표시(값은 유지)
        return when {
            k == DEFAULT_RATE_KEY -> "${k}× (권장)"
            k == RATE_1_5 || k == RATE_1_65 -> "${k}×${com.balni.translator.shared.v188.SpeechRateHintV188.CAUTION_SUFFIX}"
            else -> "${k}×"
        }
    }

    /** v1.8.8: 말이 씹힐 수 있는 주의 배속인가(1.5× / 1.65×) */
    fun isCautionRate(key: String?): Boolean = normalize(key) == RATE_1_5 || normalize(key) == RATE_1_65

    /** 기기가 배속을 지원하지 않거나 예외가 나면 1.0× 안전 폴백 */
    fun safeRate(requested: Float, supported: Boolean): Float =
        if (!supported || !requested.isFinite()) FALLBACK_RATE else requested.coerceIn(MIN_RATE, MAX_RATE)

    /** 비-Live TextToSpeech.setSpeechRate 에 쓸 배속 — 기존 TTS 속도 설정 × Live 배속(0.5~2.0 범위로 클램프) */
    fun combinedTtsRate(ttsSpeedRate: Float, liveRateKey: String?): Float {
        val base = if (ttsSpeedRate.isFinite() && ttsSpeedRate > 0f) ttsSpeedRate else 1.0f
        return (base * rate(liveRateKey)).coerceIn(0.5f, 2.0f)
    }

    /** Live systemInstruction 에 붙이는 간결 구어체 지시문(v1.8.7 부터 즉시 동시통역 톤 문구를 함께 붙인다) */
    const val CONCISE_STYLE_CLAUSE =
        "Use natural, concise spoken wording like a quick interpreter — short conversational sentences, no filler words, no explanations or commentary."

    /** v1.8.7: setup 지시문에 붙일 최종 스타일 절 — 기존 간결 구어체 + 더 짧고 즉각적인 동시통역 톤 */
    fun styleClause(): String = CONCISE_STYLE_CLAUSE + " " + com.balni.translator.shared.v187.LiveInterpreterToneV187.CLAUSE

    fun conciseStyleClause(): String = styleClause()
}

/**
 * ⑧ `v1.8.6-MINE-TURN-NO-GLASSES-AUDIO-01` — 내 말(`me`) 턴 번역 음성 출력 정책.
 *  · `끄기(자막만)` (기본)  — 내 말 턴 소리는 아예 내지 않는다
 *  · `폰 스피커만(상대방용)` — 폰 내장 스피커로만 (안경 스피커 0건)
 *  · `안경 스피커`         — 기존처럼 안경(블루투스) 스피커
 * 상대 말(`other`) 턴은 설정과 무관하게 기존처럼 안경 스피커로 출력한다.
 */
object MineTurnAudioPolicy {
    const val MODE_MUTE = "mute"
    const val MODE_PHONE = "phone"
    const val MODE_GLASSES = "glasses"
    val MODES = listOf(MODE_MUTE, MODE_PHONE, MODE_GLASSES)
    const val DEFAULT_MODE = MODE_MUTE

    fun normalize(mode: String?): String {
        val m = mode?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (m in MODES) m else DEFAULT_MODE
    }

    fun label(mode: String?): String = when (normalize(mode)) {
        MODE_PHONE -> "폰 스피커만 (상대방용)"
        MODE_GLASSES -> "안경 스피커"
        else -> "끄기 (자막만)"
    }

    /** 내 말 턴에서 소리를 내지 않는가 */
    fun shouldSilence(mineTurn: Boolean, mode: String?): Boolean =
        mineTurn && normalize(mode) == MODE_MUTE

    /** 폰 내장 스피커로 보내야 하는가(안경 스피커 금지) */
    fun preferBuiltinSpeaker(mineTurn: Boolean, mode: String?): Boolean =
        mineTurn && normalize(mode) == MODE_PHONE

    /** 안경(기본 연결) 스피커로 재생해도 되는가 — 상대 말 턴은 항상 허용 */
    fun allowsGlassesSpeaker(mineTurn: Boolean, mode: String?): Boolean =
        !mineTurn || normalize(mode) == MODE_GLASSES

    /** 이 턴 · 설정에서 재생 자체가 있는가 */
    fun shouldPlay(mineTurn: Boolean, mode: String?): Boolean = !shouldSilence(mineTurn, mode)
}

/**
 * ⑥ `v1.8.6-GLASSES-GREEN-RECT-REMAINING-3-AB-01` (D2) — 안경 밝기 폴백을 `Balni 내비` 의
 * `HudBrightnessPolicy` 곡선(일출 후 주간 1.0 · 일출 전/일몰 후 야간 0.40)과 맞춘다.
 * (v1.8.5 까지는 `EcoModePolicy` 폴백 0.5 를 썼다.)
 */
object GlassesBrightnessCurveV186 {
    const val DAY_BRIGHTNESS = 1.0f
    const val MIN_BRIGHTNESS_LEVEL = 4
    const val MAX_BRIGHTNESS_LEVEL = 10
    /** 야간 최소 밝기 4단계 = 0.40 (내비 HudBrightnessPolicy 와 같은 값) */
    const val NIGHT_BRIGHTNESS = MIN_BRIGHTNESS_LEVEL / MAX_BRIGHTNESS_LEVEL.toFloat()

    /** 태양 적위(도) 근사 — 내비 HudBrightnessPolicy 와 같은 식 */
    fun solarDeclinationDeg(dayOfYear: Int): Double {
        val n = dayOfYear.coerceIn(1, 366)
        return 23.44 * kotlin.math.sin(Math.toRadians(360.0 / 365.0 * (284 + n)))
    }

    /** 일출·일몰(분) 근사 — 위도·경도·표준자오선 기준(내비와 동일) */
    fun sunriseSunsetMinutes(
        dayOfYear: Int,
        latitudeDeg: Double = 37.52,
        longitudeDeg: Double = 126.68,
        standardMeridianDeg: Double = 135.0
    ): Pair<Int, Int>? {
        val decl = Math.toRadians(solarDeclinationDeg(dayOfYear))
        val phi = Math.toRadians(latitudeDeg)
        val cosH = -kotlin.math.tan(phi) * kotlin.math.tan(decl) -
            kotlin.math.sin(Math.toRadians(0.833)) / kotlin.math.cos(phi) / kotlin.math.cos(decl)
        if (cosH < -1.0 || cosH > 1.0) return null
        val hourAngleDeg = Math.toDegrees(kotlin.math.acos(cosH))
        val solarNoonMin = 720.0 + 4.0 * (standardMeridianDeg - longitudeDeg)
        val halfDayMin = hourAngleDeg * 4.0
        val sunrise = (solarNoonMin - halfDayMin).toInt().coerceIn(0, 1439)
        val sunset = (solarNoonMin + halfDayMin).toInt().coerceIn(0, 1439)
        return Pair(sunrise, sunset)
    }

    /** 일출 전·일몰 후 = 야간(내비 isNightTime 과 같은 규칙) */
    fun isNight(minuteOfDay: Int, sunriseMin: Int, sunsetMin: Int): Boolean {
        if (sunriseMin == sunsetMin) return false
        return if (sunriseMin < sunsetMin) minuteOfDay < sunriseMin || minuteOfDay >= sunsetMin
        else minuteOfDay >= sunsetMin && minuteOfDay < sunriseMin
    }

    /** 시각(분) → 폴백 밝기 — 주간 1.0 · 야간 0.40 */
    fun brightnessAt(minuteOfDay: Int, sunriseMin: Int, sunsetMin: Int): Float =
        if (isNight(minuteOfDay, sunriseMin, sunsetMin)) NIGHT_BRIGHTNESS else DAY_BRIGHTNESS

    /** 지금 시각의 폴백 밝기(일출·일몰을 못 구하면 주간으로 본다) */
    fun fallbackBrightness(minuteOfDay: Int, dayOfYear: Int): Float {
        val ss = sunriseSunsetMinutes(dayOfYear) ?: return DAY_BRIGHTNESS
        return brightnessAt(minuteOfDay, ss.first, ss.second)
    }

    /** 0..1 밝기 → 내비와 같은 1~10 단계(최소 4단계) */
    fun brightnessLevel(brightness: Float): Int {
        if (!brightness.isFinite()) return MAX_BRIGHTNESS_LEVEL
        return (brightness.coerceIn(0f, 1f) * MAX_BRIGHTNESS_LEVEL).roundToInt()
            .coerceIn(MIN_BRIGHTNESS_LEVEL, MAX_BRIGHTNESS_LEVEL)
    }
}

/**
 * ⑨ `v1.8.6-LIVE-MINE-HANGUL-PRONUNCIATION-01` — **가나 → 한글 독음 즉시 변환기** + 한자 독음 경량 보강 요청/파싱.
 *  · Live `me` 턴은 서버 응답에 `pronunciation_hangul` 필드가 없으므로(출력은 자막 텍스트 한 줄) 여기서 만든다.
 *  · 가나는 즉시 한글 독음으로 바꾼다(ひらがな·カタカナ · 촉음 っ · 발음 ん · 장음 ー · 요음 きゃ 등).
 *  · 한자가 남아 있으면 가나 변환본을 먼저 보여 주고, 필요할 때 경량 Gemini 호출로 한자 독음까지 채운다.
 */
object KanaHangulV186 {
    /** 초성 인덱스: ㄱ ㄲ ㄴ ㄷ ㄸ ㄹ ㅁ ㅂ ㅃ ㅅ ㅆ ㅇ ㅈ ㅉ ㅊ ㅋ ㅌ ㅍ ㅎ */
    private const val CHOSEONG = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private const val JUNGSEONG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"

    private fun syllable(initial: Char, vowel: Char, final: Int = 0): Char {
        val idx = CHOSEONG.indexOf(initial)
        val i = if (idx >= 0) idx else 11 // 없으면 ㅇ
        val v = JUNGSEONG.indexOf(vowel).coerceAtLeast(0)
        return (0xAC00 + (i * 21 + v) * 28 + final).toChar()
    }

    private fun finalIndexOf(ch: Char): Int = if (ch in '가'..'힣') (ch.code - 0xAC00) % 28 else -1

    private fun attachFinal(prev: Char, finalIndex: Int): Char {
        if (prev !in '가'..'힣') return prev
        val cur = finalIndexOf(prev)
        if (cur != 0) return prev
        return (prev.code + finalIndex).toChar()
    }

    /** 가나 한 글자 → (초성, 중성) 대응표 — 가나를 히라가나로 통일해 키로 쓴다 */
    private val KANA: Map<Char, Pair<Char, Char>> = buildMap {
        fun put(initial: Char, vararg pairs: Pair<String, String>) {
            for ((kana, vowel) in pairs) put(kana[0], initial to vowel[0])
        }
        put('ㅇ', "あ" to "ㅏ", "い" to "ㅣ", "う" to "ㅜ", "え" to "ㅔ", "お" to "ㅗ",
            "ぁ" to "ㅏ", "ぃ" to "ㅣ", "ぅ" to "ㅜ", "ぇ" to "ㅔ", "ぉ" to "ㅗ")
        put('ㅋ', "か" to "ㅏ", "き" to "ㅣ", "く" to "ㅜ", "け" to "ㅔ", "こ" to "ㅗ", "ゕ" to "ㅏ", "ゖ" to "ㅔ")
        put('ㅅ', "さ" to "ㅏ", "し" to "ㅣ", "す" to "ㅡ", "せ" to "ㅔ", "そ" to "ㅗ")
        put('ㅌ', "た" to "ㅏ", "ち" to "ㅣ", "つ" to "ㅡ", "て" to "ㅔ", "と" to "ㅗ")
        put('ㄴ', "な" to "ㅏ", "に" to "ㅣ", "ぬ" to "ㅜ", "ね" to "ㅔ", "の" to "ㅗ")
        put('ㅎ', "は" to "ㅏ", "ひ" to "ㅣ", "ふ" to "ㅜ", "へ" to "ㅔ", "ほ" to "ㅗ")
        put('ㅁ', "ま" to "ㅏ", "み" to "ㅣ", "む" to "ㅜ", "め" to "ㅔ", "も" to "ㅗ")
        put('ㅇ', "や" to "ㅑ", "ゆ" to "ㅠ", "よ" to "ㅛ", "ゃ" to "ㅑ", "ゅ" to "ㅠ", "ょ" to "ㅛ")
        put('ㄹ', "ら" to "ㅏ", "り" to "ㅣ", "る" to "ㅜ", "れ" to "ㅔ", "ろ" to "ㅗ")
        put('ㅇ', "わ" to "ㅘ", "ゐ" to "ㅣ", "ゑ" to "ㅔ", "を" to "ㅗ", "ゎ" to "ㅘ")
        put('ㄱ', "が" to "ㅏ", "ぎ" to "ㅣ", "ぐ" to "ㅜ", "げ" to "ㅔ", "ご" to "ㅗ")
        put('ㅈ', "ざ" to "ㅏ", "じ" to "ㅣ", "ず" to "ㅡ", "ぜ" to "ㅔ", "ぞ" to "ㅗ")
        put('ㄷ', "だ" to "ㅏ", "ぢ" to "ㅣ", "づ" to "ㅡ", "で" to "ㅔ", "ど" to "ㅗ")
        put('ㅂ', "ば" to "ㅏ", "び" to "ㅣ", "ぶ" to "ㅜ", "べ" to "ㅔ", "ぼ" to "ㅗ")
        put('ㅍ', "ぱ" to "ㅏ", "ぴ" to "ㅣ", "ぷ" to "ㅜ", "ぺ" to "ㅔ", "ぽ" to "ㅗ")
        put('ㅂ', "ゔ" to "ㅜ")
    }

    /** 요음(きゃ など) — 앞 가나 + 작은 ゃ/ゅ/ょ */
    private val YOON: Map<String, Pair<Char, Char>> = mapOf(
        "きゃ" to ('ㄱ' to 'ㅑ'), "きゅ" to ('ㄱ' to 'ㅠ'), "きょ" to ('ㄱ' to 'ㅛ'),
        "しゃ" to ('ㅅ' to 'ㅑ'), "しゅ" to ('ㅅ' to 'ㅠ'), "しょ" to ('ㅅ' to 'ㅛ'),
        "ちゃ" to ('ㅊ' to 'ㅑ'), "ちゅ" to ('ㅊ' to 'ㅠ'), "ちょ" to ('ㅊ' to 'ㅛ'),
        "にゃ" to ('ㄴ' to 'ㅑ'), "にゅ" to ('ㄴ' to 'ㅠ'), "にょ" to ('ㄴ' to 'ㅛ'),
        "ひゃ" to ('ㅎ' to 'ㅑ'), "ひゅ" to ('ㅎ' to 'ㅠ'), "ひょ" to ('ㅎ' to 'ㅛ'),
        "みゃ" to ('ㅁ' to 'ㅑ'), "みゅ" to ('ㅁ' to 'ㅠ'), "みょ" to ('ㅁ' to 'ㅛ'),
        "りゃ" to ('ㄹ' to 'ㅑ'), "りゅ" to ('ㄹ' to 'ㅠ'), "りょ" to ('ㄹ' to 'ㅛ'),
        "ぎゃ" to ('ㄱ' to 'ㅑ'), "ぎゅ" to ('ㄱ' to 'ㅠ'), "ぎょ" to ('ㄱ' to 'ㅛ'),
        "じゃ" to ('ㅈ' to 'ㅑ'), "じゅ" to ('ㅈ' to 'ㅠ'), "じょ" to ('ㅈ' to 'ㅛ'),
        "びゃ" to ('ㅂ' to 'ㅑ'), "びゅ" to ('ㅂ' to 'ㅠ'), "びょ" to ('ㅂ' to 'ㅛ'),
        "ぴゃ" to ('ㅍ' to 'ㅑ'), "ぴゅ" to ('ㅍ' to 'ㅠ'), "ぴょ" to ('ㅍ' to 'ㅛ'),
        "ふぁ" to ('ㅎ' to 'ㅘ'), "ふぃ" to ('ㅎ' to 'ㅟ'), "ふぇ" to ('ㅎ' to 'ㅞ'), "ふぉ" to ('ㅎ' to 'ㅝ'),
        "てぃ" to ('ㅌ' to 'ㅣ'), "でぃ" to ('ㄷ' to 'ㅣ'), "とぅ" to ('ㅌ' to 'ㅜ'), "どぅ" to ('ㄷ' to 'ㅜ'),
        "うぃ" to ('ㅇ' to 'ㅟ'), "うぇ" to ('ㅇ' to 'ㅞ'), "うぉ" to ('ㅇ' to 'ㅝ'),
        "しぇ" to ('ㅅ' to 'ㅔ'), "じぇ" to ('ㅈ' to 'ㅔ'), "ちぇ" to ('ㅊ' to 'ㅔ'),
        "つぁ" to ('ㅊ' to 'ㅏ'), "つぃ" to ('ㅊ' to 'ㅣ'), "つぇ" to ('ㅊ' to 'ㅔ'), "つぉ" to ('ㅊ' to 'ㅗ'),
        "ゔぁ" to ('ㅂ' to 'ㅏ'), "ゔぃ" to ('ㅂ' to 'ㅣ'), "ゔぇ" to ('ㅂ' to 'ㅔ'), "ゔぉ" to ('ㅂ' to 'ㅗ'),
        "きぇ" to ('ㄱ' to 'ㅔ'), "ぎぇ" to ('ㄱ' to 'ㅔ')
    )

    private fun toHiragana(ch: Char): Char = if (ch in '\u30A1'..'\u30F6') (ch.code - 0x60).toChar() else ch

    fun isKana(ch: Char): Boolean = ch in '\u3041'..'\u3096' || ch in '\u30A1'..'\u30FA' || ch == '\u30FC' || ch == 'ー'

    fun containsKana(text: String): Boolean = text.any { isKana(it) }

    /** CJK 통합 한자(々 포함) — 가나 변환만으로는 독음을 알 수 없는 글자 */
    fun containsKanji(text: String): Boolean = text.any { it in '\u4E00'..'\u9FFF' || it == '々' }

    /** 가나를 한글 독음으로 즉시 변환한다. 한자·라틴·숫자·문장부호는 그대로 둔다. */
    fun transcribe(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        val out = StringBuilder(text.length + 8)
        var i = 0
        while (i < text.length) {
            val orig = text[i]
            val ch = toHiragana(orig)
            // 요음(2글자) 먼저
            if (i + 1 < text.length) {
                val next = toHiragana(text[i + 1])
                val pair = "$ch$next"
                if (next == 'ゃ' || next == 'ゅ' || next == 'ょ' || next == 'ぁ' || next == 'ぃ' || next == 'ぅ' || next == 'ぇ' || next == 'ぉ') {
                    val y = YOON[pair]
                    if (y != null) {
                        out.append(syllable(y.first, y.second))
                        i += 2
                        continue
                    }
                }
            }
            when {
                ch == 'っ' -> {
                    // 촉음 — 앞 한글 음절 받침 ㅅ (がっこう → 갓코오)
                    if (out.isNotEmpty()) {
                        val prev = out[out.length - 1]
                        val attached = attachFinal(prev, 19)
                        if (attached != prev) out.setCharAt(out.length - 1, attached)
                    }
                }
                ch == 'ん' -> {
                    // ん — 앞 음절 받침 ㄴ (ほん → 혼)
                    if (out.isNotEmpty()) {
                        val prev = out[out.length - 1]
                        val attached = attachFinal(prev, 4)
                        if (attached != prev) out.setCharAt(out.length - 1, attached)
                    }
                }
                ch == 'ー' || orig == 'ー' || ch == '\u30FC' -> {
                    // 장음 — 생략(コーヒー → 코히)
                }
                KANA.containsKey(ch) -> {
                    val p = KANA[ch]!!
                    out.append(syllable(p.first, p.second))
                }
                else -> out.append(ch)
            }
            i++
        }
        return out.toString().replace(Regex("[ \\t]+"), " ").trim()
    }

    /** 변환 결과가 한글 독음으로 쓸 만한가(한글 음절 1개 이상) */
    fun hasHangulReading(text: String): Boolean = text.any { it in '가'..'힣' }

    /** 한자 독음 경량 보강이 필요한가 — 가나/한자가 있고 한자가 남아 있을 때(일본어 대상) */
    fun needsReadingHint(text: String, targetLang: String): Boolean {
        val base = targetLang.trim().lowercase(Locale.ROOT).substringBefore('-')
        return base == "ja" && containsKanji(text)
    }

    /** 한자 독음 경량 보강 요청 본문(:generateContent) — 출력은 한글 독음 한 줄만 */
    fun buildReadingRequestJson(japaneseText: String): String {
        val prompt = "Write ONLY how a Korean speaker reads this Japanese sentence aloud, as Hangul syllables. " +
            "Read all kanji in Japanese (kana reading) and write the whole reading in Hangul only. " +
            "No quotes, no explanation, no romaji.\n\n$japaneseText"
        return "{\"contents\":[{\"parts\":[{\"text\":${MiniJson.quote(prompt)}}]}]," +
            "\"generationConfig\":{\"temperature\":0,\"maxOutputTokens\":128}}"
    }

    /** 경량 보강 응답 JSON → 한글 독음(정규화). 실패하면 빈 문자열 */
    fun parseReadingText(responseJson: String): String {
        val root = runCatching { MiniJson.parseObject(responseJson) }.getOrNull() ?: return ""
        val candidates = root["candidates"] as? List<*> ?: return ""
        val first = candidates.firstOrNull().asMap() ?: return ""
        val parts = first["content"].asMap()?.get("parts") as? List<*> ?: return ""
        val raw = parts.firstOrNull().asMap()?.str("text").orEmpty()
        val norm = com.balni.translator.shared.text.HangulPronunciation.normalize(raw)
        return norm
    }
}

/** ⑦ `v1.8.6-CRASH-FREEZE-GUARD-AND-LOG-01` — 재기동 시 직전 크래시 기록 안내 */
object CrashNoticePolicy {
    /** 재기동 상단 안내 — 새 기록이 있을 때만 */
    fun restartNotice(entryCount: Int, lastShownCount: Int): String {
        if (entryCount <= lastShownCount || entryCount <= 0) return ""
        return "⚠ 직전 오류 기록 ${entryCount}건 — ⚙️ 설정 하단 '자가 크래시 기록'에서 확인하세요"
    }
}
