package com.balni.translator.phone

import com.balni.translator.shared.engine.GeminiModelPolicy

/**
 * 설정 화면 정책 — 순수 함수(단위 테스트 대상).
 *
 * · API 키는 앞뒤 공백만 다듬어 [SecureKeyStore](EncryptedSharedPreferences)에 저장한다. 비워 저장하면 키를 지운다.
 * · 키 형식은 **경고만** 한다(막지 않는다) — 발급처가 형식을 바꿀 수 있어서.
 * · 저장 상태 요약([maskKey])과 로그에는 키 원문을 절대 보여 주지 않는다.
 * · 원문은 API 키 입력 칸에서 사용자가 `👁️ 보기` 를 눌렀을 때만 펼쳐 보이고([ApiKeyFieldPolicy]),
 *   `📋 복사` 로 클립보드에 넣는다(민감 클립보드 `EXTRA_IS_SENSITIVE`). 화면이 `onPause()` 되면 다시 가린다.
 * · 펌업 비밀번호는 보기·복사 기능이 없다.
 */
object SettingsPolicy {

    const val SAVED_MESSAGE = "설정이 저장되었습니다"
    const val API_SAVED_MESSAGE = "API 키가 저장되었습니다 (이 휴대폰에 암호화 저장)"
    const val API_CLEARED_MESSAGE = "API 키를 지웠습니다"
    const val AUTO_SAVED_MESSAGE = "바로 저장됩니다"
    const val GEMINI_KEY_HINT = "AIza…"

    fun normalizeApiKey(raw: String): String = raw.trim()

    fun savedText(message: String = SAVED_MESSAGE): String = "✓ $message"

    fun apiSaveMessage(key: String): String =
        if (normalizeApiKey(key).isBlank()) API_CLEARED_MESSAGE else API_SAVED_MESSAGE

    /** 키 형식 힌트(경고) — 통과면 null. 막지는 않는다. */
    fun keyFormatWarning(key: String): String? {
        val k = normalizeApiKey(key)
        if (k.isBlank()) return null
        if (k.startsWith("AIza")) return null
        return "보통 Gemini API 키는 `AIza…` 로 시작합니다 — 다른 서비스의 키가 아닌지 확인해 보세요."
    }

    /** 화면에 보여 줄 키 요약 — 원문은 절대 드러나지 않는다 */
    fun maskKey(key: String): String {
        val k = normalizeApiKey(key)
        if (k.isBlank()) return "저장된 키 없음"
        if (k.length <= 8) return "•••••••• (저장됨)"
        return "${k.take(4)}…${k.takeLast(4)} (저장됨, ${k.length}자)"
    }

    /** API 화면의 무료 한도·약관 안내 */
    fun apiNotes(modelId: String): List<String> {
        val model = GeminiModelPolicy.normalize(modelId)
        val rpd = GeminiModelPolicy.freeRpdLimit(model)
        return listOf(
            "기본 모델: $model · 무료 티어 하루 약 ${rpd}회(RPD) · 턴당 약 ${com.balni.translator.shared.usage.UsageMeter.formatKrw(com.balni.translator.shared.usage.UsageMeter.typicalTurnCostKrw(model))}",
            "무료 API 키는 입력·출력이 Google 제품 개선(학습)에 사용될 수 있습니다. 사적인 대화는 유료 키를 권합니다.",
            "음성은 번역을 위해 Google(미국) 서버로 전송됩니다. 키는 이 휴대폰 Keystore 로 암호화 저장되며 소스·APK·저장소에 들어가지 않습니다.",
            "한도 초과·오프라인·키 오류 때는 기기에 받아 둔 ML Kit(온디바이스) 번역으로 자동 폴백합니다 (한국어↔영/일/중)."
        )
    }

    /** 모델 ID 저장 전 검증 — 잘못된 값·종료 모델이면 기본값 */
    fun resolveModelId(raw: String): String = GeminiModelPolicy.normalize(raw)

    fun modelNote(modelId: String): String {
        val raw = modelId.trim().lowercase()
        return when {
            raw.isBlank() -> "기본값 ${GeminiModelPolicy.DEFAULT_MODEL} 을 씁니다."
            GeminiModelPolicy.isRetired(raw) -> "⚠ `$raw` 은 2026-12-01 API 에서 종료되었습니다 — ${GeminiModelPolicy.DEFAULT_MODEL} 로 바꿉니다."
            !GeminiModelPolicy.isValidModelId(raw) -> "⚠ 올바른 Gemini 모델 ID 가 아닙니다 — ${GeminiModelPolicy.DEFAULT_MODEL} 로 씁니다."
            else -> "모델 ID: ${GeminiModelPolicy.normalize(raw)} (하루 무료 약 ${GeminiModelPolicy.freeRpdLimit(raw)}회)"
        }
    }
}
