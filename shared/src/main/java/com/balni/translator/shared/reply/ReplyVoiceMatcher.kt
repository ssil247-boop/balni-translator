package com.balni.translator.shared.reply

import java.util.Locale

import com.balni.translator.shared.protocol.ReplyOption

/**
 * v1.3 음성 발음 매칭 — 추천 답변(2건)·`[직접 말하기]` 카드를 소리내어 읽으면 자동 선택/완료한다.
 *
 *  · 순수 Kotlin/JVM — 안드로이드 밖에서 단위 테스트한다.
 *  · 매칭 대상: 각 답변의 **외국어 원문** · **한글 발음** · **한국어 해석** + 번호 호칭(`1번`/`첫 번째`/`2번`/`두 번째`,
 *    앞·뒤·중간 순서 무관). `1번` 같은 번호는 말 안 어디에 있어도 잡고, `이번`·`일번` 처럼 짧고 흔한 말은
 *    전사 전체가 그 말일 때만 번호 호칭으로 본다.
 *  · 경량 유사도: 문자 2-gram Dice 계수와 정규화 편집 거리 중 큰 값 (0~1). 공백·문장부호·대소문자는 무시한다.
 *  · **오매칭 방지**: 임계치([MIN_SCORE]) 미만이면 선택하지 않는다. 두 답변 점수가 [AMBIGUITY_MARGIN] 안으로
 *    비슷하면 [ReplyVerdict.Ambiguous] — 선택을 확정하지 않고 대기한다.
 */
object ReplyVoiceMatcher {

    const val MIN_SCORE = 0.55
    const val AMBIGUITY_MARGIN = 0.08
    const val MIN_TRANSCRIPT_CHARS = 2

    /** 번호 호칭 — strong 은 전사 어디에 있어도, weak 는 전사 전체가 그 말일 때만 */
    private val STRONG_NUMBER_WORDS: Map<Int, List<String>> = mapOf(
        0 to listOf("1번", "첫번째", "첫째", "번호1"),
        1 to listOf("2번", "두번째", "둘째", "번호2"),
        2 to listOf("3번", "세번째", "셋째", "번호3")
    )
    private val WEAK_NUMBER_WORDS: Map<Int, List<String>> = mapOf(
        0 to listOf("일번", "하나"),
        1 to listOf("이번", "둘"),
        2 to listOf("삼번", "셋")
    )

    /** 매칭 판정 결과 */
    sealed class ReplyVerdict {
        data class Picked(val index: Int, val score: Double, val byNumber: Boolean = false) : ReplyVerdict()
        /** 두 답변이 비슷해 확정하지 않음 — 대기 유지 */
        object Ambiguous : ReplyVerdict()
        /** 임계치 미만·짧은 소음 — 대기 유지(또는 한국어 직접 답변으로 진행) */
        object NoMatch : ReplyVerdict()
    }

    /** 공백·문장부호·대소문자를 지우고 글자·숫자만 남긴다 */
    fun normalize(text: String): String = text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private fun bigrams(s: String): List<String> =
        if (s.length < 2) listOf(s) else (0 until s.length - 1).map { s.substring(it, it + 2) }

    private fun diceCoefficient(x: String, y: String): Double {
        val bx = bigrams(x)
        val by = bigrams(y)
        if (bx.isEmpty() || by.isEmpty()) return 0.0
        val counts = HashMap<String, Int>()
        for (g in bx) counts[g] = (counts[g] ?: 0) + 1
        var hit = 0
        for (g in by) {
            val c = counts[g] ?: 0
            if (c > 0) {
                counts[g] = c - 1
                hit++
            }
        }
        return 2.0 * hit / (bx.size + by.size)
    }

    private fun levenshtein(a: String, b: String): Int {
        val n = a.length
        val m = b.length
        if (n == 0) return m
        if (m == 0) return n
        var prev = IntArray(m + 1) { it }
        var cur = IntArray(m + 1)
        for (i in 1..n) {
            cur[0] = i
            for (j in 1..m) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev
            prev = cur
            cur = t
        }
        return prev[m]
    }

