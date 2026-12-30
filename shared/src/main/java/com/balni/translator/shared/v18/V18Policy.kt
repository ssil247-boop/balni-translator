package com.balni.translator.shared.v18

import com.balni.translator.shared.lang.LangRegistry
import java.util.Locale

/**
 * v1.8 (`versionCode 13`) 정책 — 순수 Kotlin/JVM.
 *
 *  Wave 2 (v1.7.5 예정분) + 독립 2차 점검 6건을 한 번에 반영한 v1.8 통합 펌업의 정책 모음.
 *
 *  ① [SimultaneousStreamPolicy] — `#4 v1.7.4-SIMULTANEOUS-STREAM-A-01`: 짧은 슬라이딩 구간(1:1 1.5초 · dip 120ms · ratio 0.70 · max 4초).
 *     독일어·일본어(de·ja)는 기존 8.5초 청커 규칙을 그대로 유지한다(일괄 단축 금지).
 *  ② [TtsSentencePolicy] / [TtsSentenceQueue] — `#4 ↔ #10 ↔ #6`: 상대 발화 중에는 TTS 를 보류하고 **완성 문장만** 버퍼링,
 *     발화가 끝나면 문장 단위 `QUEUE_ADD` 로 이어 읽는다. 부분 조각에는 절대 speak() 하지 않는다.
 *  ③ [NetLatencyPolicy] — `#9 v1.7.4-NET-FALLBACK-LATENCY-01`: 최악 46.5초 폴백 축소(connect 3초 · read 8초 · 총 9초 예산),
 *     스트림 HTTP 4xx(429 포함)는 비스트리밍 재호출 없이 즉시 오류, UtteranceQueue 용량 4.
 *  ④ [TurnOverrideGuardPolicy] — `#13 v1.7.4-INTERRUPT-TURN-OVERRIDE-01`: chooseMe/chooseOther/토글 직후 남은 상대 발화가 턴을 되돌리지 않게.
 *  ⑤ [DeferredReplyPolicy] — `#18 v1.7.4-DEFERRED-REPLY-ORPHAN-01`: deferReply 고착 시 1.5초 뒤 보류 답변힌트를 1회 표시.
 *  ⑥ [MicStopFragmentPolicy] — `S2-T01`: 안경 마이크 `mic_stop`(강제 종료) 파편(150ms 미만) 폐기.
 *  ⑦ [TtsTimeoutPolicy] — `S2-T04`: TTS 게이트 타임아웃 상한 25초 → 60초(155자+ 장문에서 조기 개방 방지).
 *  ⑧ [ReplayPartialPolicy] — `#16-orig N12`: 스트리밍 부분 자막("받는 중")은 재연결 replay 에 싣지 않는다.
 */
object SimultaneousStreamPolicy {
    /** 1:1 · 주변 전체 — 짧은 슬라이딩 구간 */
    const val SHORT_MIN_CHUNK_MS = 1_500
    const val SHORT_MAX_CHUNK_MS = 4_000
    const val SHORT_DIP_FRAMES_MS = 120
    const val SHORT_DIP_RATIO = 0.70
    /** de·ja 기존 규칙 유지(일괄 단축 금지) */
    const val LONG_MIN_CHUNK_MS = 8_500
    const val LONG_MAX_CHUNK_MS = 12_000
    const val LONG_DIP_FRAMES_MS = 180
    const val LONG_DIP_RATIO = 0.55

    /** 기본 1:1 영어 시나리오에서 목표 첫 자막 — 발화 시작 후 2.5초 내 */
    const val FIRST_SUBTITLE_TARGET_MS = 2_500

    data class ChunkSpec(
        val minChunkMs: Int,
        val dipFramesMs: Int,
        val dipRatio: Double,
        val maxChunkMs: Int
    )

    fun isLongClauseLang(lang: String?): Boolean {
        val base = LangRegistry.baseCode(lang).lowercase(Locale.ROOT)
        return base == "de" || base == "ja"
    }

