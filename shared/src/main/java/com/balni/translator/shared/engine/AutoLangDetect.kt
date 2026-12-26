package com.balni.translator.shared.engine

import com.balni.translator.shared.lang.LangRegistry

/**
 * v1.4 #18 — 자동 언어 감지 모드(선택 · 기본 OFF). v1.5: [LangRegistry] 단일 표에서 파생.
 *
 *  · 언어 선택 그리드의 `🌐 자동 감지` 칩 1개로 켠다. 기존 18개 언어는 수동 그대로.
 *  · 상대 턴 발화에서 Gemini 가 준 `detected_lang` 을 신뢰도와 함께 본다.
 *     - 지원 18개 언어면 그 언어로 번역하고 뱃지·답장 제안을 그 언어로 맞춘다.
 *     - 지원 밖이면 "감지한 언어(OO)는 지원 밖" 안내 + Gemini 한국어 번역은 버리지 않고 원문과 함께 보여 준다(v1.5).
 *     - 0.5초 미만 짧은 발화·저신뢰도(0.6 미만)·한국어로 감지되면 직전 언어 유지.
 *  · **자동 턴 전환은 하지 않는다** — 방향은 계속 턴(나/상대)으로만 정한다(수동 1탭 유지).
 *  · 추가 API 호출 0회 — 기존 Gemini 응답의 `detected_lang`·`confidence` 를 쓴다.
 */
object AutoLangDetect {

    const val MIN_CONFIDENCE = 0.6
    const val MIN_UTTERANCE_MS = 500L

    /** v1.5: 지원 18개 언어 — [LangRegistry] 에서 파생 */
    val SUPPORTED: List<String> = LangRegistry.AUTO_DETECT_CODES

    sealed class Decision {
        /** 지원 언어로 감지 — 그 언어로 번역 */
        data class Switch(val targetLang: String, val display: String) : Decision()
        /** 지원 밖 언어 — 한국어 번역이 있으면 함께 표시 + 안내 */
        data class Unsupported(val detected: String, val notice: String) : Decision()
        /** 짧은 발화·저신뢰도·한국어·미감지 — 직전 언어 유지 */
        data class Keep(val reason: String) : Decision()
    }

    /** `detected_lang` 문자열 정규화 — 지원 18개 코드 또는 "ko"/원문 대문자 */
    fun normalizeDetected(raw: String?): String = LangRegistry.normalizeDetected(raw)

    fun displayName(code: String): String = LangRegistry.label(code)

    /**
     * v1.7.1-AUTOLANG-OFFLINE-MLKIT-01: 자동 감지 모드에서 실제로 쓸 대상 언어.
     * 자동 감지가 지원 언어를 잡았으면 그 언어, 아니면 수동으로 고른 언어([manualTargetLang]).
     * 오프라인 ML Kit 폴백·데이터 절약 STT·TTS 가 모두 이 값 하나를 쓴다.
     */
    fun effectiveTargetLang(autoLangMode: Boolean, detected: String, manualTargetLang: String): String =
        if (autoLangMode && detected.isNotBlank()) detected else manualTargetLang

    fun unsupportedNotice(detected: String): String =
        "감지한 언어(${if (detected.isBlank()) "알 수 없음" else detected})는 지원 밖 — 원문만 보여 드려요"

    /** v1.5-AUTO-DETECT-02: 지원 밖 언어 안내 — Gemini 한국어 번역이 있으면 보존한다는 문구 */
    fun unsupportedNoticeKeptTranslation(detected: String): String =
        "감지한 언어(${if (detected.isBlank()) "알 수 없음" else detected})는 지원 밖 — 한국어 번역은 그대로 보여 드려요"

    /**
     * @param detectedLang Gemini 응답의 detected_lang
     * @param confidence Gemini 응답 confidence (0..1)
     * @param utteranceMs 발화 길이(ms) — 모르면 0 (텍스트 입력은 제한 없음)
     */
    fun decide(detectedLang: String?, confidence: Double, utteranceMs: Long, fromText: Boolean = false): Decision {
        val code = normalizeDetected(detectedLang)
        if (code.isEmpty()) return Decision.Keep("no_detected_lang")
        if (code == "ko") return Decision.Keep("korean")
        if (!fromText && utteranceMs in 1 until MIN_UTTERANCE_MS) return Decision.Keep("too_short")
        if (confidence > 0.0 && confidence < MIN_CONFIDENCE) return Decision.Keep("low_confidence")
        if (code in SUPPORTED) return Decision.Switch(code, displayName(code))
        return Decision.Unsupported(detectedLang?.trim().orEmpty().ifBlank { code }, unsupportedNotice(detectedLang?.trim().orEmpty().ifBlank { code }))
    }
}
