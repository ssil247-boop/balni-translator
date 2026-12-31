package com.balni.translator.shared.v188

import java.util.Locale

/**
 * v1.8.8 (`versionCode 21`) 정책 — 순수 Kotlin/JVM.
 *
 *  ① `v1.8.8-KEEP-AUTODETECT-ACROSS-RESTART-01` — [AutoDetectRestartV188]:
 *     통역 정지 → 재시작(`startSession`) 때 `autoDetectedLang = ""` 한 줄이 방금 감지한 스페인어(`es`) 등을 지워
 *     내 말이 기본값 `ja` 로 돌아가던 버그 수정. 자동 감지 모드(`prefs.autoLangMode`)면 감지 언어를 그대로 유지하고,
 *     사용자가 대상 언어를 직접 바꾸거나 자동 감지 모드를 끌 때(`onTargetLangChanged`)만 리셋한다.
 *  ② `v1.8.8-KEEP-AUTODETECT-ACROSS-RESTART-01` 보강 — [LiveAutoRefineV188]:
 *     Live 입력 원문이 듣는 중(`final = false`)에도 판별이 애매하면(`needsRefine`) 길이가 충분할 때
 *     경량 언어 판별을 1회 보조 호출한다 — 같은 글자 수에서 반복 호출하지 않도록 성장량·쿨다운 가드.
 *  ③ `v1.8.8-SPEECH-RATE-DEFAULT-135-01` — [SpeechRateHintV188]: 번역 음성 배속 기본값 `1.35×` 유지·고정,
 *     `1.5×`·`1.65×` 는 실기기에서 말이 씹혀 `(씹힘 주의)` 표시(값 자체는 유지 — 기존 저장값도 정상 동작).
 *  ④ `v1.8.8-GLASSES-GREEN-RECT-FW-LEVEL-01` — 안경 녹색 사각형은 실측(밝기 0.07·1.0 · 검정 비트맵 · 밝은 패턴 모두 재현)만
 *     `docs/translator-v1-8-7-green-rect-diff.md` 에 기록. 추측 수정 없음, 진단 모드 기본 off 유지.
 */
object AutoDetectRestartV188 {
    /**
     * 세션 시작(`startSession`) 때 `autoDetectedLang` 을 지울지 —
     * 자동 감지 모드가 꺼져 있을 때만 지운다. 자동 감지 모드면 방금 잡은 감지 언어(예 `es`)를 유지.
     */
    fun shouldResetOnStart(autoLangMode: Boolean): Boolean = !autoLangMode

    /** 세션 시작 시 반영할 감지 언어 — 자동 감지 모드면 기존 값 유지, 아니면 빈 값 */
    fun carried(autoLangMode: Boolean, current: String): String =
        if (autoLangMode) current.trim().lowercase(Locale.ROOT) else ""

    /** 사용자가 대상 언어를 직접 바꿨거나 자동 감지 모드를 끌 때(onTargetLangChanged)만 리셋 */
    fun resetOnManualChange(): String = ""

    /**
     * 재시작 직후 내 말(`me`) 차례에 쓸 Live 대상 언어 —
     * 자동 감지 모드에서 감지 언어가 있으면 그 언어(예 `es`), 없으면 기본 대상 언어(`ja`).
     */
    fun activeTargetAfterRestart(autoLangMode: Boolean, detected: String, manualTarget: String): String {
        val d = detected.trim().lowercase(Locale.ROOT)
        return if (autoLangMode && d.isNotBlank() && d != "ko") d else manualTarget
    }
}

/**
 * ② `v1.8.8-KEEP-AUTODETECT-ACROSS-RESTART-01` 보강 — 듣는 중 보조 판별 가드.
 *
 * Live `inputTranscription` 은 단어가 붙을 때마다 조각으로 온다. 판별 점수가 낮거나 팽팽해 `needsRefine` 이면
 * 확정(`final = true`)까지 기다리지 않고, 일정 길이 이상일 때 경량 판별을 1회 보조 호출한다.
 * 같은 조각에서 반복 호출하지 않도록 ⓐ 처음 1회는 `MIN_MID_CHARS` 이상일 때만
 * ⓑ 이후에는 마지막 호출보다 `MIN_NEW_CHARS` 이상 길어졌거나 `COOLDOWN_MS` 가 지났을 때만.
 */
object LiveAutoRefineV188 {
    const val MIN_MID_CHARS = 12
    const val MIN_NEW_CHARS = 10
    const val COOLDOWN_MS = 5_000L

    fun shouldRefine(
        final: Boolean,
        needsRefine: Boolean,
        textLen: Int,
        lastRefineLen: Int,
        sinceLastMs: Long
    ): Boolean {
        if (!needsRefine) return false
        if (final) return true
        if (textLen < MIN_MID_CHARS) return false
        if (lastRefineLen <= 0) return true
        return (textLen - lastRefineLen) >= MIN_NEW_CHARS || sinceLastMs >= COOLDOWN_MS
    }
}

/**
 * ③ `v1.8.8-SPEECH-RATE-DEFAULT-135-01` — 배속 `1.5×`·`1.65×` 주의 표시.
 * 발니님 실기기 확인(2026-12-31 10:38~10:52): `1.65×` 뭉개짐 · `1.5×`도 말이 좀 씹힘 → "1.35가 좋겠어".
 * 기본값은 `1.35×` 유지·고정, `1.5×`·`1.65×` 는 값 자체를 유지하되 라벨에 `(씹힘 주의)` 를 붙인다.
 */
object SpeechRateHintV188 {
    const val CAUTION_SUFFIX = " (씹힘 주의)"
    val CAUTION_RATES = setOf("1.5", "1.65")
    const val NOTE = "기본 1.35× 고정 — 실기기에서 가장 빠르고 자연스러운 배속입니다. 1.5×·1.65× 는 말이 씹힐 수 있어 (씹힘 주의)로 표시합니다. 기기가 배속 재생을 지원하지 않으면 자동으로 1.0× 로 재생합니다."

    fun isCaution(rateKey: String?): Boolean = rateKey?.trim() in CAUTION_RATES

    fun cautionSuffix(rateKey: String?): String = if (isCaution(rateKey)) CAUTION_SUFFIX else ""
}