    /** 0~1 유사도 — 정규화 후 완전 일치 1.0, 아니면 Dice·편집거리 중 큰 값 */
    fun similarity(a: String, b: String): Double {
        val x = normalize(a)
        val y = normalize(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        // 너무 긴 문자열은 앞 120자만 비교(경량)
        val xa = x.take(120)
        val ya = y.take(120)
        val dice = diceCoefficient(xa, ya)
        val lev = 1.0 - levenshtein(xa, ya).toDouble() / maxOf(xa.length, ya.length)
        return maxOf(dice, lev)
    }

    /** 전사에서 번호 호칭 하나만 잡히면 그 인덱스, 없거나 여러 개면 null */
    fun numberCallIndex(transcript: String): Int? {
        val raw = transcript.lowercase(Locale.ROOT)
        val compact = raw.filter { !it.isWhitespace() }
        val norm = normalize(raw)
        if (norm.isEmpty()) return null
        val hits = LinkedHashSet<Int>()
        for ((idx, words) in STRONG_NUMBER_WORDS) {
            for (w in words) {
                if (compact.contains(w)) hits.add(idx)
            }
        }
        for ((idx, words) in WEAK_NUMBER_WORDS) {
            for (w in words) {
                if (norm == w) hits.add(idx)
            }
        }
        return if (hits.size == 1) hits.first() else null
    }

    /** 답변 1건의 매칭 후보 — 외국어 원문 · 한글 발음 · 한국어 해석 */
    fun candidatesFor(option: ReplyOption): List<String> =
        listOf(option.text, option.pronunciation, option.meaningKo).map { it.trim() }.filter { it.isNotBlank() }

    private fun bestScore(cleanTranscript: String, options: List<ReplyOption>): Double {
        var best = 0.0
        for (opt in options) {
            for (c in candidatesFor(opt)) {
                val n = normalize(c)
                if (n.isEmpty()) continue
                // 짧은 후보(2글자 이하)는 완전 일치만 — 우연한 부분 일치 방지
                val s = if (n.length <= 2) (if (cleanTranscript == n) 1.0 else 0.0) else similarity(cleanTranscript, n)
                if (s > best) best = s
            }
        }
        return best
    }

    /**
     * 추천 답변(2건) 중 음성으로 말한 것 판정.
     * @param options 답장 블록의 옵션(추천 답변 + [직접 말하기]) — 추천 답변만 점수 비교에 쓴다
     */
    fun judgeReply(transcript: String, options: List<ReplyOption>): ReplyVerdict {
        val rec = options.withIndex().filter { !it.value.isCustom }
        if (rec.isEmpty()) return ReplyVerdict.NoMatch
        val clean = normalize(transcript)
        if (clean.length < MIN_TRANSCRIPT_CHARS) return ReplyVerdict.NoMatch
        val num = numberCallIndex(transcript)
        if (num != null && options.getOrNull(num) != null) {
            return ReplyVerdict.Picked(num, 1.0, byNumber = true)
        }
        val scored = rec.map { (idx, opt) -> idx to bestScore(clean, listOf(opt)) }.sortedByDescending { it.second }
        val best = scored.first()
        if (best.second < MIN_SCORE) return ReplyVerdict.NoMatch
        val second = scored.getOrNull(1)
        if (second != null && second.second >= MIN_SCORE && best.second - second.second < AMBIGUITY_MARGIN) {
            return ReplyVerdict.Ambiguous
        }
        return ReplyVerdict.Picked(best.first, best.second)
    }

    /** `[직접 말하기]` 카드 — 표시된 한글 발음(또는 외국어 원문)을 따라 읽었는가 */
    fun matchesCustomCompletion(transcript: String, custom: ReplyOption): Boolean {
        val clean = normalize(transcript)
        if (clean.length < MIN_TRANSCRIPT_CHARS) return false
        val cands = listOf(custom.pronunciation, custom.text).map { it.trim() }.filter { it.isNotBlank() }
        if (cands.isEmpty()) return false
        return cands.any { c ->
            val n = normalize(c)
            if (n.length <= 2) clean == n else similarity(clean, n) >= MIN_SCORE
        }
    }
}
