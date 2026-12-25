package com.balni.translator.shared.hud

import com.balni.translator.shared.text.TextMetrics

/**
 * v1.5-HUD-GLYPH-QA-01 — 안경 HUD **글리프/폭 정책 자동 점검** + 실기기 QA 체크리스트.
 *
 *  · 로키드 안경 480×640 HUD 는 `Typeface.MONOSPACE` 한 가지로 그린다 — 이모지·변형 선택자·일부 기호는
 *    글꼴에 없어 네모(□)로 깨질 수 있다. [riskyGlyphs] 로 위험 글리프를 찾고 [sanitizeForHud] 로 ASCII 대체를 제공한다.
 *  · 폭 추정(`TextMetrics.charWeight`)이 실제 글리프와 다르면 `fitTextToWidth` 를 통과해도 화면에서 잘릴 수 있다 —
 *    [widthFits] 로 여유(기본 4px)까지 검사한다.
 *  · 물리 안경 픽셀 QA 는 adb 실기기 없이는 불가 — [QA_CHECKLIST] 문서(`docs/hud-glyph-qa-v1.5.md`)로 남긴다.
 */
object HudGlyphPolicy {

    /** 안경 MONOSPACE 에서 위험한 구간(이모지·픽토그램·변형 선택자·ZWJ) */
    fun isRiskyGlyph(cp: Int): Boolean = when (cp) {
        0xFE0E, 0xFE0F, 0x200D, 0x20E3 -> true
        in 0x1F000..0x1FAFF -> true   // 이모지
        in 0x2600..0x27BF -> true     // ☀⚠✅❌ 등 픽토그램
        in 0xFE00..0xFE0F -> true
        in 0xE0100..0xE01EF -> true
        else -> false
    }

    /** HUD 에서 글리프가 없을 수 있어 QA 가 필요한 구간(막대·화살표·격리문자 등) — 위험은 아니지만 실기기 확인 대상 */
    fun needsQaGlyph(cp: Int): Boolean = when (cp) {
        in 0x2190..0x21FF -> true     // → ↑ ↓ ↗ ↘
        in 0x2500..0x25FF -> true     // ▮ ▬ ▯ ● ○
        in 0x2066..0x2069 -> true     // bidi 격리
        in 0x200E..0x200F -> true
        in 0x0590..0x08FF -> true     // 아랍·히브리 원문
        in 0x0E00..0x0E7F -> true     // 태국어
        in 0x0900..0x0DFF -> true     // 인도계
        in 0x0400..0x04FF -> true     // 키릴
        in 0x1E00..0x1EFF -> true     // 베트남어 확장 라틴
        else -> false
    }

    fun riskyGlyphs(text: String?): List<String> {
        val out = LinkedHashSet<String>()
        val s = text.orEmpty()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (isRiskyGlyph(cp)) out.add(String(Character.toChars(cp)))
            i += Character.charCount(cp)
        }
        return out.toList()
    }

    fun qaGlyphs(text: String?): List<String> {
        val out = LinkedHashSet<String>()
        val s = text.orEmpty()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (needsQaGlyph(cp)) out.add(String(Character.toChars(cp)))
            i += Character.charCount(cp)
        }
        return out.toList()
    }

    /** 위험 글리프를 안경에서 안전한 ASCII 대체로 바꾼다 (예: 🎤 → `MIC`, 🔒 → `LOCK`, ⚠ → `!`) */
    fun sanitizeForHud(text: String?): String {
        val s = text.orEmpty()
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val ch = String(Character.toChars(cp))
            if (!isRiskyGlyph(cp)) {
                sb.append(ch)
            } else {
                sb.append(when (cp) {
                    0x26A0 -> "!"
                    0x1F512 -> "LOCK"
                    0x1F3A4 -> "MIC"
                    0x1F507 -> "MUTE"
                    0x2713 -> "OK"
                    0x27A1 -> ">"
                    0x2B06 -> "^"
                    0x2197 -> "/"
                    0x2198 -> "\\"
                    else -> ""
                })
            }
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    /** 폭 추정 + 여유(px)까지 안에 들어가는가 */
    fun widthFits(text: String, sizePx: Float, maxWidthPx: Float, marginPx: Float = 4f): Boolean =
        TextMetrics.widthPx(text, sizePx) <= maxWidthPx - marginPx

    /** HUD 한 줄 점검 — (위험 글리프, 폭 초과) */
    fun auditLine(text: String, sizePx: Float, maxWidthPx: Float): List<String> {
        val out = ArrayList<String>()
        if (riskyGlyphs(text).isNotEmpty()) out.add("위험 글리프: " + riskyGlyphs(text).joinToString(" "))
        if (!widthFits(text, sizePx, maxWidthPx)) out.add("폭 초과: ${TextMetrics.widthPx(text, sizePx)} > $maxWidthPx")
        return out
    }

    /** 실기기 QA 체크리스트 (adb 없이 실행 불가 — `docs/hud-glyph-qa-v1.5.md`) */
    val QA_CHECKLIST: List<String> = listOf(
        "1. 한국어·영어·일본어·중국어(간체·번체) 기본 자막이 30px·24px 에서 잘리지 않고 그려지는가",
        "2. 베트남어 조합문자(ế, ậ, ữ)와 태국어 성조·모음이 결합된 모양으로 그려지는가(네모 □ 없음)",
        "3. 태국어 공백 없는 문장이 단어 경계에서 줄바꿈되는가(줄 머리에 ๆ·ฯ 없음)",
        "4. 아랍어 셰이핑(문자 결합)과 RTL 오른쪽 정렬이 되는가 — 안 되면 PASS 조건을 '오른쪽 정렬 + 원문 유지'로 기록",
        "5. 힌디어 데바나가리·러시아어 키릴이 그려지는가",
        "6. 화살표(▲↗↘→↑↓·)·막대(▮▬▯)·점(●○)·격리문자가 그려지는가 — 안 되면 ASCII 대체(HudGlyphPolicy.sanitizeForHud) 적용",
        "7. 이모지(🎤🔇🔒⚠)가 상태줄에서 네모로 깨지지 않는가 — 깨지면 sanitizeForHud 로 교체",
        "8. 480×640 및 320×480(확대·축소)에서 말풍선 테두리·아바타가 글자와 겹치지 않는가",
        "9. 야간 DIM·야외 100% 밝기에서 가독성이 유지되는가",
        "10. 20분 사용 휴식 배지 `|| 20분 사용 · 눈 쉬기` 가 그려지는가"
    )
}
