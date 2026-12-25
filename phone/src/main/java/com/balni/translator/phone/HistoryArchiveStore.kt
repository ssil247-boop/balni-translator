package com.balni.translator.phone

import android.content.Context
import com.balni.translator.shared.session.ArchiveEntry
import com.balni.translator.shared.session.ConversationArchivePolicy
import java.io.File

/**
 * v1.5-HISTORY-ARCHIVE-01 — **대화 기록함 저장소** (앱 전용 `filesDir/archive/yyyy-MM-dd.json`).
 *
 *  · 옵트인(`Prefs.archiveOn`)일 때만 [append] 한다. 하루 파일당 최대 500건.
 *  · 검색·보존 기간 자동 삭제·전체 삭제·내보내기는 [ConversationArchivePolicy] 순수 로직에 위임한다.
 *  · 대화 원문이 들어 있으므로 로그에 남기지 않는다.
 */
object HistoryArchiveStore {

    private const val DIR = "archive"
    private const val MAX_PER_DAY = 500

    private fun dir(context: Context): File = File(context.filesDir, DIR).apply { if (!exists()) mkdirs() }

    fun append(context: Context, entry: ArchiveEntry) {
        try {
            val day = ConversationArchivePolicy.dayKey(entry.tsMs)
            val f = File(dir(context), "$day.json")
            val existing = if (f.exists()) ConversationArchivePolicy.decodeDay(f.readText(Charsets.UTF_8)) else emptyList()
            val list = (existing + entry).takeLast(MAX_PER_DAY)
            f.writeText(ConversationArchivePolicy.encodeDay(list), Charsets.UTF_8)
        } catch (_: Exception) {
            // 디스크 오류가 번역을 막지 않게 조용히 넘어간다
        }
    }

    fun dayKeys(context: Context): List<String> =
        dir(context).listFiles()?.filter { it.isFile && it.name.endsWith(".json") }
            ?.map { it.name.removeSuffix(".json") }?.sorted() ?: emptyList()

    fun loadDay(context: Context, dayKey: String): List<ArchiveEntry> = try {
        val f = File(dir(context), "$dayKey.json")
        if (f.exists()) ConversationArchivePolicy.decodeDay(f.readText(Charsets.UTF_8)) else emptyList()
    } catch (_: Exception) { emptyList() }

    fun loadAll(context: Context): List<ArchiveEntry> =
        dayKeys(context).flatMap { loadDay(context, it) }.sortedBy { it.tsMs }

    fun search(context: Context, query: String = "", dateKey: String = "", lang: String = ""): List<ArchiveEntry> =
        ConversationArchivePolicy.search(loadAll(context), query, dateKey, lang)

    fun count(context: Context): Int = try { loadAll(context).size } catch (_: Exception) { 0 }

    fun deleteDays(context: Context, keys: List<String>): Int {
        var n = 0
        for (k in keys) {
            try {
                val f = File(dir(context), "$k.json")
                if (f.exists() && f.delete()) n++
            } catch (_: Exception) {}
        }
        return n
    }

    /** 보존 기간이 지난 날짜 파일 삭제 — 지운 파일 수 */
    fun cleanupExpired(context: Context, retentionDays: Int?, nowMs: Long = System.currentTimeMillis()): Int {
        val today = ConversationArchivePolicy.dayKey(nowMs)
        val expired = ConversationArchivePolicy.expiredDays(dayKeys(context), today, retentionDays)
        return deleteDays(context, expired)
    }

    fun wipe(context: Context): Int {
        val keys = dayKeys(context)
        val n = deleteDays(context, keys)
        try { dir(context).delete() } catch (_: Exception) {}
        return n
    }
}
