package com.balni.translator.shared.text

import java.util.Locale

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.asList
import com.balni.translator.shared.num

/**
 * v1.4 #13 — 외국어 발음 강약·억양 안내(큰 카드형).
 *
 *  · Gemini 한 번의 번역 응답(`pronunciation_guide`)에 한글 발음 음절별 화살표·강약·성조 높이를 함께 받는다(추가 API 호출 0회).
 *  · Gemini 배열 항목은 압축 문자열 `"음절|화살표|강약|성조"` (예: `"토|▲|3|0"`).
 *      - 화살표: `▲`(강하게·높음) `↗`(올라감) `↘`(내려감) `→`(평탄) `↑`(끝 올림) `↓`(내림) `·`(보통)
 *      - 강약(일본어): 1 약 · 2 보통 · 3 강
 *      - 성조(중국어): 1~5 높이(5 높음 · 3 중간 · 1 낮음)
 *  · ML Kit 폴백처럼 안내가 없으면 `null` — 기존 한글 발음 표시를 그대로 쓴다.
 *  · 안경 480×640 단색 녹색(#00FF66)에서 깨지지 않는 유니코드 글리프만 쓴다.
 */
data class PronSyllable(
    val text: String,
    val arrow: String = "·",
    val strength: Int = 0,
    val tone: Int = 0
) {
    val isSpace: Boolean get() = text.isBlank()
    val isHangul: Boolean get() = text.isNotEmpty() && text[0].code in 0xAC00..0xD7A3
    /** 화살표 안내를 붙일 음절인가 — 한글 음절만(문장부호·공백 제외) */
    val annotated: Boolean get() = isHangul
}

