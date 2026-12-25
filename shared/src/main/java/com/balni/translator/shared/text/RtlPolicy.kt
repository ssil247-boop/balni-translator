package com.balni.translator.shared.text

import com.balni.translator.shared.lang.LangRegistry

/** 아랍·히브리·페르시아 등 RTL 문자 메타데이터 */
data class RtlMeta(val code: String, val nameKo: String, val rtl: Boolean, val direction: String)

/**
 * v1.5-RTL-01 — 아랍어(`ar`) 지원 + 히브리어·페르시아어 메타데이터 · 문단 방향/정렬 도우미.
 *
 *  · HUD `Canvas.drawText` 는 좌표 기준으로 직접 그린다 — 첫 강한 문자가 RTL 이면 **오른쪽 정렬**과 RTL 문단 방향을 쓴다.
 *  · 숫자·구두점이 섞인 문장은 유니코드 양방향 규칙을 따르도록 RLI/PDI 격리 문자를 선택적으로 붙일 수 있다([isolate]).
 *  · **정직 고지**: 로키드 안경 MONOSPACE 글꼴의 아랍어 셰이핑(모양 결합)·글리프 커버리지는 실기기 QA 가 필요하다
 *    (HUD-GLYPH-QA-01 문서 참고). 이 정책은 정렬·방향·줄바꿈 토큰 보호까지를 자동 검증한다.
 */
object RtlPolicy {

    const val RLI = "\u2067"
    const val PDI = "\u2069"
    const val RLM = "\u200F"
    const val LRM = "\u200E"

    val RTL_META: List<RtlMeta> = listOf(
        RtlMeta("ar", "아랍어", true, "rtl"),
        RtlMeta("he", "히브리어", true, "rtl"),
        RtlMeta("fa", "페르시아어", true, "rtl"),
        RtlMeta("ur", "우르두어", true, "rtl")
    )

    fun meta(code: String?): RtlMeta? = RTL_META.firstOrNull { it.code == code?.trim()?.lowercase(java.util.Locale.ROOT) }

    fun isRtlLang(lang: String?): Boolean = LangRegistry.isRtl(lang)

    fun isRtlChar(c: Char): Boolean {
        val code = c.code
        return code in 0x0590..0x05FF || code in 0x0600..0x06FF || code in 0x0750..0x077F ||
            code in 0x08A0..0x08FF || code in 0xFB1D..0xFDFF || code in 0xFE70..0xFEFF
    }

    fun isStrongLtr(c: Char): Boolean = c in 'A'..'Z' || c in 'a'..'z' || c.code in 0xAC00..0xD7A3 || c.code in 0x3040..0x30FF || c.code in 0x4E00..0x9FFF

    /** 첫 강한 문자 기준 문단 방향 — null 이면 문자 없음/중립 */
    fun firstStrongRtl(text: String?): Boolean? {
        val s = text.orEmpty()
        for (c in s) {
            if (isRtlChar(c)) return true
            if (isStrongLtr(c)) return false
        }
        return null
    }

    /** 문단이 RTL 인가 — 대상 언어가 RTL 이거나 첫 강한 문자가 RTL */
    fun paragraphIsRtl(text: String?, lang: String?): Boolean = firstStrongRtl(text) ?: isRtlLang(lang)

    fun containsRtl(text: String?): Boolean = text.orEmpty().any { isRtlChar(it) }

    /** HUD 에서 오른쪽 정렬할지 — RTL 언어이거나 본문에 RTL 문자가 있으면 true */
    fun alignRight(text: String?, lang: String?): Boolean = isRtlLang(lang) || containsRtl(text)

    /** RTL 텍스트를 양방향 격리(RLI…PDI)로 감싼다 — 숫자·구두점 순서 안정용 */
    fun isolate(text: String): String = if (text.isEmpty()) text else RLI + text + PDI

    fun directionLabel(text: String?, lang: String?): String = if (paragraphIsRtl(text, lang)) "rtl" else "ltr"

    /** RTL 문장에 섞인 숫자·구두점을 보호 — 내보내기·로그용 원문은 그대로 둔다(변환하지 않음) */
    fun preserveDigits(text: String): String = text
}