    fun chunkSpec(lang: String?): ChunkSpec = if (isLongClauseLang(lang)) {
        ChunkSpec(LONG_MIN_CHUNK_MS, LONG_DIP_FRAMES_MS, LONG_DIP_RATIO, LONG_MAX_CHUNK_MS)
    } else {
        ChunkSpec(SHORT_MIN_CHUNK_MS, SHORT_DIP_FRAMES_MS, SHORT_DIP_RATIO, SHORT_MAX_CHUNK_MS)
    }

    /** 상대 발화가 아직 이어지는 중(또는 조각이 남음) — TTS 를 보류하고 문장만 버퍼링한다 */
    fun shouldDeferTts(deferReply: Boolean): Boolean = deferReply
}

/**
 * 문장 단위 TTS 큐.
 *  · `text` 는 번역문(부분 또는 최종). `cursor` 는 이미 문장으로 잘라 낸 위치.
 *  · 종결 부호(`. ! ? 。 ！ ？ … ,`) 뒤에서 문장을 자른다. 구분자가 `.`/`,` 로만 이루어진 숫자(1.5, 1,000)는 자르지 않는다.
 *  · 같은 문장이 큐에 연속으로 들어오면(SSE 누적 중복) 다시 넣지 않는다 — 중복 읽기 0건.
 */
object TtsSentencePolicy {
    private const val ENDINGS = ".!?。！？…,，"

    fun isSentenceEnd(ch: Char): Boolean = ENDINGS.indexOf(ch) >= 0

    private fun isDigit(ch: Char): Boolean = ch in '0'..'9'

    /** 문장 끝 판정 — 구두점 뒤가 문장 끝(또는 공백/다음 구두점/따옴표)이고, 숫자 구분자(1.5 · 1,000)가 아닐 때 */
    fun boundaryAt(text: String, i: Int): Boolean {
        val ch = text[i]
        if (!isSentenceEnd(ch)) return false
        val prev = if (i > 0) text[i - 1] else ' '
        val next = if (i + 1 < text.length) text[i + 1] else ' '
        // 숫자 사이의 . , 는 문장 끝이 아니다
        if ((ch == '.' || ch == ',' || ch == '，') && isDigit(prev) && isDigit(next)) return false
        if (ch == ',' || ch == '，') {
            // 쉼표는 뒤에 공백이 오거나 문장 끝일 때만 경계
            return next == ' ' || i + 1 >= text.length
        }
        return true
    }

    /**
     * `cursor` 이후로 새로 완성된 문장 목록과 다음 커서를 돌려준다.
     * 문장 끝까지 안 온 꼬리는 다음 호출로 미룬다(cursor 는 그 문장 시작 그대로).
     */
    fun takeCompleteSentences(text: String, cursor: Int): Pair<List<String>, Int> {
        if (cursor >= text.length) return emptyList<String>() to cursor
        val out = ArrayList<String>()
        var i = cursor
        var start = cursor
        while (i < text.length) {
            if (boundaryAt(text, i)) {
                // 구두점 연속(?! / ...)은 한 덩어리로 묶는다
                var end = i
                while (end + 1 < text.length && isSentenceEnd(text[end + 1]) && !isDigit(text.getOrElse(end + 1) { ' ' })) end++
                val seg = text.substring(start, end + 1).trim()
                if (seg.isNotEmpty()) out.add(seg)
                var next = end + 1
                while (next < text.length && text[next] == ' ') next++
                start = next
                i = next
                continue
            }
            i++
        }
        return out to start
    }

    /** 최종 결과에서 남은 꼬리(문장 부호 없이 끝난 부분)까지 읽을 문장으로 — 이미 읽은 커서 이후만 */
    fun finalRemainder(text: String, cursor: Int): String {
        if (cursor >= text.length) return ""
        return text.substring(cursor).trim()
    }
}

