package com.balni.translator.shared.session

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.asList
import com.balni.translator.shared.asMap
import com.balni.translator.shared.num
import com.balni.translator.shared.str
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 대화 기록함 1건 — 날짜별 파일에 영구 보관(옵트인) */
data class ArchiveEntry(
    val tsMs: Long = 0L,
    val speaker: String = "other",
    val direction: String = "target_to_ko",
    val targetLang: String = "en",
    val source: String = "",
    val translated: String = "",
    val pronunciation: String = "",
    val engine: String = ""
)

/**
 * v1.5-HISTORY-ARCHIVE-01 — **6개월 대화 기록함**(옵트인).
 *
 *  · `Prefs.archiveOn` 이 켜져 있을 때만 날짜별 파일(`filesDir/archive/yyyy-MM-dd.json`)로 저장한다(최대 186일 보관).
 *  · 검색: 키워드(원문·번역·발음) · 날짜(yyyy-MM-dd 또는 yyyy-MM) · 언어 코드.
 *  · 내보내기: SRT/VTT/CSV — [SessionLogExporter] 와 같은 형식(첫 기록 시작 기준 상대시간).
 *  · 보존 기간(30/90/180일/무제한) 지난 날짜 파일은 자동 삭제 · 전체 삭제 버튼.
 */
object ConversationArchivePolicy {

    const val MAX_RETENTION_DAYS = 186
    const val RETENTION_30 = 30
    const val RETENTION_90 = 90
    const val RETENTION_180 = 180
    const val RETENTION_FOREVER = 0
    val RETENTION_OPTIONS: List<Int> = listOf(RETENTION_30, RETENTION_90, RETENTION_180, RETENTION_FOREVER)

    fun normalizeRetention(days: Int?): Int = when (days) {
        RETENTION_30, RETENTION_90, RETENTION_180, RETENTION_FOREVER -> days!!
        else -> RETENTION_90
    }

    fun retentionLabel(days: Int?): String = when (normalizeRetention(days)) {
        RETENTION_30 -> "30일"
        RETENTION_90 -> "90일"
        RETENTION_180 -> "6개월(180일)"
        else -> "무제한"
    }

    fun dayKey(tsMs: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        return fmt.format(Date(tsMs))
    }

    fun encodeDay(entries: List<ArchiveEntry>): String {
        val sb = StringBuilder(512)
        sb.append("{\"v\":1,\"entries\":[")
        entries.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"ts\":").append(e.tsMs).append(',')
            sb.append("\"sp\":").append(MiniJson.quote(e.speaker)).append(',')
            sb.append("\"dir\":").append(MiniJson.quote(e.direction)).append(',')
            sb.append("\"lang\":").append(MiniJson.quote(e.targetLang)).append(',')
            sb.append("\"src\":").append(MiniJson.quote(e.source)).append(',')
            sb.append("\"tr\":").append(MiniJson.quote(e.translated)).append(',')
            sb.append("\"pron\":").append(MiniJson.quote(e.pronunciation)).append(',')
            sb.append("\"eng\":").append(MiniJson.quote(e.engine))
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    fun decodeDay(json: String?): List<ArchiveEntry> {
        if (json.isNullOrBlank()) return emptyList()
        val root = runCatching { MiniJson.parseObject(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<ArchiveEntry>()
        for (node in root["entries"].asList()) {
            val m = node.asMap() ?: continue
            val src = m.str("src").trim()
            val tr = m.str("tr").trim()
            if (src.isBlank() && tr.isBlank()) continue
            out.add(
                ArchiveEntry(
                    tsMs = m.num("ts").toLong(),
                    speaker = m.str("sp").ifBlank { "other" },
                    direction = m.str("dir"),
                    targetLang = m.str("lang"),
                    source = src,
                    translated = tr,
                    pronunciation = m.str("pron"),
                    engine = m.str("eng")
                )
            )
        }
        return out
    }

    fun matches(e: ArchiveEntry, query: String = "", dateKey: String = "", lang: String = ""): Boolean {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isNotEmpty()) {
            val hay = (e.source + " " + e.translated + " " + e.pronunciation).lowercase(Locale.ROOT)
            if (!hay.contains(q)) return false
        }
        if (dateKey.isNotBlank()) {
            val d = dayKey(e.tsMs)
            if (dateKey.length >= 7) {
                if (!d.startsWith(dateKey)) return false
            } else if (d != dateKey) return false
        }
        if (lang.isNotBlank()) {
            val want = com.balni.translator.shared.lang.LangRegistry.baseCode(lang)
            if (com.balni.translator.shared.lang.LangRegistry.baseCode(e.targetLang) != want) return false
        }
        return true
    }

    fun search(entries: List<ArchiveEntry>, query: String = "", dateKey: String = "", lang: String = ""): List<ArchiveEntry> =
        entries.filter { matches(it, query, dateKey, lang) }

    /** 오늘 기준으로 보존 기간이 지난 날짜 키인가 — 무제한(0)이면 항상 false */
    fun isExpired(entryDayKey: String, todayKey: String, retentionDays: Int?): Boolean {
        val days = normalizeRetention(retentionDays)
        if (days <= 0) return false
        if (entryDayKey.length < 10 || todayKey.length < 10) return false
        return try {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val d1 = fmt.parse(entryDayKey.substring(0, 10)) ?: return false
            val d2 = fmt.parse(todayKey.substring(0, 10)) ?: return false
            val diff = (d2.time - d1.time) / 86_400_000L
            diff > days
        } catch (_: Exception) { false }
    }

    fun expiredDays(dayKeys: Collection<String>, todayKey: String, retentionDays: Int?): List<String> =
        dayKeys.filter { isExpired(it, todayKey, retentionDays) }

    /** 기록함 → 세션 기록 내보내기 형식(SRT/VTT/CSV)으로 변환 */
    fun toSessionLogEntries(entries: List<ArchiveEntry>): List<SessionLogEntry> =
        entries.sortedBy { it.tsMs }.mapIndexed { i, e ->
            SessionLogEntry(
                index = i + 1,
                startMs = e.tsMs,
                endMs = e.tsMs + 1_000L,
                speaker = e.speaker,
                direction = e.direction,
                targetLang = e.targetLang,
                sourceText = e.source,
                translatedText = e.translated,
                pronunciation = e.pronunciation,
                engine = e.engine
            )
        }

    fun export(entries: List<ArchiveEntry>, ext: String): String =
        SessionLogExporter.format(toSessionLogEntries(entries), ext)

    fun countLabel(count: Int, days: Int?): String =
        "대화 기록함 ${count}건 · 보존 ${retentionLabel(days)} · 옵트인"
}
