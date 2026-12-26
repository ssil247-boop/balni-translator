package com.balni.translator.shared.offline

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.asList
import com.balni.translator.shared.asMap
import com.balni.translator.shared.num
import com.balni.translator.shared.str
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.text.HangulPronunciation
import java.util.Locale

/** v1.5-OFFLINE-CARDS-01 — 오프라인 필수 문장 1개 (분류 · 한국어 · 현지어 · 한글 발음) */
data class OfflinePhrase(
    val id: String = "",
    val category: String = "",
    val ko: String = "",
    val text: String = "",
    val pronunciation: String = ""
)

/** 한 언어의 오프라인 필수 문장 팩 — 10문장 완비 · 로컬 캐시 · 전송 0회 */
data class OfflinePack(
    val targetLang: String,
    val phrases: List<OfflinePhrase>,
    val createdAtMs: Long = 0L
) {
    val isComplete: Boolean get() = phrases.size == OfflinePhrasePack.COUNT && phrases.all { it.text.isNotBlank() }
}

/**
 * v1.5-OFFLINE-CARDS-01 — **오프라인 필수 문장 팩**(ML Kit 미지원 언어용).
 *
 *  · 인사·가격·천천히·병원·약국·화장실·택시·집주인·은행·응급 10문장을 **온라인일 때 Gemini 텍스트 1콜**로 받아
 *    로컬 캐시(`Prefs.offlinePackCacheJson`)에 남긴다.
 *  · 한 번 받은 뒤에는 비행기 모드·지하철·중국 차단망에서도 **API 0회**로 180° 보여주기 카드에 바로 띄운다.
 *  · 자주 쓰는 문장(즐겨찾기)과 별도 저장소다.
 */
object OfflinePhrasePack {

    const val COUNT = 10
    const val MAX_OUTPUT_TOKENS = 600
    const val TEMPERATURE = 0.2

    data class Source(val id: String, val category: String, val ko: String)

    val SOURCES: List<Source> = listOf(
        Source("greeting", "인사", "안녕하세요"),
        Source("price", "가격", "얼마예요?"),
        Source("slow", "천천히", "조금 천천히 말해 주세요"),
        Source("hospital", "병원", "병원이 어디예요?"),
        Source("pharmacy", "약국", "진통제 있나요?"),
        Source("restroom", "화장실", "화장실이 어디에 있나요?"),
        Source("taxi", "택시", "택시를 불러 주세요"),
        Source("landlord", "집주인", "집주인에게 연락하고 싶어요"),
        Source("bank", "은행", "은행이 어디예요?"),
        Source("emergency", "응급", "도와주세요! 응급 상황이에요")
    )

    val CATEGORIES: List<String> = SOURCES.map { it.category }

    fun label(): String = "오프라인 필수 문장 팩"
    fun buttonLabel(langLabel: String): String = "이 나라 오프라인 팩 받기 (${langLabel} · 10문장)"

    /** v1.7.1-OFFLINE-PACK-SETTING-BTN-FIX-01: 설정 화면 미리보기 다이얼로그 본문 — 받아 둔 10문장 */
    fun previewText(langLabel: String, phrases: List<OfflinePhrase>): String {
        if (phrases.isEmpty()) return "받아 둔 ${langLabel} 오프라인 문장이 없어요"
        val body = phrases.mapIndexed { i, p ->
            val cat = p.category.ifBlank { "${i + 1}" }
            val pron = if (p.pronunciation.isNotBlank()) "\n   🔊 ${p.pronunciation}" else ""
            "${i + 1}. $cat · ${p.ko}\n   → ${p.text}$pron"
        }.joinToString("\n")
        return "${langLabel} · ${phrases.size}문장 (기기에 저장됨 · 통신 0회)\n\n$body"
    }

