package com.balni.translator.shared.fallback

import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.lang.LangRegistry
import java.util.Locale

/**
 * 1차(온라인 Gemini) → 2차(오프라인 ML Kit) 폴백 사다리 — 순수 Kotlin/JVM.
 *
 *  · API 실패(타임아웃·네트워크·429 한도·503·키 오류), 인터넷 없음, API 키 공란, 하루 한도 소진이면
 *    **자동으로 ML Kit 온디바이스 번역**으로 내려간다.
 *  · ML Kit 은 ko↔en/ja/zh(간체) 만 지원 — 번체(대만 zh-TW)·태국·베트남·유럽어는 오프라인 번역 불가 안내를 띄운다.
 *    지원하지 않는 언어를 `en` 으로 몰래 바꾸지 않는다.
 *  · **SAFETY 차단**은 폴백하지 않는다 — ML Kit 으로 조용히 넘어가지 않고 전용 안내를 띄운다(v1.1).
 *  · ML Kit 은 한국어 ↔ 현지어 번역만 하므로 **한글 발음·문맥 표기는 없다**(`문맥 없음` 배지 + 온라인 안내).
 */
enum class TranslationLane { GEMINI, MLKIT }

data class FallbackDecision(
    val lane: TranslationLane,
    val reason: String,
    val userMessage: String = "",
    /** ML Kit 이 이 언어쌍을 지원하는가 */ 
    val supported: Boolean = true,
    /** Gemini SAFETY 차단 — 재시도·ML Kit 폴백 금지 */ 
    val safetyBlock: Boolean = false
)

object FallbackPolicy {

    const val KIND_NO_KEY = "NO_KEY"
    const val KIND_AUTH = "AUTH"
    const val KIND_RATE_LIMIT = "RATE_LIMIT"
    const val KIND_SERVER = "SERVER"
    const val KIND_NETWORK = "NETWORK"
    const val KIND_TIMEOUT = "TIMEOUT"
    const val KIND_BAD_REQUEST = "BAD_REQUEST"
    const val KIND_EMPTY_RESPONSE = "EMPTY_RESPONSE"
    const val KIND_OFFLINE = "OFFLINE"
    const val KIND_CAPTIVE = "CAPTIVE"
    const val KIND_EXHAUSTED = "EXHAUSTED"
    const val KIND_SAFETY = "SAFETY"
    /** v1.7.1-SESSION-GEN-GUARD-01: 세션 종료·새 세션이라 요청을 취소함 — ML Kit 폴백 금지 */
    const val KIND_CANCELLED = "CANCELLED"

    const val MLKIT_NO_CONTEXT_BADGE = "문맥 없음"

    val MLKIT_LANGS = setOf("ko", "en", "ja", "zh")

    private val TRADITIONAL_ZH = setOf("zh-tw", "zh_tw", "zh-hant", "zh-hk", "zh-mo")

    fun normalizeLang(code: String): String = code.trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')

    /** 번체 중국어(대만·홍콩)는 ML Kit(간체)에서 번역할 수 없다 — 별도 처리 */
    fun isTraditionalChinese(code: String): Boolean =
        code.trim().lowercase(Locale.ROOT).replace('_', '-') in TRADITIONAL_ZH

    fun supportsMlKit(targetLang: String): Boolean = LangRegistry.supportsMlKit(targetLang)

    /**
     * v1.5-NET-VALIDATED-02: INTERNET 이 있으면 VALIDATED=false 여도 Gemini 를 먼저 시도한다.
     * Android 의 NET_CAPABILITY_VALIDATED 는 OS 연결성 검사(통상 Google 도메인) 성공이 필요해
     * 중국 본토 망·로밍/eSIM 전환 직후·VPN 경유에서 false 가 되기 쉽다 — 이것만으로 캡티브 포털이라 단정하지 않는다.
     */
    fun shouldAttemptGemini(hasInternet: Boolean, validated: Boolean): Boolean = hasInternet

    /** VALIDATED=false 상태에서 실제 요청이 타임아웃·네트워크 오류로 실패했을 때의 차단망·VPN 안내 */
    const val BLOCKED_NETWORK_HINT =
        "인터넷은 있지만 연결 확인이 안 됩니다 — 중국 등 차단망이면 VPN을 켜거나, 오프라인 번역(ML Kit)/오프라인 필수 문장 팩으로 진행합니다"

    /** 호텔·공항 캡티브 포털은 실제 포털 캡처(리디렉트 확인)로만 판정한다 — VALIDATED=false 만으로는 아니다 */
    fun isCaptivePortalCapture(httpStatus: Int, redirectedToLogin: Boolean): Boolean =
        redirectedToLogin && (httpStatus in 200..399)

    /** ML Kit 은 한국어 ↔ 대상 언어 번역만 한다 (한글 발음 없음) */
    fun mlKitDirection(direction: Direction): String = direction.key

