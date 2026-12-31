package com.balni.translator.shared.v185

import com.balni.translator.shared.v18.LiveProtocol
import java.util.Locale

/**
 * v1.8.5 (`versionCode 18`) 정책 — 순수 Kotlin/JVM.
 *
 *  ① `v1.8.5-LIVE-TARGET-LANG-BY-TURN-01` — [LiveTurnPolicy]: Gemini Live `translationConfig.targetLanguageCode` 를
 *     **턴에 맞게** — 상대 차례(`other` · 외국어 듣기)는 `ko`(한국어로 번역), 내 차례(`me` · 우리말 말하기)는
 *     `activeTargetLang()`(예 `ja`). `echoTargetLanguage` 는 항상 `false`(이미 대상 언어인 입력을 따라 말하는 패러팅 차단).
 *     턴이 바뀌어 지금 세션 대상과 다르면 세대(gen)를 올려 이전 세션 오디오·자막을 버리고 새 `setup` 으로 재연결한다.
 *  ② `v1.8.5-FOREIGN-REALTIME-VOICE-AND-KO-TEXT-01` — [LiveAudioBacklogPolicy] 재생 백로그 상한(오래된 조각 건너뜀) ·
 *     [LiveSendQueuePolicy] / [BoundedSendQueue] 마이크 스레드 비블로킹 유한 송신 큐(가득 차면 가장 오래된 프레임 폐기).
 *  ③ `v1.8.5-GLASSES-GREEN-NOISE-NEXT-CHECK-01` — [GlassesSleepBrightnessPolicy]: 수면(절전)은 밝기를 더 낮추지 않는다
 *     (v1.8.4 까지 무음 9초 뒤 창 밝기 0.02 — 내비에는 없는 유일한 밝기 격차였고 옅은 녹색 지글지글의 1순위 가설).
 */
object LiveTurnPolicy {
    const val KO = "ko"
    const val TURN_ME = "me"
    const val TURN_OTHER = "other"

    /** 공식 문서 기본값. `true` 면 "이미 대상 언어인 입력"을 그대로 따라 말한다(패러팅) → v1.8.5 는 항상 false */
    const val ECHO_TARGET_LANGUAGE = false

    /**
     * 지금 턴에 맞는 Live 번역 대상 언어 —
     *  · `me`(내 차례 · 우리말 말하기) → `LiveProtocol.targetLanguageCode(activeTargetLang)` (예 `ja`)
     *  · 그 외(상대 차례 · 외국어 듣기) → `ko`
     */
    fun targetForTurn(turn: String, activeTargetLang: String): String =
        if (turn.trim().lowercase(Locale.ROOT) == TURN_ME) LiveProtocol.targetLanguageCode(activeTargetLang) else KO

    /** 지금 세션의 setup 대상과 원하는 대상이 다르면 새 setup 재연결이 필요하다 */
    fun needsNewSession(setupTarget: String, desiredTarget: String): Boolean = setupTarget != desiredTarget

    /** 이 세션이 "내 말(한국어 → 현지어)" 세션인가 — 아니면 상대 말(외국어 → 한국어) 세션 */
    fun isMineSession(setupTarget: String): Boolean = setupTarget != KO

    /** me 세션은 재개 핸들을 버리고 새 세션으로 (재개된 세션은 옛 translationConfig 를 그대로 쓴다) */
    fun resumptionHandleFor(setupTarget: String, desiredTarget: String, current: String): String =
        if (needsNewSession(setupTarget, desiredTarget)) "" else current

    /** 턴 전환으로 재연결할 때 안내 줄 문구 */
    fun turnSwitchNotice(desiredTarget: String, langName: String = ""): String {
        val name = langName.trim()
        return if (desiredTarget == KO) "턴 전환 — 상대 말(한국어로) 실시간 연결 다시 잡는 중…"
        else "턴 전환 — 내 말(${name.ifBlank { desiredTarget.uppercase(Locale.ROOT) }}로) 실시간 연결 다시 잡는 중…"
    }

