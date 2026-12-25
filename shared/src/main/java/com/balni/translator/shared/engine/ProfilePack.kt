package com.balni.translator.shared.engine

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.asList
import com.balni.translator.shared.asMap
import com.balni.translator.shared.str
import java.util.Locale

/** 장기체류 프로필 1건 — 이름·주소·기관·메모 */
data class ProfileEntry(
    val id: String = "",
    val label: String = "",
    val name: String = "",
    val address: String = "",
    val note: String = ""
) {
    fun line(): String = buildList {
        if (label.isNotBlank()) add("[$label]")
        if (name.isNotBlank()) add(name)
        if (address.isNotBlank()) add(address)
        if (note.isNotBlank()) add("($note)")
    }.joinToString(" ")
}

/**
 * v1.5-PROFILE-PACK-01 — **장기체류 프로필 팩**.
 *
 *  · 집주인·은행·병원·보험·회사·시청 등 여러 사람/기관의 이름·주소·메모를 동시에 저장한다(최대 [MAX_ENTRIES]건).
 *  · 활성 프로필은 번역 요청의 문맥(파트너 이름 대신 `[이름]` 마스킹 · 준비 메모 문맥 보강)에만 쓰이고 이 기기에만 저장된다.
 *  · 기존 한 칸 프로필(`Prefs.partnerName`/`partnerRelation`)과 용어집·준비 메모는 그대로 유지한다.
 */
object ProfilePackPolicy {

    const val MAX_ENTRIES = 12
    const val MAX_LABEL = 20
    const val MAX_NAME = 60
    const val MAX_ADDRESS = 120
    const val MAX_NOTE = 120

    fun normalize(list: List<ProfileEntry>): List<ProfileEntry> = list
        .map { it.copy(label = it.label.trim().take(MAX_LABEL), name = it.name.trim().take(MAX_NAME), address = it.address.trim().take(MAX_ADDRESS), note = it.note.trim().take(MAX_NOTE)) }
        .filter { it.name.isNotBlank() || it.address.isNotBlank() || it.note.isNotBlank() }
        .take(MAX_ENTRIES)

    fun add(list: List<ProfileEntry>, entry: ProfileEntry, nowMs: Long = 0L): List<ProfileEntry> {
        val clean = entry.copy(
            id = entry.id.ifBlank { "pf-$nowMs-${(list.size + 1)}" },
            label = entry.label.trim().take(MAX_LABEL),
            name = entry.name.trim().take(MAX_NAME),
            address = entry.address.trim().take(MAX_ADDRESS),
            note = entry.note.trim().take(MAX_NOTE)
        )
        if (clean.name.isBlank() && clean.address.isBlank() && clean.note.isBlank()) return list
        val replaced = list.filter { it.id != clean.id }
        return (replaced + clean).take(MAX_ENTRIES)
    }

    fun remove(list: List<ProfileEntry>, id: String): List<ProfileEntry> = list.filter { it.id != id }

    fun find(list: List<ProfileEntry>, id: String): ProfileEntry? = list.firstOrNull { it.id == id }

    fun encode(list: List<ProfileEntry>): String {
        val sb = StringBuilder(256)
        sb.append('[')
        normalize(list).forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(MiniJson.quote(e.id)).append(',')
            sb.append("\"label\":").append(MiniJson.quote(e.label)).append(',')
            sb.append("\"name\":").append(MiniJson.quote(e.name)).append(',')
            sb.append("\"addr\":").append(MiniJson.quote(e.address)).append(',')
            sb.append("\"note\":").append(MiniJson.quote(e.note))
            sb.append('}')
        }
        sb.append(']')
        return sb.toString()
    }

    fun decode(json: String?): List<ProfileEntry> {
        if (json.isNullOrBlank()) return emptyList()
        val arr = runCatching { MiniJson.parse(json) }.getOrNull() as? List<*> ?: return emptyList()
        val out = ArrayList<ProfileEntry>()
        for (node in arr) {
            val m = node as? Map<*, *> ?: continue
            out.add(
                ProfileEntry(
                    id = (m["id"] as? String).orEmpty(),
                    label = (m["label"] as? String).orEmpty(),
                    name = (m["name"] as? String).orEmpty(),
                    address = (m["addr"] as? String).orEmpty(),
                    note = (m["note"] as? String).orEmpty()
                )
            )
        }
        return normalize(out)
    }

    /** 번역 요청 문맥에 붙일 한 줄 — 활성 프로필이 없으면 빈 문자열 */
    fun contextLine(entry: ProfileEntry?): String {
        if (entry == null) return ""
        val line = entry.line().ifBlank { return "" }
        return "Saved contact/place card: " + line.take(MAX_LABEL + MAX_NAME + MAX_ADDRESS + MAX_NOTE + 12)
    }

    /** 프로필 이름 마스킹 대상 목록 */
    fun maskNames(list: List<ProfileEntry>): List<String> =
        list.flatMap { listOf(it.name, it.label) }.map { it.trim() }.filter { it.length >= 2 }.distinct()

    fun labelOf(entry: ProfileEntry): String = entry.label.ifBlank { entry.name.ifBlank { "프로필" }.take(12) }

    fun summary(list: List<ProfileEntry>): String =
        if (list.isEmpty()) "저장된 연락처·주소 카드 없음" else "저장된 카드 ${list.size}건 · " + list.joinToString(", ") { labelOf(it) }.take(80)

    fun lowercaseLabel(s: String): String = s.trim().lowercase(Locale.ROOT)
}