    /** v1.7.1: 설정 버튼 아래 상태 줄 — 진행 상태·받아 둔 팩 유무 */
    fun settingStatusLine(langLabel: String, busy: Boolean, hasPack: Boolean, phraseCount: Int = 0): String = when {
        busy -> "받는 중… (${langLabel} · ${COUNT}문장) — 잠시만 기다려 주세요"
        hasPack -> "받아 둔 오프라인 팩 있음 (${langLabel} · ${if (phraseCount > 0) phraseCount else COUNT}문장) — 누르면 미리보기 / 다시 받기"
        else -> "아직 받지 않음 (${langLabel} · ${COUNT}문장) — 누르면 온라인에서 한 번만 받아 둡니다"
    }
    fun note(langLabel: String): String =
        "인사·가격·천천히·병원·약국·화장실·택시·집주인·은행·응급 10문장을 ${langLabel}로 미리 받아 둡니다. " +
            "받은 뒤에는 비행기 모드·지하철·차단망에서도 API 0회로 바로 보여 줄 수 있어요."

    val SYSTEM_PROMPT = """
You prepare a small offline phrase pack for a Korean traveler's smart-glasses translation app.
The target language is in the user message. For each of the 10 fixed Korean phrases (in order), write the most natural, short, polite phrase a traveler can show or say in that target language.
Keep numbers and meaning exact. For each phrase return text (target language) and pronunciation_hangul (how a Korean speaker reads it aloud, Hangul syllables only, no Latin letters).
Output ONLY JSON matching the given schema. No commentary.
""".trim()

    fun responseSchema(): String =
        "{\"type\":\"OBJECT\",\"properties\":{\"phrases\":{\"type\":\"ARRAY\",\"items\":{\"type\":\"OBJECT\",\"properties\":{" +
            "\"text\":{\"type\":\"STRING\"},\"pronunciation_hangul\":{\"type\":\"STRING\"}" +
            "},\"propertyOrdering\":[\"text\",\"pronunciation_hangul\"]}}" +
            "},\"propertyOrdering\":[\"phrases\"]}"

