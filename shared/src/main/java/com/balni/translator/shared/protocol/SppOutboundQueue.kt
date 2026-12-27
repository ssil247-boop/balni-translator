package com.balni.translator.shared.protocol

/**
 * v1.7.1-SPP-ASYNC-QUEUE-FIX-01 — 안경 SPP 송신용 **연결별 유한 큐**(순수 Kotlin/JVM).
 *
 *  · 상태(`status`)·자막(`subtitle`)은 최신값 하나만 의미 있으므로 **전용 슬롯에 덮어쓰기**한다 — 아직 못 나간
 *    옛 상태·옛 자막은 버리고 새 값만 남긴다. 이 두 슬롯은 용량과 별개라 가득 차도 상태·자막은 잃지 않는다.
 *  · 그 밖의 메시지(답장·clear·mic_req 등)와 APK 조각은 [capacity] 칸의 유한 큐에 넣는다.
 *    APK 조각은 하나라도 버리면 전송이 깨지므로 [offerBlocking] 으로 자리가 날 때까지 기다린다(백그라운드 스레드).
 *  · [take] 는 송신 스레드가 하나씩 꺼낸다 — 제어(CLEAR·MIC_REQ) → 상태 → 자막 → 큐 순서라 펌업 도중에도 HUD가 멈추지 않는다.
 *  · v1.7.2-SPP-QUEUE-ORDER-FIX-01: `CLEAR` 가 들어오면 아직 못 나간 옛 자막·상태를 비우고 맨 앞에 둔다 —
 *    `CLEAR` 뒤 새 자막이 옛 자막보다 먼저 나가는 순서 역전이 없다.
 *  · v1.7.2-SPP-QUEUE-CTRL-RESERVE-01: APK 조각으로 큐가 가득 차도 `mic_req`·`clear` 같은 제어 메시지는
 *    [controlReserve] 예약 칸에 들어가 드롭되지 않는다.
 *  · 모든 메서드는 짧은 락만 잡고 I/O 를 하지 않는다 — 메인 스레드에서 불러도 ANR 이 나지 않는다.
 */
class SppOutboundQueue(val capacity: Int = DEFAULT_CAPACITY, val controlReserve: Int = DEFAULT_CONTROL_RESERVE) {

    enum class Kind { STATUS, SUBTITLE, REPLY, CLEAR, MIC_REQ, APK_CTRL, APK_CHUNK, OTHER }

    data class Item(val json: String, val kind: Kind, /** v1.7.2: 큐에 넣은 순번(0 = 미지정) */ val seq: Long = 0L)

    private val lock = Object()
    private val queue = ArrayDeque<Item>()
    private var latestStatus: Item? = null
    private var latestSubtitle: Item? = null
    private var closed = false
    private var seqCounter = 0L

    private val cap: Int get() = capacity.coerceAtLeast(1)
    private val reserved: Int get() = controlReserve.coerceAtLeast(0)

    fun size(): Int = synchronized(lock) { queue.size + (if (latestStatus != null) 1 else 0) + (if (latestSubtitle != null) 1 else 0) }

    fun queueSize(): Int = synchronized(lock) { queue.size }

    fun isEmpty(): Boolean = synchronized(lock) { queue.isEmpty() && latestStatus == null && latestSubtitle == null }

    fun isClosed(): Boolean = synchronized(lock) { closed }

    fun close() {
        synchronized(lock) { closed = true; lock.notifyAll() }
    }

    private fun isControl(kind: Kind): Boolean = kind == Kind.CLEAR || kind == Kind.MIC_REQ

    private fun dropOldestNonApkLocked(): Boolean {
        for (i in queue.indices) {
            val k = queue[i].kind
            if (k != Kind.APK_CHUNK && k != Kind.APK_CTRL) {
                queue.removeAt(i)
                return true
            }
        }
        return false
    }

    /** 비차단 넣기. 상태·자막은 덮어쓰기, 제어(CLEAR·MIC_REQ)는 예약 칸으로 꼭 넣는다. 닫혔거나 APK 로만 가득 차면 false */
    fun offer(item: Item): Boolean {
        synchronized(lock) {
            if (closed) return false
            val numbered = if (item.seq == 0L) item.copy(seq = ++seqCounter) else item
            when (numbered.kind) {
                Kind.STATUS -> latestStatus = numbered
                Kind.SUBTITLE -> latestSubtitle = numbered
                Kind.CLEAR -> {
                    // v1.7.2: 옛 자막·상태를 비우고 제어 메시지를 맨 앞에 — 순서 역전 방지
                    latestSubtitle = null
                    latestStatus = null
                    val it2 = queue.iterator()
                    while (it2.hasNext()) {
                        val k = it2.next().kind
                        if (k == Kind.SUBTITLE || k == Kind.STATUS) it2.remove()
                    }
                    queue.addFirst(numbered)
                }
                Kind.MIC_REQ -> {
                    // v1.7.2: 제어 메시지는 예약 칸까지 허용 — APK 로 가득 차도 드롭하지 않는다
                    if (queue.size >= cap + reserved && !dropOldestNonApkLocked()) return false
                    queue.addFirst(numbered)
                }
                else -> {
                    if (queue.size >= cap && !dropOldestNonApkLocked()) return false
                    queue.addLast(numbered)
                }
            }
            lock.notifyAll()
            return true
        }
    }

    /** APK 조각처럼 잃으면 안 되는 메시지 — 자리가 날 때까지 최대 [maxWaitMs] 기다린다 */
    fun offerBlocking(item: Item, maxWaitMs: Long = 5_000L): Boolean {
        if (item.kind == Kind.STATUS || item.kind == Kind.SUBTITLE) return offer(item)
        if (isControl(item.kind)) return offer(item)
        synchronized(lock) {
            if (closed) return false
            val numbered = if (item.seq == 0L) item.copy(seq = ++seqCounter) else item
            val deadline = System.currentTimeMillis() + maxWaitMs
            while (!closed && queue.size >= cap) {
                val remain = deadline - System.currentTimeMillis()
                if (remain <= 0L) return false
                try {
                    lock.wait(minOf(remain, 50L))
                } catch (_: InterruptedException) {
                    return false
                }
            }
            if (closed) return false
            queue.addLast(numbered)
            lock.notifyAll()
            return true
        }
    }

    /** 송신 스레드가 하나씩 꺼낸다 — 제어(맨 앞) → 상태 → 자막 → 큐 순. 닫히고 다 비었으면 null */
    fun take(): Item? {
        synchronized(lock) {
            while (true) {
                val head = queue.firstOrNull()
                if (head != null && isControl(head.kind)) {
                    queue.removeFirst()
                    return head
                }
                latestStatus?.let { latestStatus = null; return it }
                latestSubtitle?.let { latestSubtitle = null; return it }
                if (queue.isNotEmpty()) return queue.removeFirst()
                if (closed) return null
                try {
                    // v1.7.2-MINOR-CLEANUP-OPT-01: offer 쪽 notifyAll 로 바로 깨고, 닫힘 확인용 200ms 상한만 둔다
                    lock.wait(200L)
                } catch (_: InterruptedException) {
                    return null
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            queue.clear()
            latestStatus = null
            latestSubtitle = null
        }
    }

    companion object {
        const val DEFAULT_CAPACITY = 64
        const val DEFAULT_CONTROL_RESERVE = 8
    }
}
