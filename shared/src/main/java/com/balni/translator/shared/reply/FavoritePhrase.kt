package com.balni.translator.shared.reply

import java.util.Locale

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.asList
import com.balni.translator.shared.asMap
import com.balni.translator.shared.num
import com.balni.translator.shared.str

/**
 * v1.3 자주 쓰는 문장(즐겨찾기) 1건 — **로컬 저장, 0원**.
 *
 *  · [koText] 한국어 쪽 문장(내 말이면 인식 원문, 상대 말이면 한국어 번역),
 *    [foreignText] 현지어 문장, [pronunciation] 한글 발음(있으면 API 없이 그대로 재사용),
 *    [targetLang] 저장 당시 언어쌍.
 *  · 같은 언어쌍이면 저장된 번역을 그대로 보여 주고(API 호출 0), 다른 언어쌍이면 다시 번역한다(Gemini 1콜).
 *  · 순수 Kotlin/JVM — 목록 저장(JSON)·중복 제거·검색·순서 변경을 단위 테스트한다.
 */
data class FavoritePhrase(
    val id: String = "",
    val koText: String = "",
    val foreignText: String = "",
    val pronunciation: String = "",
    val targetLang: String = "en",
    val createdAtMs: Long = 0L,
    val useCount: Int = 0
) {
    fun summaryLine(): String = when {
        koText.isNotBlank() && foreignText.isNotBlank() && koText != foreignText -> "$koText — $foreignText"
        koText.isNotBlank() -> koText
        else -> foreignText
    }
}

object FavoritePhraseStore {

    const val MAX_PHRASES = 100
    const val MAX_TEXT_CHARS = 240

    private fun clean(s: String): String = s.trim().replace(Regex("\\s+"), " ").take(MAX_TEXT_CHARS)

    fun idFor(nowMs: Long, seq: Int): String = "fav-$nowMs-$seq"

    /** 새 문장 추가 — 같은 (한국어, 언어쌍) 이 있으면 갱신해서 맨 앞으로 올린다. 최신순, 최대 100건 */
    fun add(list: List<FavoritePhrase>, phrase: FavoritePhrase): List<FavoritePhrase> {
        val p = phrase.copy(koText = clean(phrase.koText), foreignText = clean(phrase.foreignText), pronunciation = clean(phrase.pronunciation))
        if (p.koText.isBlank() && p.foreignText.isBlank()) return list
        val key = p.koText.lowercase(Locale.ROOT) to p.targetLang
        val rest = list.filterNot { it.koText.lowercase(Locale.ROOT) to it.targetLang == key }
        return (listOf(p) + rest).take(MAX_PHRASES)
    }

    fun remove(list: List<FavoritePhrase>, id: String): List<FavoritePhrase> = list.filterNot { it.id == id }

    /** 순서 변경 — delta 만큼 이동(범위를 벗어나면 그대로) */
    fun move(list: List<FavoritePhrase>, from: Int, delta: Int): List<FavoritePhrase> {
        val to = from + delta
        if (from !in list.indices || to !in list.indices || from == to) return list
        val out = list.toMutableList()
        val item = out.removeAt(from)
        out.add(to, item)
        return out
    }

    fun search(list: List<FavoritePhrase>, query: String): List<FavoritePhrase> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return list
        return list.filter {
            it.koText.lowercase(Locale.ROOT).contains(q) || it.foreignText.lowercase(Locale.ROOT).contains(q) || it.pronunciation.lowercase(Locale.ROOT).contains(q)
        }
    }

    fun forLang(list: List<FavoritePhrase>, targetLang: String): List<FavoritePhrase> =
        list.filter { it.targetLang == targetLang }

    fun withUseCount(list: List<FavoritePhrase>, id: String): List<FavoritePhrase> =
        list.map { if (it.id == id) it.copy(useCount = it.useCount + 1) else it }

    fun encode(list: List<FavoritePhrase>): String =
        list.joinToString(",", "[", "]") { p ->
            "{\"id\":${MiniJson.quote(p.id)},\"koText\":${MiniJson.quote(p.koText)},\"foreignText\":${MiniJson.quote(p.foreignText)}," +
                "\"pronunciation\":${MiniJson.quote(p.pronunciation)},\"targetLang\":${MiniJson.quote(p.targetLang)}," +
                "\"createdAtMs\":${p.createdAtMs},\"useCount\":${p.useCount}}"
        }

    fun decode(json: String?): List<FavoritePhrase> {
        if (json.isNullOrBlank()) return emptyList()
        val arr = runCatching { MiniJson.parseArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<FavoritePhrase>()
        for (node in arr) {
            val m = node.asMap() ?: continue
            val p = FavoritePhrase(
                id = m.str("id"),
                koText = m.str("koText"),
                foreignText = m.str("foreignText"),
                pronunciation = m.str("pronunciation"),
                targetLang = m.str("targetLang").ifBlank { "en" },
                createdAtMs = m.num("createdAtMs").toLong(),
                useCount = m.num("useCount").toInt()
            )
            if (p.koText.isBlank() && p.foreignText.isBlank()) continue
            out.add(p)
            if (out.size >= MAX_PHRASES) break
        }
        return out
    }

    fun count(json: String?): Int = decode(json).size
}
