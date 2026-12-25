package com.balni.translator.shared.text

import java.util.Locale

/**
 * 경계·동의·고위험 표현 배지 — v1.1 P1-R3-6.
 *
 * Gemma/Gemini 의 `safety_flag`(`boundary` · `consent` · `emergency`) 또는 문장 자체의 경계·동의 키워드를 보고
 * **`⚠ 확인 필요 · 원문 병기`** 배지를 붙인다. 번역이 매끄러워도 원문을 함께 보여 주어 사용자가 확인하게 한다.
 */
object SafetyPolicy {

    const val CONFIRM_BADGE = "⚠ 확인 필요 · 원문 병기"

    private val FLAGS = setOf("boundary", "consent", "non_consent", "refusal", "contract", "emergency")

    private val KEYWORDS = listOf(
        "consent", "boundary", "non-consent", "photo", "camera", "recording", "record me", "video", "touch",
        "kiss", "hug", "sign here", "signature", "contract", "bank account", "wire transfer", "credit card",
        "password", "passport number", "come home", "stay over", "private",
        "동의", "촬영", "사진", "녹음", "녹화", "만지", "하지 마", "안 돼", "싫어", "거절", "서명", "계약서",
        "계약", "비밀번호", "카드번호", "송금", "개인정보", "여권번호", "집에 가", "같이 가", "자취"
    )

    fun needsConfirm(text: String, safetyFlag: String = ""): Boolean {
        val flag = safetyFlag.trim().lowercase(Locale.ROOT)
        if (flag.isNotEmpty() && FLAGS.any { flag == it || flag.contains(it) }) return true
        val t = text.lowercase(Locale.ROOT)
        return KEYWORDS.any { t.contains(it) }
    }

    /** 배지에 확인 문구를 붙인다 — 이미 붙었으면 그대로 */
    fun badge(base: String, text: String, safetyFlag: String = ""): String {
        if (!needsConfirm(text, safetyFlag)) return base
        if (base.contains(CONFIRM_BADGE)) return base
        return if (base.isBlank()) CONFIRM_BADGE else "$base · $CONFIRM_BADGE"
    }
}
