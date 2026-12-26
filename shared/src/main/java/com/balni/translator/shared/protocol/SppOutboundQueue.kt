package com.balni.translator.shared.protocol

/**
 * v1.7.1-SPP-ASYNC-QUEUE-FIX-01 — 안경 SPP 송신용 **연결별 유한 큐**(순수 Kotlin/JVM).
 *
 *  · 상태(`status`)·자막(`subtitle`)은 최신값 하나만 의미 있으므로 **전용 슬롯에 덮어쓰기**한다 — 아직 못 나간
 *    옛 상태·옛 자막은 버리고 새 값만 남긴다. 이 두 슬롯은 용량과 별개라 가득 차도 상태·자막은 잃지 않는다.
 *  · 그 밖의 메시지(답장·clear·mic_req 등)와 APK 조각은 [capacity] 칸의 유한 큐에 넣는다.
 *    APK 조각은 하나라도 버리면 전송이 깨지므로 [offerBlocking] 으로 자리가 날 때까지 기다린다(백그라운드 스레드).
 *  · [take] 는 송신 스레드가 하나씩 꺼낸다 — 상태 → 자막 → 큐 순서라 펌업 도중에도 HUD가 멈추지 않는다.
 *  · 모든 메서드는 짧은 락만 잡고 I/O 를 하지 않는다 — 메인 스레드에서 불러도 ANR 이 나지 않는다.
 */
class SppOutboundQueue(val capacity: Int = DEFAULT_CAPACITY) {

    enum class Kind { STATUS, SUBTITLE, REPLY, CLEAR, MIC_REQ, APK_CTRL, APK_CHUNK, OTHER }

    data class Item(val json: String, val kind: Kind)

    private val lock = Object()
    private val queue = ArrayDeque<Item>()
    private var latestStatus: Item? = null
    private var latestSubtitle: Item? = null
    private var closed = false

    private val cap: Int get() = capacity.coerceAtLeast(1)

    fun size(): Int = synchronized(lock) { queue.size + (if (latestStatus != null) 1 else 0) + (if (latestSubtitle != null) 1 else 0) }

    fun queueSize(): Int = synchronized(lock) { queue.size }

    fun isEmpty(): Boolean = synchronized(lock) { queue.isEmpty() && latestStatus == null && latestSubtitle == null }

    fun isClosed(): Boolean = synchronized(lock) { closed }

    fun close() {
        synchronized(lock) { closed = true; lock.notifyAll() }
    }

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

    /** 비차단 넣기. 상태·자막은 덮어쓰기, 그 밖은 가득 차면 오래된 비-APK 를 버리고 넣는다. 닫혔거나 APK 로만 가득 차면 false */
    fun offer(item: Item): Boolean {
        synchronized(lock) {
            if (closed) return false
            when (item.kind) {
                Kind.STATUS -> latestStatus = item
                Kind.SUBTITLE -> latestSubtitle = item
                else -> {
                    if (queue.size >= cap && !dropOldestNonApkLocked()) return false
                    queue.addLast(item)
                }
            }
            lock.notifyAll()
            return true
        }
    }

    /** APK 조각처럼 잃으면 안 되는 메시지 — 자리가 날 때까지 최대 [maxWaitMs] 기다린다 */
    fun offerBlocking(item: Item, maxWaitMs: Long = 5_000L): Boolean {
        if (item.kind == Kind.STATUS || item.kind == Kind.SUBTITLE) return offer(item)
        val deadline = System.currentTimeMillis() + maxWaitMs
        synchronized(lock) {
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
            queue.addLast(item)
            lock.notifyAll()
            return true
        }
    }

    /** 송신 스레드가 하나씩 꺼낸다 — 상태 → 자막 → 큐 순. 닫히고 다 비었으면 null */
    fun take(): Item? {
        synchronized(lock) {
            while (true) {
                latestStatus?.let { latestStatus = null; return it }
                latestSubtitle?.let { latestSubtitle = null; return it }
                if (queue.isNotEmpty()) return queue.removeFirst()
                if (closed) return null
                try {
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
    }
}