    fun decide(
        errorKind: String? = null,
        apiKeyBlank: Boolean = false,
        exhausted: Boolean = false,
        online: Boolean = true,
        captivePortal: Boolean = false,
        targetLang: String,
        modelLabel: String = "Gemini 3.5 Flash-Lite",
        rpdLimit: Int = 500,
        /** v1.5: INTERNET 은 있으나 VALIDATED=false — 실패 시 차단망·VPN 안내를 붙인다 */
        notValidated: Boolean = false,
        /** v1.5: 오프라인 필수 문장 팩이 이 언어로 준비되어 있는가 */
        offlinePackReady: Boolean = false
    ): FallbackDecision {
        val supported = supportsMlKit(targetLang)
        val unsupportedMsg = "오프라인 번역(ML Kit)은 한국어↔영어/일본어/중국어(간체)만 지원합니다 — 인터넷 연결이나 API 키를 확인해 주세요" +
            if (offlinePackReady) " · 대신 `오프라인 필수 문장 팩`을 바로 보여 드릴 수 있어요" else ""
        fun blockedHint(kind: String, base: String): String =
            if (notValidated && (kind == KIND_TIMEOUT || kind == KIND_NETWORK)) "$base — $BLOCKED_NETWORK_HINT" else base

        fun ml(reason: String, message: String): FallbackDecision {
            if (supported) return FallbackDecision(TranslationLane.MLKIT, reason, message, true)
            // v1.5: 지원 밖 언어여도 차단망·VPN 안내와 오프라인 팩 안내를 붙인다
            var msg = unsupportedMsg
            if (notValidated && (reason == KIND_TIMEOUT || reason == KIND_NETWORK)) msg += " — $BLOCKED_NETWORK_HINT"
            return FallbackDecision(TranslationLane.MLKIT, reason, msg, false)
        }

        if (errorKind == KIND_CANCELLED) {
            // 세션 종료로 취소된 요청 — 폴백하지 않고 조용히 버린다
            return FallbackDecision(TranslationLane.GEMINI, KIND_CANCELLED, "")
        }
        if (errorKind == KIND_SAFETY) {
            return FallbackDecision(
                TranslationLane.GEMINI, KIND_SAFETY,
                "안전 정책으로 차단된 표현이 있습니다 — 원문을 그대로 보여 주니 다른 표현으로 다시 말해 주세요",
                supported, safetyBlock = true
            )
        }
        if (apiKeyBlank || errorKind == KIND_NO_KEY) {
            return ml(KIND_NO_KEY, "API 키가 없어 오프라인 번역(ML Kit)으로 진행합니다 — ⚙ → 🔑 API 입력에서 Gemini 키를 넣으면 한글 발음까지 나옵니다")
        }
        if (exhausted || errorKind == KIND_EXHAUSTED) {
            return ml(KIND_EXHAUSTED, "오늘 무료 한도(${rpdLimit}회)를 다 썼어요 — 오프라인 번역(ML Kit)으로 진행합니다. 무료 한도는 태평양 자정(한국 16~17시)에 초기화됩니다")
        }
        if (captivePortal || errorKind == KIND_CAPTIVE) {
            return ml(KIND_CAPTIVE, "Wi-Fi 로그인(캡티브 포털)이 필요해 보입니다 — 오프라인 번역으로 진행합니다. 브라우저에서 Wi-Fi 로그인을 마쳐 주세요")
        }
        if (!online || errorKind == KIND_OFFLINE) {
            return ml(KIND_OFFLINE, "오프라인 모드 — 기기에 받아 둔 ML Kit 번역으로 진행합니다")
        }
        return when (errorKind) {
            null, "" -> FallbackDecision(TranslationLane.GEMINI, "OK", "", supported)
            KIND_AUTH -> ml(KIND_AUTH, "API 키가 올바르지 않거나 권한이 없습니다 — 오프라인 번역으로 진행합니다. ⚙ → 🔑 API 입력에서 키를 확인해 주세요")
            KIND_RATE_LIMIT -> ml(KIND_RATE_LIMIT, "${modelLabel} 요청 한도에 걸렸습니다 — 오프라인 번역으로 진행합니다. 잠시 후 다시 시도해 주세요")
            KIND_TIMEOUT, KIND_NETWORK -> ml(errorKind, blockedHint(errorKind, "인터넷 연결이 느리거나 끊겼습니다 — 오프라인 번역으로 진행합니다"))
            KIND_SERVER -> ml(KIND_SERVER, "${modelLabel} 서버 오류 — 오프라인 번역으로 진행합니다")
            KIND_BAD_REQUEST -> ml(KIND_BAD_REQUEST, "요청이 거부되었습니다 — 오프라인 번역으로 진행합니다. 설정의 모델 ID(${modelLabel})를 확인해 주세요")
            KIND_EMPTY_RESPONSE -> ml(KIND_EMPTY_RESPONSE, "응답을 해석하지 못했습니다 — 오프라인 번역으로 진행합니다")
            else -> ml(errorKind, "온라인 번역에 실패해 오프라인 번역으로 진행합니다")
        }
    }

    /** ML Kit 결과를 안경/폰에서 보여 줄 때 붙이는 안내 한 줄 */
    fun mlKitNotice(targetLang: String, direction: Direction): String = when {
        !supportsMlKit(targetLang) -> "오프라인 번역 미지원 언어"
        direction == Direction.KO_TO_TARGET -> "오프라인 번역(ML Kit) · 한글 발음은 온라인에서"
        else -> "오프라인 번역(ML Kit) · 문맥 없음"
    }
}
