package com.balni.translator.shared.audio

/**
 * v1.7-FAST-SPEECH-STREAM-CHUNK-01 — 빠른 외국인 발화 대응 정책(순수 Kotlin/JVM).
 *
 * ① [UtteranceChunker] — 긴 연속 발화를 **짧은 호흡·에너지 저하 틈**에서 앞부분부터 잘라 먼저 보낸다.
 *    · 발화가 [minChunkMs] (기본 4.5초) 를 넘긴 뒤, 문턱 대비 [dipRatio] 아래로 [dipFramesMs] (기본 180ms)
 *      이어지면 그 지점에서 분할(cut) → 앞부분을 즉시 전송해 25초 대기를 줄인다.
 *    · 아무 틈도 없으면 [maxChunkMs] (12초) 에서 강제로 자른다.
 *    · [isLong] — 12초 넘는 장문 발화에 "나눠 말해 주세요" 안내를 띄울지 판단.
 * ② [UtteranceQueue] — 번역 요청·안경 표시 중에 들어온 다음 발화를 놓치지 않게 버퍼링(최대 [capacity]건).
 */
class UtteranceChunker(
    val minChunkMs: Int = 4_500,
    val dipFramesMs: Int = 180,
    val dipRatio: Double = 0.55,
    val maxChunkMs: Int = 12_000,
    /** v1.7.2: 최대 분할에 가까워지면(문장 끝 우선) 더 짧은 은 텀(80ms)에도 자른다 */
    val sentenceEndWindowMs: Int = 1_500,
    val sentenceEndDipMs: Int = 80
) {
    var chunkMs: Int = 0
        private set
    private var dipMs: Int = 0

    fun reset() {
        chunkMs = 0
        dipMs = 0
    }

    /**
     * VAD 가 발화 중이라 판단한 프레임마다 호출한다.
     * @param inSilence v1.8 #4: VAD 가 무음 구간(종료 대기)으로 보고 있는 프레임이면 dip 을 세지 않는다 — 꼬리 침묵에서 먼저 잘려
     *        별도 final 이 생기던 문제(2차 점검 §3-2)를 막는다. 최대 길이 강제 분할은 그대로 적용.
     * @return true 면 **지금까지의 버퍼를 하나의 chunk 로 잘라 보내고**, 이후 프레임은 새 chunk 로 이어 붙인다.
     */
    fun onFrame(rms: Double, frameMs: Int, threshold: Double, inSilence: Boolean = false): Boolean {
        val t = frameMs.coerceAtLeast(1)
        chunkMs += t
        if (chunkMs >= maxChunkMs) {
            reset()
            return true
        }
        if (chunkMs < minChunkMs) {
            dipMs = 0
            return false
        }
        if (inSilence) {
            dipMs = 0
            return false
        }
        val dipLine = threshold.coerceAtLeast(1.0) * dipRatio
        if (rms < dipLine) dipMs += t else dipMs = 0
        // v1.7.2: 최대 길이 직전에는 더 짧은 은 텀에서도 자른다(문장 끝 우선 — 12초 강제 절단 전에 끊는다)
        val nearMax = chunkMs >= maxChunkMs - sentenceEndWindowMs
        val need = if (nearMax) minOf(dipFramesMs, sentenceEndDipMs) else dipFramesMs
        if (dipMs >= need) {
            reset()
            return true
        }
        return false
    }
}

/** v1.7: 번역 중·표시 중에 들어온 다음 발화를 놓치지 않게 쌓아 두는 작은 큐(최신 위주, 오래된 것부터 버림) */
class UtteranceQueue<T>(val capacity: Int = 2) {
    private val q = ArrayDeque<T>()

    val size: Int get() = q.size
    val isEmpty: Boolean get() = q.isEmpty()

    fun enqueue(item: T): Boolean {
        while (q.size >= capacity.coerceAtLeast(1)) q.removeFirst()
        q.addLast(item)
        return true
    }

    fun peek(): T? = q.firstOrNull()

    fun poll(): T? = q.removeFirstOrNull()

    fun clear() = q.clear()
}

object LongUtterancePolicy {
    /** 이 길이를 넘는 발화는 "나눠 말하면 더 정확해요" 안내 대상 */
    const val WARN_MS = 12_000L
    const val WARN_TEXT = "장문 발화예요 — 나눠 말하면 더 정확해요"

    fun isLong(durationMs: Long): Boolean = durationMs > WARN_MS
}