class TtsSentenceQueue(
    private val maxSentences: Int = 8,
    private val ttlMs: Long = com.balni.translator.shared.v181.TtsQueueTtlPolicy.TTL_MS
) {
    private data class Item(val text: String, val createdAtMs: Long)
    private val queue = ArrayDeque<Item>()
    private var lastAdded: String = ""
    /** 큐가 비워지기 전까지 같은 문장을 다시 넣지 않는다(SSE 누적·재전송 중복 0건) */
    private val seen = HashSet<String>()

    val size: Int get() = queue.size
    val isEmpty: Boolean get() = queue.isEmpty()

    /**
     * 새 문장들을 큐에 넣는다 — 이미 큐에 들어가 있던 문장과 같으면(중복) 건너뛴다.
     * v1.8.1 `STOP-FLUSH-TTS-QUEUE-01`: `nowMs`(생성 시각)를 함께 보관해 오래 밀린 문장을 TTL 로 폐기한다.
     */
    fun addAll(sentences: List<String>, nowMs: Long = 0L) {
        for (raw in sentences) {
            val s = raw.trim()
            if (s.isEmpty()) continue
            if (s == lastAdded) continue
            if (!seen.add(s)) continue
            queue.addLast(Item(s, nowMs))
            lastAdded = s
            while (queue.size > maxSentences.coerceAtLeast(1)) {
                val removed = queue.removeFirst()
                seen.remove(removed.text)
            }
        }
    }

    /**
     * 지금 재생할 문장 목록. v1.8.1: `nowMs` 가 주어지면 생성 시각 기준 TTL 을 넘긴 문장은 버리고 돌려준다
     * (뒤늦은 버스트 재생 방지). `nowMs = 0` 이면 TTL 검사 없이 전부 돌려준다(기존 호출 호환).
     */
    fun drainAll(nowMs: Long = 0L): List<String> {
        val out = ArrayList<String>(queue.size)
        for (item in queue) {
            if (nowMs > 0L && item.createdAtMs > 0L && nowMs - item.createdAtMs > ttlMs) continue
            out.add(item.text)
        }
        clear()
        return out
    }

    /** TTL 을 넘긴 문장만 지금 비운다 — 남은 개수를 돌려준다 */
    fun discardStale(nowMs: Long): Int {
        if (nowMs <= 0L) return 0
        var dropped = 0
        val it = queue.iterator()
        while (it.hasNext()) {
            val item = it.next()
            if (item.createdAtMs > 0L && nowMs - item.createdAtMs > ttlMs) {
                it.remove()
                seen.remove(item.text)
                dropped++
            }
        }
        if (queue.isEmpty()) lastAdded = ""
        return dropped
    }

    fun clear() {
        queue.clear()
        seen.clear()
        lastAdded = ""
    }
}

object NetLatencyPolicy {
    /** 스트림 연결 타임아웃 — 5초 → 3초 */
    const val CONNECT_TIMEOUT_MS = 3_000
    /** 스트림·비스트림 읽기 타임아웃 — 12초 → 8초 */
    const val READ_TIMEOUT_MS = 8_000
    /** 오디오 요청 1건의 전체 시간 예산 — 이 안에 결과 또는 오류를 낸다(최악 46.5초 → 9초) */
    const val TOTAL_BUDGET_MS = 9_000L
    /** 번역 중 들어온 다음 발화 큐 용량 — 2 → 4 */
    const val UTTERANCE_QUEUE_CAPACITY = 4
    /** 재시도 백오프 — 500/1000/2000 → 300/700/1200 */
    val BACKOFF_MS = longArrayOf(300L, 700L, 1_200L)

    /** 스트림 HTTP 4xx(429·400·403)는 비스트리밍으로 재호출하지 않는다 — 429 중복 호출 차단 */
    fun shouldFallbackToNonStream(httpCode: Int): Boolean = httpCode !in 400..499

    /** 이 HTTP 코드가 한도 초과(429)인가 — 즉시 오류/폴백 */
    fun isRateLimit(httpCode: Int): Boolean = httpCode == 429