    /** Live 결과 배지에 붙는 접미사 */
    fun liveBadgeSuffix(): String = " · 실시간"
}

/**
 * v1.8.5 B3 — **Live 오디오 재생 백로그 상한**.
 *
 * 서버는 실시간보다 빠르게 24kHz PCM 을 덩어리로 보내고 `AudioTrack.write` 는 버퍼(83ms)가 차면 블록된다.
 * 재생 대기 큐가 상한([MAX_BACKLOG_MS] 600ms)을 넘으면 **가장 오래된 조각을 건너뛰어** 지금 말해지고 있는 소리에 맞춘다.
 *  24kHz · 16bit · 모노 = 48,000 바이트/초 = **48 바이트/ms**
 */
object LiveAudioBacklogPolicy {
    const val OUTPUT_SAMPLE_RATE = 24_000
    const val BYTES_PER_SAMPLE = 2
    const val OUTPUT_BYTES_PER_MS = OUTPUT_SAMPLE_RATE * BYTES_PER_SAMPLE / 1_000   // 48
    const val MAX_BACKLOG_MS = 600L
    const val MAX_BACKLOG_BYTES = MAX_BACKLOG_MS * OUTPUT_BYTES_PER_MS               // 28,800

    /** base64 문자열 길이 → 디코드될 PCM 바이트 수 추정 (4글자 = 3바이트) */
    fun base64DecodedSize(base64Length: Int): Long {
        if (base64Length <= 0) return 0L
        return base64Length.toLong() * 3L / 4L
    }

    /** PCM 바이트 → 재생 길이(ms) */
    fun msForBytes(bytes: Long, bytesPerMs: Int = OUTPUT_BYTES_PER_MS): Long {
        if (bytes <= 0L || bytesPerMs <= 0) return 0L
        return bytes / bytesPerMs
    }

    /**
     * 이 조각을 건너뛸 것인가 —
     *  · 앞(이미 큐에 있는 것 중 자기보다 뒤)에 대기 중인 오디오가 [maxMs] 를 넘고(`queuedMs > maxMs`)
     *  · 뒤에 새 조각이 있어야(`hasNewer`) 건너뛴다 (마지막 한 조각은 언제나 재생한다)
     */
    fun shouldDropBacklog(queuedMs: Long, maxMs: Long = MAX_BACKLOG_MS, hasNewer: Boolean = true): Boolean =
        hasNewer && queuedMs > maxMs
}

/**
 * v1.8.5 B6 — **마이크 스레드 비블로킹 송신 큐 정책**.
 * 마이크 캡처 스레드가 소켓 write/flush 에서 블로킹되면 발화 앞부분이 잘린다 → 유한 큐(기본 8프레임 = 0.8초)에 넣기만 하고
 * 전용 송신 스레드(`gemini-live-send`)가 소켓에 쓴다. 큐가 가득 차면 **가장 오래된 프레임을 버린다**(최신 우선).
 */
object LiveSendQueuePolicy {
    const val CAPACITY_FRAMES = 8
    /** 100ms 프레임 기준 큐 전체 길이 */
    val CAPACITY_MS: Long get() = CAPACITY_FRAMES * 100L

    /** 넘치면 버릴 개수 */
    fun overflowCount(queuedAfterAdd: Int, capacity: Int = CAPACITY_FRAMES): Int =
        (queuedAfterAdd - capacity).coerceAtLeast(0)

    fun shouldDrop(queuedAfterAdd: Int, capacity: Int = CAPACITY_FRAMES): Boolean = queuedAfterAdd > capacity
}

/**
 * 유한 FIFO 큐 — 가득 차면 가장 오래된 항목을 버린다. **송신 스레드가 `poll` 로 기다리고, 마이크 스레드는 `offer` 로 넣기만 한다**(블로킹 0).
 */
class BoundedSendQueue<T>(private val capacity: Int = LiveSendQueuePolicy.CAPACITY_FRAMES) {
    private val lock = java.lang.Object()
    private val items = ArrayDeque<T>()

