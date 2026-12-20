package com.balni.translator.phone

import java.net.URI
import java.util.Locale

/**
 * 하단 `☕ 커피 한 잔 후원하기` 카드 정책 — v1.1.
 *  · 기본 링크는 Balni 내비·부동산 앱과 같은 카카오페이 송금 링크다.
 *  · 버튼을 누르면 `1,000원` / `2,000원` 선택 다이얼로그가 열리고, 금액을 고르면 링크를 연다
 *    (`ACTION_VIEW` → 카카오페이 앱이 링크를 받으면 앱으로, 아니면 브라우저로 열린다).
 *  · 링크는 휴대폰에서만 바꿀 수 있고(빈 값·잘못된 주소면 기본 링크), 저장소·APK 에 들어가지 않는다.
 */
object DonationPolicy {

    /** Balni 내비·부동산 급매 앱과 동일한 카카오페이 송금 링크 */
    const val DEFAULT_LINK: String = "https://qr.kakaopay.com/281006011000037244641399"

    const val TITLE: String = "☕ 커피 한 잔 후원하기"
    const val BUTTON_TEXT: String = "☕ 커피 한 잔 후원하기"

    const val AMOUNT_1000: Int = 1000
    const val AMOUNT_2000: Int = 2000

    /** 선택 다이얼로그에 보여 줄 금액 (표시 순서 그대로) */
    val AMOUNTS: List<Int> = listOf(AMOUNT_1000, AMOUNT_2000)

    fun amountLabel(amount: Int): String = String.format(Locale.KOREA, "%,d원", amount)

    fun choiceLabels(): List<String> = AMOUNTS.map { amountLabel(it) }

    fun isAllowedAmount(amount: Int): Boolean = amount in AMOUNTS

    /** 입력 링크를 http/https 주소로 다듬는다. 비었거나 주소가 아니면 null */
    fun normalizeLink(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it.isWhitespace() }) return null
        val candidate = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return try {
            val uri = URI(candidate)
            val host = uri.host
            if (uri.scheme.lowercase(Locale.ROOT) !in setOf("http", "https") ||
                host.isNullOrBlank() || !host.contains(".")
            ) null else candidate
        } catch (_: Exception) {
            null
        }
    }

    /** 저장된 후원 링크 — 빈 값·잘못된 값이면 기본 카카오페이 링크 */
    fun resolveLink(stored: String?): String = normalizeLink(stored) ?: DEFAULT_LINK

    fun isDefaultLink(link: String?): Boolean = resolveLink(link) == DEFAULT_LINK

    fun confirmMessage(amount: Int): String =
        "${amountLabel(amount)} 후원 — 카카오페이로 연결합니다. 금액은 카카오페이 화면에서 확인해 주세요."

    fun linkSummary(stored: String?): String {
        val link = resolveLink(stored)
        return if (link == DEFAULT_LINK) "후원 링크: $link (기본 카카오페이)" else "후원 링크: $link"
    }
}