    fun overBudget(startedAtMs: Long, nowMs: Long, budgetMs: Long = TOTAL_BUDGET_MS): Boolean =
        nowMs - startedAtMs >= budgetMs

    /** 남은 예산(ms) — 0 이면 시간 초과 */
    fun remainingBudgetMs(startedAtMs: Long, nowMs: Long, budgetMs: Long = TOTAL_BUDGET_MS): Long =
        (budgetMs - (nowMs - startedAtMs)).coerceAtLeast(0L)

    fun delayMs(attempt: Int): Long = BACKOFF_MS[attempt.coerceIn(0, BACKOFF_MS.size - 1)]
}

/**
 * `#13 v1.7.4-INTERRUPT-TURN-OVERRIDE-01` — 내가 1탭(chooseMe)하거나 토글한 직후,
 * 그 전에 모으고 있던 상대 발화가 늦게 도착해 턴을 다시 상대로 되돌리지 않게 한다.
 */
object TurnOverrideGuardPolicy {
    const val GUARD_MS = 1_200L

    /** 방금 턴을 강제로 바꿨는가 — 그 직후 [GUARD_MS] 안이고, 발화 turn 이 지금 턴과 다르면 낡은 발화로 보고 버린다 */
    fun shouldDropStaleUtterance(utteranceTurn: String, currentTurn: String, msSinceOverride: Long): Boolean {
        if (msSinceOverride < 0L || msSinceOverride > GUARD_MS) return false
        return utteranceTurn != currentTurn
    }
}

/**
 * `#18 v1.7.4-DEFERRED-REPLY-ORPHAN-01` — deferReply 로 보류한 답변힌트가 영원히 안 뜨는 경우를 막는 폴백 타임아웃.
 */
object DeferredReplyPolicy {
    const val FLUSH_MS = 1_500L

    /** 보류 후보를 지금 1회 표시해야 하는가 — 세션 살아 있음 · 표시 중 아님 · 대기열 없음 · 요청 없음 · 상대 침묵 */
    fun shouldFlush(
        sessionActive: Boolean,
        hasDeferred: Boolean,
        pendingRepliesVisible: Boolean,
        pendingRequest: Boolean,
        queueEmpty: Boolean,
        otherSpeaking: Boolean
    ): Boolean = sessionActive && hasDeferred && !pendingRepliesVisible && !pendingRequest && queueEmpty && !otherSpeaking
}

object MicStopFragmentPolicy {
    /** 안경 `mic_stop`(강제 종료)으로 끝난 조각 — 유성 시간이 minSpeechMs 미만이면 파편으로 보고 폐기 */
    fun shouldDropFragment(force: Boolean, voicedMs: Int, minSpeechMs: Int): Boolean =
        force && voicedMs < minSpeechMs
}

object TtsTimeoutPolicy {
    /** v1.7.4 까지 상한 25초 — 155자+ 번역문은 TTS 가 아직 읽는 중에 게이트가 먼저 열렸다(S2-T04). 상한을 60초로 */
    const val MIN_MS = 3_000L
    const val MAX_MS = 60_000L
    const val CHAR_MS = 220L
    const val PAD_MS = 2_500L

    fun timeoutMs(sayLength: Int, rate: Float): Long {
        val r = rate.coerceIn(0.5f, 1.5f)
        return ((sayLength.coerceAtLeast(0) * CHAR_MS + PAD_MS) / r).toLong().coerceIn(MIN_MS, MAX_MS)
    }

    /** TTS 큐에 남은 문장이 있으면 게이트를 아직 닫아 둔다 — 큐 소진 시에만 해제 */
    fun shouldEndGate(remainingQueued: Int): Boolean = remainingQueued <= 0
}

object ReplayPartialPolicy {
    /** "… · 받는 중" 부분 자막인가 — 재연결 replay 에 싣지 않는다 */
    fun isPartialSubtitle(text: String): Boolean = text.contains("받는 중")
}