    @Volatile var droppedTotal: Int = 0
        private set

    /** 큐 끝에 넣는다 — 넘친 만큼 가장 오래된 것부터 버리고 버린 개수를 돌려준다 */
    fun offer(item: T): Int {
        var dropped = 0
        synchronized(lock) {
            items.addLast(item)
            val over = LiveSendQueuePolicy.overflowCount(items.size, capacity)
            repeat(over) {
                items.removeFirst()
                dropped++
            }
            if (dropped > 0) droppedTotal += dropped
            lock.notifyAll()
        }
        return dropped
    }

    /**
     * 항목이 들어올 때까지 최대 [timeoutMs] 기다린다 — 없으면 null.
     * v1.8.6 `CRASH-FREEZE-GUARD-AND-LOG-01`: `lock.wait` 의 `InterruptedException` 을 잡지 않으면,
     *  연결을 닫을 때 `senderThread.interrupt()` 가 부른 인터럽트가 `gemini-live-send` 스레드를 그대로 죽여
     *  **앱 프로세스가 크래시**(턴 전환 순간 다운 증세의 확정 경로)한다 → 잡아서 null 로 돌려준다.
     */
    fun poll(timeoutMs: Long): T? {
        synchronized(lock) {
            var remaining = timeoutMs
            while (items.isEmpty()) {
                if (remaining <= 0L) return null
                val start = System.currentTimeMillis()
                try {
                    lock.wait(remaining)
                } catch (_: InterruptedException) {
                    return null
                }
                remaining -= (System.currentTimeMillis() - start)
            }
            return items.removeFirst()
        }
    }

    fun size(): Int = synchronized(lock) { items.size }

    fun clear() {
        synchronized(lock) {
            items.clear()
            lock.notifyAll()
        }
    }
}

/**
 * v1.8.5 `GLASSES-GREEN-NOISE-NEXT-CHECK-01` (가설 H1) — **수면(절전)은 밝기를 더 낮추지 않는다**.
 *
 * v1.8.4 까지 통역 안경앱은 무음 9초 뒤 `screenBrightness = 0.02`(2%) 로 내려갔다.
 * 내비(`rokid-maps`)는 어느 상태에서도 0.40 아래로 내려가지 않았고, 단색 녹색 MicroLED 도파관은 이 저휘도 구간에서
 * 패널 구동이 얕은 듀티로 일렁이며 "옅은 녹색 + 지글지글"로 보일 수 있다 — 두 앱에 남은 유일한 밝기 격차였다.
 * v1.8.5 부터 잠들어도 창 밝기는 안경 시스템 밝기 그대로 두고(하한 [MIN_AWAKE_BRIGHTNESS]), 프리셋은 야외·저전력만.
 */
object GlassesSleepBrightnessPolicy {
    /** 화면이 켜져 있는 동안의 밝기 하한 — 내비 야간 하한과 같은 값 (2% 암흑 없음) */
    const val MIN_AWAKE_BRIGHTNESS = 0.40f
    /** 수면이 밝기를 낮추는가 — v1.8.5 는 언제나 false */
    const val SLEEP_LOWERS_BRIGHTNESS = false

    /** 잠들어도 시스템 밝기 그대로 (수면은 밝기가 아니라 화면 내용으로만 표현) */
    fun brightnessWhileSleeping(base: Float): Float = base

    /** 밝기 하한 적용 — 야외 1.0 은 예외(그대로) */
    fun withFloor(value: Float, outdoor: Boolean = false): Float =
        if (outdoor) value else if (value in 0f..MIN_AWAKE_BRIGHTNESS) maxOf(value, MIN_AWAKE_BRIGHTNESS) else value

    /** 요약: 수면 프리셋이 적용되는가 — 항상 false */
    fun appliesSleepPreset(sleeping: Boolean): Boolean = SLEEP_LOWERS_BRIGHTNESS && sleeping
}
