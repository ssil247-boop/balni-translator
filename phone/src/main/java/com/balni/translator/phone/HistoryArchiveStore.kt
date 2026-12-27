package com.balni.translator.phone

import android.content.Context
import com.balni.translator.shared.session.ArchiveEntry
import com.balni.translator.shared.session.ConversationArchivePolicy
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * v1.5-HISTORY-ARCHIVE-01 — **대화 기록함 저장소** (앱 전용 `filesDir/archive/yyyy-MM-dd.json`).
 *
 *  · 옵트인(`Prefs.archiveOn`)일 때만 [append] 한다. 하루 파일당 최대 500건.
 *  · v1.7.2-ARCHIVE-ASYNC-INDEX-OPT-01: 매 턴 메인 스레드에서 전체 JSON 을 다시 읽고·파싱·쓰던 것을
 *    **단일 백그라운드 쓰기 스레드 + 날짜별 메모리 캐시 + 증분 카운트**로 바꿨다(체감 지연 0).
 *  · 검색·보존 기간 자동 삭제·전체 삭제·내보내기는 [ConversationArchivePolicy] 순수 로직에 위임한다.
 *  · 대화 원문이 들어 있으므로 로그에 남기지 않는다.
 */
object HistoryArchiveStore {

    private const val DIR = "archive"
    private const val MAX_PER_DAY = 500

    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "archive-writer").apply { isDaemon = true } }

    /** 날짜별 메모리 캐시 — 쓰기 스레드만 만진다 */
    private val dayCache = HashMap<String, MutableList<ArchiveEntry>>()
    @Volatile private var countCache: Int = -1

    private fun dir(context: Context): File = File(context.filesDir, DIR).apply { if (!exists()) mkdirs() }

    /** 기록 1건 — 파일 I/O 는 백그라운드 쓰기 스레드가 한다 */
    fun append(context: Context, entry: ArchiveEntry) {
        val app = context.applicationContext ?: context
        val day = ConversationArchivePolicy.dayKey(entry.tsMs)
        countCache = if (countCache >= 0) countCache + 1 else -1
        try {
            writer.execute {
                try {
                    val list = dayCache.getOrPut(day) {
                        val f = File(dir(app), "$day.json")
                        val loaded = if (f.exists()) ConversationArchivePolicy.decodeDay(f.readText(Charsets.UTF_8)) else emptyList()
                        loaded.toMutableList()
                    }
                    list.add(entry)
                    while (list.size > MAX_PER_DAY) list.removeAt(0)
                    File(dir(app), "$day.json").writeText(ConversationArchivePolicy.encodeDay(list), Charsets.UTF_8)
                } catch (_: Exception) {
                    // 디스크 오류가 번역을 막지 않게 조용히 넘어간다
                }
            }
        } catch (_: Exception) {}
    }

    /** 대기 중인 쓰기를 잠깐 마무리 — 읽기 직전에 호출 */
    private fun flush(maxWaitMs: Long = 800L) {
        try {
            writer.submit { }.get(maxWaitMs, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {}
    }

    fun dayKeys(context: Context): List<String> {
        flush()
        return dir(context).listFiles()?.filter { it.isFile && it.name.endsWith(".json") }
            ?.map { it.name.removeSuffix(".json") }?.sorted() ?: emptyList()
    }

    fun loadDay(context: Context, dayKey: String): List<ArchiveEntry> {
        flush()
        return try {
            val f = File(dir(context), "$dayKey.json")
            if (f.exists()) ConversationArchivePolicy.decodeDay(f.readText(Charsets.UTF_8)) else emptyList()
        } catch (_: Exception) { emptyList() }
    }

    fun loadAll(context: Context): List<ArchiveEntry> =
        dayKeys(context).flatMap { loadDay(context, it) }.sortedBy { it.tsMs }

    fun search(context: Context, query: String = "", dateKey: String = "", lang: String = ""): List<ArchiveEntry> =
        ConversationArchivePolicy.search(loadAll(context), query, dateKey, lang)

    fun count(context: Context): Int {
        val cached = countCache
        if (cached >= 0) return cached
        val n = try { loadAll(context).size } catch (_: Exception) { 0 }
        countCache = n
        return n
    }

    fun deleteDays(context: Context, keys: List<String>): Int {
        flush()
        var n = 0
        for (k in keys) {
            try {
                val f = File(dir(context), "$k.json")
                if (f.exists() && f.delete()) n++
                dayCache.remove(k)
            } catch (_: Exception) {}
        }
        countCache = -1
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
        dayCache.clear()
        countCache = 0
        return n
    }
}