data class PronunciationGuide(
    val lang: String = "",
    val syllables: List<PronSyllable> = emptyList()
) {
    val isJapanese: Boolean get() = lang == "ja"
    val isCantonese: Boolean get() = lang == "yue"
    /** v1.7.2-YUE-TONE-GUIDE-01: 광둥어(yue)도 중국어 성조 안내 대상에 포함(1~6성) */
    val isChinese: Boolean get() = lang.startsWith("zh") || lang == "yue"
    /** 안내(화살표)가 하나라도 있는가 — 없으면 카드 대신 기존 발음 표시 */
    val hasMarkers: Boolean get() = syllables.any { it.annotated && it.arrow.isNotBlank() }
    val hangulCount: Int get() = syllables.count { it.isHangul }

    fun words(): List<List<PronSyllable>> {
        val out = ArrayList<List<PronSyllable>>()
        var cur = ArrayList<PronSyllable>()
        for (s in syllables) {
            if (s.isSpace) {
                if (cur.isNotEmpty()) { out.add(cur); cur = ArrayList() }
            } else cur.add(s)
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    /** 음절별 화살표 줄 — 예: `▲ → → →  ▲ ↘ → → ↗` */
    fun arrowLine(): String = syllables.joinToString(" ") { s ->
        when {
            s.isSpace -> ""
            s.annotated -> s.arrow.ifBlank { "·" }
            else -> " "
        }
    }.replace(Regex(" +"), " ").trim()

    /** 한글 음절 줄 — 예: `토 이 레 와  도 코 데 스 카?` */
    fun syllableLine(): String = syllables.joinToString("") { it.text }.replace(Regex(" +"), " ").trim()

    /** 일본어 강약 줄 — `▮`(강) `▬`(보통) `▯`(약) */
    fun strengthLine(): String = syllables.joinToString(" ") { s ->
        when {
            s.isSpace -> ""
            s.annotated -> when (s.strength) {
                3 -> "▮"
                2 -> "▬"
                1 -> "▯"
                else -> "·"
            }
            else -> " "
        }
    }.replace(Regex(" +"), " ").trim()

    /** 중국어 성조 높이 줄 — 숫자 5/3/1 (광둥어는 1~6성) */
    fun toneLine(): String = syllables.joinToString(" ") { s ->
        when {
            s.isSpace -> ""
            s.annotated -> if (s.tone in 1..6) s.tone.toString() else "·"
            else -> " "
        }
    }.replace(Regex(" +"), " ").trim()

    /** 한 줄 요약 — 예: `토▲이레→와 도▲코↘데스→카↗?` */
    fun summary(): String {
        val sb = StringBuilder()
        for (s in syllables) {
            sb.append(s.text)
            if (s.annotated && s.arrow.isNotBlank() && s.arrow != "·") sb.append(s.arrow)
        }
        return sb.toString().replace(Regex(" +"), " ").trim()
    }

    fun header(): String = when {
        isJapanese -> "한글 발음 · 고저/강약 억양"
        isCantonese -> "한글 발음 · 광둥어 6성 성조/강약 화살표"
        isChinese -> "한글 발음 · 4성 성조/강약 화살표"
        else -> "한글 발음 · 강약/억양 화살표"
    }

    fun legend(): String = when {
        isJapanese -> "▲ 강하게(높음) → 평탄 ↘ 내려감 ↗ 끝 올려 묻기"
        isCantonese -> "1·2·3·4·5·6성 (6 높음~1 낮음) · ▲ 강하게 ↗ 올림 ↘ 내림"
        isChinese -> "1성 → 높게 평탄 · 2성 ↗ 올림 · 3성 ↘↗ 내렸다 올림 · 4성 ↘ 떨어짐 · 경성 ·"
        else -> "▲ 강하게 · ↗ 올라감 · ↘ 내려감 · → 평탄 · ↑ 끝 올림"
    }

    /** 폰 결과 카드용 큰 카드 글자 */
    fun phoneCard(): String {
        val sb = StringBuilder()
        sb.append(header()).append('\n')
        sb.append(arrowLine()).append('\n')
        sb.append(syllableLine()).append('\n')
        when {
            isJapanese -> sb.append(strengthLine()).append('\n')
            isChinese -> sb.append("성조 높이(5/3/1): ").append(toneLine()).append('\n')
            else -> {}
        }
        sb.append("한 줄 요약: ").append(summary())
        return sb.toString()
    }

    /** SPP 전송용 압축 JSON — `{"l":"ja","s":[["토","▲",3,0],[" ","",0,0],…]}` */
    fun encode(): String {
        val sb = StringBuilder(64)
        sb.append("{\"l\":").append(MiniJson.quote(lang)).append(",\"s\":[")
        syllables.forEachIndexed { i, s ->
            if (i > 0) sb.append(',')
            sb.append('[').append(MiniJson.quote(s.text)).append(',').append(MiniJson.quote(s.arrow))
                .append(',').append(s.strength).append(',').append(s.tone).append(']')
        }
        sb.append("]}")
        return sb.toString()
    }

    companion object {
        const val MAX_SYLLABLES = 40
        val ARROWS = listOf("▲", "↗", "↘", "→", "↑", "↓", "·")

        fun normalizeArrow(raw: String): String {
            val s = raw.trim().replace("\uFE0F", "")
            if (s.isEmpty()) return "·"
            if (s in ARROWS) return s
            return when (s) {
                "⬆", "⇧", "↑" -> "↑"
                "⬇", "⇩", "↓" -> "↓"
                "➡", "⇒" -> "→"
                "⤴" -> "↗"
                "⤵" -> "↘"
                "★", "●" -> "▲"
                else -> "·"
            }
        }

        data class Marker(val syllable: String, val arrow: String = "·", val strength: Int = 0, val tone: Int = 0)

        /** Gemini 압축 문자열 배열(`"음절|화살표|강약|성조"`) → 마커 목록 */
        fun parseMarkerStrings(raw: List<Any?>): List<Marker> {
            val out = ArrayList<Marker>()
            for (node in raw) {
                val line = (node as? String)?.trim().orEmpty()
                if (line.isEmpty()) continue
                val parts = line.split('|')
                val syl = parts.getOrNull(0)?.trim().orEmpty()
                if (syl.isEmpty()) continue
                val arrow = normalizeArrow(parts.getOrNull(1).orEmpty())
                val strength = parts.getOrNull(2)?.trim()?.toIntOrNull()?.coerceIn(0, 3) ?: 0
                val tone = parts.getOrNull(3)?.trim()?.toIntOrNull()?.coerceIn(0, 6) ?: 0
                out.add(Marker(syl, arrow, strength, tone))
            }
            return out
        }

        /** 객체 배열(`{syllable, arrow, strength, tone}`)도 받아 준다 — 테스트·구버전 호환 */
        fun parseMarkerObjects(raw: List<Any?>): List<Marker> {
            val out = ArrayList<Marker>()
            for (node in raw) {
                val m = node as? Map<*, *> ?: continue
                val syl = (m["syllable"] as? String)?.trim().orEmpty()
                if (syl.isEmpty()) continue
                out.add(
                    Marker(
                        syllable = syl,
                        arrow = normalizeArrow((m["arrow"] as? String).orEmpty()),
                        strength = (m["strength"] as? Number)?.toInt()?.coerceIn(0, 3) ?: 0,
                        tone = (m["tone"] as? Number)?.toInt()?.coerceIn(0, 6) ?: 0
                    )
                )
            }
            return out
        }

        /** Gemini 응답의 `pronunciation_guide`(문자열 배열 또는 객체 배열) → [PronunciationGuide] */
        fun fromGemini(raw: List<Any?>?, pron: String, lang: String): PronunciationGuide? {
            if (raw.isNullOrEmpty()) return null
            val markers = if (raw.firstOrNull() is String) parseMarkerStrings(raw) else parseMarkerObjects(raw)
            if (markers.isEmpty()) return null
            val g = fromPronunciation(pron, markers, lang)
            return if (g.hasMarkers) g else null
        }

        /**
         * 한글 발음 문자열의 음절 순서에 마커를 차례로 붙인다.
         * 마커 수가 모자라면 남은 음절은 `·`(보통). 공백·문장부호는 그대로 보존한다.
         */
        fun fromPronunciation(pron: String, markers: List<Marker>, lang: String): PronunciationGuide {
            val flat = ArrayList<Marker>()
            for (m in markers) {
                for (c in m.syllable) {
                    if (c.code in 0xAC00..0xD7A3) flat.add(m)
                }
            }
            val graphemes = TextMetrics.graphemes(pron.trim())
            val out = ArrayList<PronSyllable>()
            var idx = 0
            for (g in graphemes) {
                if (out.size >= MAX_SYLLABLES) break
                if (g.isBlank()) {
                    if (out.isNotEmpty() && !out.last().isSpace) out.add(PronSyllable(" "))
                } else if (g[0].code in 0xAC00..0xD7A3) {
                    val m = flat.getOrNull(idx)
                    idx++
                    out.add(PronSyllable(g, m?.arrow ?: "·", m?.strength ?: 0, m?.tone ?: 0))
                } else {
                    out.add(PronSyllable(g, "", 0, 0))
                }
            }
            while (out.isNotEmpty() && out.last().isSpace) out.removeAt(out.size - 1)
            return PronunciationGuide(lang.lowercase(Locale.ROOT), out)
        }

        fun decode(wire: String?): PronunciationGuide? {
            if (wire.isNullOrBlank()) return null
            val root = runCatching { MiniJson.parseObject(wire) }.getOrNull()
            val lang = (root?.get("l") as? String).orEmpty()
            val arr = (root?.get("s") as? List<*>) ?: runCatching { MiniJson.parseArray(wire) }.getOrNull() ?: return null
            val list = ArrayList<PronSyllable>()
            for (node in arr) {
                val row = node as? List<*> ?: continue
                val text = (row.getOrNull(0) as? String).orEmpty()
                if (text.isEmpty()) continue
                val rawArrow = (row.getOrNull(1) as? String).orEmpty()
                val arrow = if (rawArrow.isEmpty()) "" else normalizeArrow(rawArrow)
                val strength = (row.getOrNull(2) as? Number)?.toInt()?.coerceIn(0, 3) ?: 0
                val tone = (row.getOrNull(3) as? Number)?.toInt()?.coerceIn(0, 6) ?: 0
                list.add(PronSyllable(text, arrow, strength, tone))
                if (list.size >= MAX_SYLLABLES) break
            }
            if (list.isEmpty()) return null
            return PronunciationGuide(lang.lowercase(Locale.ROOT), list)
        }
    }
}