    fun buildBody(targetLang: String, model: String = GeminiModelPolicy.DEFAULT_MODEL): String {
        val sb = StringBuilder(1024)
        sb.append("{\"systemInstruction\":{\"parts\":[{\"text\":").append(MiniJson.quote(SYSTEM_PROMPT)).append("}]},")
        sb.append("\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":")
        val koList = SOURCES.mapIndexed { i, s -> "${i + 1}. ${s.ko}" }.joinToString("\n")
        sb.append(MiniJson.quote("Write the 10 offline phrases in " + GeminiProtocol.targetLanguageName(targetLang) + " (" + targetLang.lowercase(Locale.ROOT) + ").\nThe 10 Korean phrases, in order:\n" + koList))
        sb.append("}]}],")
        sb.append("\"generationConfig\":{\"temperature\":").append(TEMPERATURE)
        sb.append(",\"maxOutputTokens\":").append(MAX_OUTPUT_TOKENS)
        sb.append(",\"responseMimeType\":\"application/json\",\"responseSchema\":").append(responseSchema()).append("}}")
        return sb.toString()
    }

    /** 응답 JSON → [OfflinePack]. SAFETY 차단·빈 응답·10개 미만이면 null */
    fun parseResponse(responseJson: String, targetLang: String, nowMs: Long = 0L): OfflinePack? {
        val root = runCatching { MiniJson.parseObject(responseJson) }.getOrNull() ?: return null
        val promptBlock = root["promptFeedback"].asMap()?.str("blockReason").orEmpty().trim()
        val first = root["candidates"].asList().firstOrNull().asMap()
        val finish = first?.str("finishReason").orEmpty().trim().uppercase(Locale.ROOT)
        if (promptBlock.isNotBlank() || finish in GeminiProtocol.BLOCKED_FINISH_REASONS) return null
        val text = GeminiProtocol.extractCandidateText(responseJson) ?: return null
        val cleaned = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val map = runCatching { MiniJson.parseObject(cleaned.substring(start, end + 1)) }.getOrNull() ?: return null
        val phrases = ArrayList<OfflinePhrase>()
        for (node in map["phrases"].asList()) {
            val m = node.asMap() ?: continue
            val t = m.str("text").trim()
            if (t.isBlank()) continue
            val src = SOURCES.getOrNull(phrases.size) ?: break
            val pron = HangulPronunciation.normalize(m.str("pronunciation_hangul")).take(120)
            phrases.add(OfflinePhrase(src.id, src.category, src.ko, t.take(140), pron))
            if (phrases.size == COUNT) break
        }
        if (phrases.size != COUNT) return null
        val lang = com.balni.translator.shared.lang.LangRegistry.normalize(targetLang)
        return OfflinePack(lang, phrases, nowMs)
    }

    fun packOf(pack: OfflinePack?, targetLang: String): OfflinePack? {
        if (pack == null || !pack.isComplete) return null
        val key = com.balni.translator.shared.lang.LangRegistry.baseCode(targetLang)
        return if (pack.targetLang == key) pack else null
    }

    // ── 로컬 캐시(언어별) ─────────────────────────────────────────────

    fun encodePack(pack: OfflinePack): String {
        val sb = StringBuilder(512)
        sb.append("{\"lang\":").append(MiniJson.quote(pack.targetLang))
        sb.append(",\"at\":").append(pack.createdAtMs)
        sb.append(",\"phrases\":[")
        pack.phrases.forEachIndexed { i, p ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(MiniJson.quote(p.id)).append(',')
            sb.append("\"cat\":").append(MiniJson.quote(p.category)).append(',')
            sb.append("\"ko\":").append(MiniJson.quote(p.ko)).append(',')
            sb.append("\"text\":").append(MiniJson.quote(p.text)).append(',')
            sb.append("\"pron\":").append(MiniJson.quote(p.pronunciation))
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    fun decodePack(json: String?): OfflinePack? {
        if (json.isNullOrBlank()) return null
        val m = runCatching { MiniJson.parseObject(json) }.getOrNull() ?: return null
        return decodePackMap(m, m.str("lang"))
    }

    private fun decodePackMap(m: Map<String, Any?>, langOverride: String = ""): OfflinePack? {
        val lang = langOverride.trim().lowercase(Locale.ROOT).ifBlank { m.str("lang").trim().lowercase(Locale.ROOT) }
        if (lang.isBlank()) return null
        val list = ArrayList<OfflinePhrase>()
        for (node in m["phrases"].asList()) {
            val p = node.asMap() ?: continue
            val text = p.str("text").trim()
            if (text.isBlank()) continue
            val src = SOURCES.getOrNull(list.size)
            list.add(
                OfflinePhrase(
                    id = p.str("id").ifBlank { src?.id.orEmpty() },
                    category = p.str("cat").ifBlank { src?.category.orEmpty() },
                    ko = p.str("ko").ifBlank { src?.ko.orEmpty() },
                    text = text,
                    pronunciation = p.str("pron")
                )
            )
        }
        return OfflinePack(lang, list, m.num("at").toLong())
    }

    fun encodeCache(packs: Map<String, OfflinePack>): String {
        val sb = StringBuilder(1024)
        sb.append('{')
        var first = true
        for ((lang, pack) in packs) {
            if (!pack.isComplete) continue
            if (!first) sb.append(',')
            first = false
            sb.append(MiniJson.quote(lang.lowercase(Locale.ROOT))).append(':').append(encodePack(pack))
        }
        sb.append('}')
        return sb.toString()
    }

    fun decodeCache(json: String?): Map<String, OfflinePack> {
        if (json.isNullOrBlank()) return emptyMap()
        val root = runCatching { MiniJson.parseObject(json) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, OfflinePack>()
        for ((lang, value) in root) {
            val node = value.asMap() ?: continue
            val pack = decodePackMap(node, lang) ?: continue
            if (pack.isComplete) out[lang.lowercase(Locale.ROOT)] = pack
        }
        return out
    }
}
