package com.balni.translator.shared.session

import java.util.Locale

/**
 * 세션 대화 기록 1건 — 옵트인(`Prefs.sessionLogOn`, 기본 OFF)일 때만 쌓는다.
 * 타임스탬프·순번·방향·원문·번역·한글 발음·엔진을 담아 **SRT / VTT / CSV** 로 내보낸다.
 */
data class SessionLogEntry(
    val index: Int = 0,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    /** `me` / `other` */
    val speaker: String = "other",
    val direction: String = "target_to_ko",
    val targetLang: String = "en",
    val sourceText: String = "",
    val translatedText: String = "",
    val pronunciation: String = "",
    val engine: String = ""
)

object SessionLogExporter {

    const val SRT_EXT = "srt"
    const val VTT_EXT = "vtt"
    const val CSV_EXT = "csv"

    /** 이 값 이상이면 세션 상대시간이 아니라 epoch ms 로 본다(1일 = 86,400,000ms) */
    const val EPOCH_THRESHOLD_MS = 86_400_000L

    /**
     * v1.5-LOG-TIME-01: epoch ms 타임코드가 그대로 들어오면(예: v1.4 `appendSessionLog` 버그) 첫 기록 시작을
     * 세션 시작(0)으로 삼아 상대시간으로 바꿔 준다. 이미 상대시간이면 그대로 둔다.
     */
    fun relativize(entries: List<SessionLogEntry>): List<SessionLogEntry> {
        if (entries.isEmpty()) return entries
        val minStart = entries.minOf { if (it.startMs > 0L) it.startMs else Long.MAX_VALUE }
        if (minStart == Long.MAX_VALUE || minStart < EPOCH_THRESHOLD_MS) return entries
        return entries.map {
            it.copy(
                startMs = (it.startMs - minStart).coerceAtLeast(0L),
                endMs = (it.endMs - minStart).coerceAtLeast(0L)
            )
        }
    }

    private fun pad(n: Long, w: Int = 2): String = n.toString().padStart(w, '0')

    /** `HH:MM:SS,mmm` (SRT) 또는 `HH:MM:SS.mmm` (VTT) */
    fun timecode(ms: Long, vtt: Boolean = false): String {
        val v = ms.coerceAtLeast(0L)
        val h = v / 3_600_000L
        val m = (v % 3_600_000L) / 60_000L
        val s = (v % 60_000L) / 1000L
        val milli = v % 1000L
        val sep = if (vtt) "." else ","
        return "${pad(h)}:${pad(m)}:${pad(s)}$sep${pad(milli, 3)}"
    }

    private fun endOf(e: SessionLogEntry): Long = if (e.endMs > e.startMs) e.endMs else e.startMs + 1_000L

    private fun cueText(e: SessionLogEntry): String {
        val a = e.sourceText.trim().replace("\r", " ").replace("\n", " ")
        val b = e.translatedText.trim().replace("\r", " ").replace("\n", " ")
        return buildString {
            if (a.isNotBlank()) append(a)
            if (b.isNotBlank()) {
                if (isNotEmpty()) append('\n')
                append(b)
            }
        }
    }

    /** SubRip (.srt) — 순번 · 타임코드 · 원문/번역 2줄 */
    fun srt(entries: List<SessionLogEntry>): String {
        val sb = StringBuilder()
        relativize(entries).forEachIndexed { i, e ->
            sb.append(i + 1).append('\n')
            sb.append(timecode(e.startMs, vtt = false)).append(" --> ").append(timecode(endOf(e), vtt = false)).append('\n')
            val t = cueText(e)
            if (t.isNotBlank()) sb.append(t).append('\n')
            sb.append('\n')
        }
        return sb.toString()
    }

    /** WebVTT (.vtt) */
    fun vtt(entries: List<SessionLogEntry>): String {
        val sb = StringBuilder("WEBVTT\n\n")
        relativize(entries).forEachIndexed { i, e ->
            sb.append(i + 1).append('\n')
            sb.append(timecode(e.startMs, vtt = true)).append(" --> ").append(timecode(endOf(e), vtt = true)).append('\n')
            val t = cueText(e)
            if (t.isNotBlank()) sb.append(t).append('\n')
            sb.append('\n')
        }
        return sb.toString()
    }

    private fun csvCell(v: String): String {
        val s = v.replace("\r", " ").replace("\n", " ")
        return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    /** CSV — 헤더 1줄 + 기록마다 1줄 (UTF-8 BOM 없음, 표준 RFC4180 이스케이프) */
    fun csv(entries: List<SessionLogEntry>): String {
        val sb = StringBuilder()
        sb.append("index,start,end,speaker,direction,target_lang,source,translated,pronunciation,engine\n")
        relativize(entries).forEachIndexed { i, e ->
            val idx = if (e.index > 0) e.index else i + 1
            sb.append(idx).append(',')
            sb.append(csvCell(timecode(e.startMs))).append(',')
            sb.append(csvCell(timecode(endOf(e)))).append(',')
            sb.append(csvCell(e.speaker)).append(',')
            sb.append(csvCell(e.direction)).append(',')
            sb.append(csvCell(e.targetLang)).append(',')
            sb.append(csvCell(e.sourceText)).append(',')
            sb.append(csvCell(e.translatedText)).append(',')
            sb.append(csvCell(e.pronunciation)).append(',')
            sb.append(csvCell(e.engine)).append('\n')
        }
        return sb.toString()
    }

    fun format(entries: List<SessionLogEntry>, ext: String): String = when (ext.lowercase(Locale.ROOT)) {
        VTT_EXT -> vtt(entries)
        CSV_EXT -> csv(entries)
        else -> srt(entries)
    }

    fun fileName(nowMs: Long, ext: String): String {
        // 로컬 시각 없이 epoch 기반 — 파일명 충돌 방지
        return String.format(Locale.US, "balni-translator-session-%d.%s", nowMs, ext.lowercase(Locale.ROOT))
    }
}
