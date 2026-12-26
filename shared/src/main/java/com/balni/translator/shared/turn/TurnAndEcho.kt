package com.balni.translator.shared.turn

import com.balni.translator.shared.text.HangulPronunciation

/**
 * 턴 기반 방향 결정 — 언어 자동감지로 방향이 뒤집히지 않게 **지금 누구 차례**로만 방향을 정한다.
 *
 *  · 1탭(폰 `나 말하기` / 안경 1탭) = 나 말하기(LISTEN_ME) · 길게 누르기 = 상대 말하기(LISTEN_OTHER)
 *  · 수동 토글(TOGGLE_TURN)로 언제든 방향 전환
 *  · 상대 말 번역 표시(SHOW_OTHER)가 끝나면 내 차례(LISTEN_ME)
 *  · 상대 말 번역에 **2지선다 답장 제안**이 있으면 REPLY_WAIT(마이크 닫힘)로 대기 — 3.5초 안에
 *    안경 1탭(pick)을 고르면 REPLY_PICK → SHOW_MINE(읽기 잠금), 시간이 지나면 DISPLAY_DONE → LISTEN_ME
 *  · 안경 1탭(SHOW_OTHER + GLASSES_TAP)은 상대 말 듣기가 아니라 **내 말 듣기(LISTEN_ME)** 로 간다(v1.1 수정)
 *  · 내 말 발음 표시(SHOW_MINE)는 **읽는 동안 마이크 잠금** → 3~4초(LOCK_TIMEOUT) 또는 안경 1탭(GLASSES_TAP)에 상대 차례(LISTEN_OTHER)로 복귀
 *  · 끼어들기(TAP_ME) 후 뒤늦게 RESULT_MINE 이 와도 SHOW_MINE 으로 전이(v1.1)
 *  · TTS 재생·통화 중에는 LOCKED 로 멈췄다가 끝나면 원래 듣던 상태로 복귀
 */
enum class TurnState {
    IDLE,
    LISTEN_OTHER,
    LISTEN_ME,
    TRANSLATING,
    SHOW_OTHER,
    SHOW_MINE,
    /** 답장 제안 2개를 보여 주며 선택을 기다림 — 마이크 닫힘 */
    REPLY_WAIT,
    LOCKED
}

enum class TurnEvent {
    START,
    STOP,
    TAP_ME,
    LONG_PRESS_OTHER,
    TOGGLE_TURN,
    VAD_END,
    RESULT_OTHER,
    RESULT_MINE,
    /** 답장 제안 표시 시작 — SHOW_OTHER → REPLY_WAIT */
    REPLY_WAIT_OPEN,
    /** 안경 1탭으로 답장 제안 선택 — SHOW_OTHER/REPLY_WAIT → SHOW_MINE */
    REPLY_PICK,
    /** v1.3: `[직접 말하기]` 답변 카드 표시 — LISTEN_ME/TRANSLATING → REPLY_WAIT (발음 완료 대기) */
    CUSTOM_REPLY_SHOW,
    DISPLAY_DONE,
    /** v1.2: 3초 자동 이어듣기 대기 시간이 끝나 내 차례로 */
    AUTO_CONTINUE_TIMEOUT,
    GLASSES_TAP,
    LOCK_TIMEOUT,
    TTS_START,
    TTS_END,
    CALL_START,
    CALL_END,
    SILENCE_40S,
    ERROR
}

data class TurnStep(val state: TurnState, val turn: String, val micOpen: Boolean, val reason: String)

class TurnStateMachine(initial: TurnState = TurnState.IDLE) {

    var state: TurnState = initial
        private set

    /** 지금 말하는/말할 사람 — `me` / `other` */
    var turn: String = TURN_OTHER
        private set

    private var resumeState: TurnState = TurnState.LISTEN_OTHER
    /** v1.2: 3초 자동 이어듣기 대기 중인가 — 대기 중 타임아웃에만 내 차례로 넘긴다 */
    private var autoContinueArmed: Boolean = false

    /** 3초 자동 이어듣기 대기 시작 — 지금 상대 말을 듣는 상태에서만 유효 */
    fun armAutoContinue() {
        autoContinueArmed = state == TurnState.LISTEN_OTHER && turn == TURN_OTHER
    }

    fun snapshot(): TurnStep = TurnStep(state, turn, micShouldBeOpen(), reason = "")

    /** 앱 재시작 때 마지막 턴을 복원한다 — 상태는 IDLE 그대로 */
    fun primeTurn(savedTurn: String) {
        turn = if (savedTurn == TURN_ME) TURN_ME else TURN_OTHER
    }

    /** 이 상태에서 마이크가 열려 있어야 하는가(읽기 잠금·TTS·통화 중에는 닫힘) — v1.3: 답장 대기 중에는 음성 선택을 듣는다 */
    fun micShouldBeOpen(): Boolean = state == TurnState.LISTEN_OTHER || state == TurnState.LISTEN_ME || state == TurnState.REPLY_WAIT

    fun handle(event: TurnEvent): TurnStep {
        val before = state
        val armed = autoContinueArmed
        if (event != TurnEvent.AUTO_CONTINUE_TIMEOUT) autoContinueArmed = false
        when (event) {
            TurnEvent.START -> if (state == TurnState.IDLE) {
                state = TurnState.LISTEN_OTHER
                turn = TURN_OTHER
            }

            TurnEvent.STOP -> {
                state = TurnState.IDLE
                resumeState = TurnState.LISTEN_OTHER
            }

            TurnEvent.TAP_ME -> {
                if (state != TurnState.IDLE || true) {
                    state = TurnState.LISTEN_ME
                    turn = TURN_ME
                }
            }

            TurnEvent.LONG_PRESS_OTHER -> {
                state = TurnState.LISTEN_OTHER
                turn = TURN_OTHER
            }

            TurnEvent.TOGGLE_TURN -> when (state) {
                TurnState.LISTEN_ME, TurnState.SHOW_MINE, TurnState.LOCKED ->
                    if (state != TurnState.LOCKED) { state = TurnState.LISTEN_OTHER; turn = TURN_OTHER }
                TurnState.LISTEN_OTHER, TurnState.SHOW_OTHER -> { state = TurnState.LISTEN_ME; turn = TURN_ME }
                TurnState.REPLY_WAIT -> { state = TurnState.LISTEN_ME; turn = TURN_ME }
                TurnState.TRANSLATING ->
                    if (turn == TURN_ME) { state = TurnState.LISTEN_OTHER; turn = TURN_OTHER } else { state = TurnState.LISTEN_ME; turn = TURN_ME }
                TurnState.IDLE -> { state = TurnState.LISTEN_OTHER; turn = TURN_OTHER }
            }

            TurnEvent.VAD_END -> if (state == TurnState.LISTEN_ME || state == TurnState.LISTEN_OTHER) {
                state = TurnState.TRANSLATING
            }

            // v1.7.1 (UTTERANCE-QUEUE-FIX-01): 긴 발화가 조각으로 나뉘어 둘째 조각 결과가 앞 조각의 SHOW_OTHER·REPLY_WAIT 에 도착해도
            //  턴을 잃지 않고 다시 SHOW_OTHER 로 맞춘다(이전에는 무시되어 턴이 'me' 로 남았다)
            TurnEvent.RESULT_OTHER -> if (state == TurnState.TRANSLATING || state == TurnState.LISTEN_OTHER ||
                state == TurnState.SHOW_OTHER || state == TurnState.REPLY_WAIT) {
                state = TurnState.SHOW_OTHER
                turn = TURN_ME
            }

            // 끼어들기(TAP_ME → LISTEN_ME) 뒤 결과가 와도 SHOW_MINE 으로 반드시 전이한다(v1.1)
            TurnEvent.RESULT_MINE -> if (state == TurnState.TRANSLATING || state == TurnState.LISTEN_ME || state == TurnState.SHOW_MINE) {
                state = TurnState.SHOW_MINE
                turn = TURN_ME
            }

            TurnEvent.REPLY_WAIT_OPEN -> if (state == TurnState.SHOW_OTHER) {
                state = TurnState.REPLY_WAIT
                turn = TURN_ME
            }

            TurnEvent.REPLY_PICK -> if (state == TurnState.SHOW_OTHER || state == TurnState.REPLY_WAIT) {
                state = TurnState.SHOW_MINE
                turn = TURN_ME
            }

            // v1.3: [직접 말하기] 번역 결과 카드를 REPLY_WAIT 로 — 표시된 한글 발음을 따라 읽으면 완료
            TurnEvent.CUSTOM_REPLY_SHOW -> if (
                state == TurnState.LISTEN_ME || state == TurnState.TRANSLATING ||
                state == TurnState.SHOW_OTHER || state == TurnState.REPLY_WAIT
            ) {
                state = TurnState.REPLY_WAIT
                turn = TURN_ME
            }

            TurnEvent.DISPLAY_DONE -> when (state) {
                TurnState.SHOW_OTHER, TurnState.REPLY_WAIT -> { state = TurnState.LISTEN_ME; turn = TURN_ME }
                TurnState.SHOW_MINE -> { state = TurnState.LISTEN_OTHER; turn = TURN_OTHER }
                else -> {}
            }

            // v1.2: 3초 이어듣기 대기 중에 이어 말이 없으면 내 차례로
            TurnEvent.AUTO_CONTINUE_TIMEOUT -> if (armed && state == TurnState.LISTEN_OTHER && turn == TURN_OTHER) {
                state = TurnState.LISTEN_ME
                turn = TURN_ME
            }

            // SHOW_OTHER 에서의 안경 1탭은 상대 말 듣기가 아니라 내 말 듣기(LISTEN_ME)
            // v1.3: 일반 듣기 중 1탭 = 나 ↔ 상대 즉시 전환
            TurnEvent.GLASSES_TAP -> when (state) {
                TurnState.SHOW_MINE -> { state = TurnState.LISTEN_OTHER; turn = TURN_OTHER }
                TurnState.SHOW_OTHER, TurnState.REPLY_WAIT -> { state = TurnState.LISTEN_ME; turn = TURN_ME }
                TurnState.LISTEN_ME -> { state = TurnState.LISTEN_OTHER; turn = TURN_OTHER }
                TurnState.LISTEN_OTHER -> { state = TurnState.LISTEN_ME; turn = TURN_ME }
                TurnState.LOCKED -> { state = resumeState; turn = if (resumeState == TurnState.LISTEN_ME) TURN_ME else TURN_OTHER }
                else -> {}
            }

            TurnEvent.LOCK_TIMEOUT -> if (state == TurnState.SHOW_MINE) {
                state = TurnState.LISTEN_OTHER
                turn = TURN_OTHER
            }

            TurnEvent.TTS_START, TurnEvent.CALL_START -> if (state != TurnState.LOCKED && state != TurnState.IDLE) {
                resumeState = state
                state = TurnState.LOCKED
            }

            TurnEvent.TTS_END, TurnEvent.CALL_END -> if (state == TurnState.LOCKED) {
                state = resumeState
                turn = if (resumeState == TurnState.LISTEN_ME) TURN_ME else TURN_OTHER
            }

            // v1.7-TURN-ERROR-KEEP-01: 번역 실패해도 말한 사람 차례를 그대로 유지한다(내 말 실패 → LISTEN_ME)
            TurnEvent.ERROR -> if (state == TurnState.TRANSLATING) {
                if (turn == TURN_ME) {
                    state = TurnState.LISTEN_ME
                    turn = TURN_ME
                } else {
                    state = TurnState.LISTEN_OTHER
                    turn = TURN_OTHER
                }
            }

            TurnEvent.SILENCE_40S -> {}
        }
        val reason = "${before.name} + ${event.name} → ${state.name} (${turn})"
        return TurnStep(state, turn, micShouldBeOpen(), reason)
    }

    companion object {
        const val TURN_ME = "me"
        const val TURN_OTHER = "other"
    }
}

/**
 * 에코·역번역 방지 — **마이크 게이트**.
 *
 *  · **읽는 동안 마이크 잠금**: 내 말의 한글 발음 자막을 보여 준 뒤 3~4초(글자 수 비례, [HangulPronunciation.readingLockMs])
 *    마이크를 닫는다. 내가 한글 발음을 소리내어 읽는 동안 마이크가 그 외국어를 다시 수집해 역번역하는 루프(A-08)를 막는다.
 *    안경 1탭([releaseReadingLock])으로 즉시 재개. 자동으로는 잠금 시간이 끝나면 열린다.
 *  · **TTS 게이트**: TTS 는 기본 OFF. 켰을 때 재생 중에는 마이크를 닫고, 재생이 끝난 뒤에도 300ms 쿨다운을 둔다(잔향).
 *  · **통화 차단**: 통화 중(`MODE_IN_CALL`=2, `MODE_IN_COMMUNICATION`=3)에는 마이크를 열지 않는다.
 */
class EchoGuard(
    private val readingLockMs: (String) -> Long = { pron -> HangulPronunciation.readingLockMs(pron) }
) {
    var callActive: Boolean = false
        private set
    var ttsPlaying: Boolean = false
        private set

    /** v1.5-CALL-MODE-01: 명시적으로 켠 세션만 true — 통화 중 마이크를 허용한다(기본 false = 차단) */
    var callTranslationMode: Boolean = false
        private set

    /** 전화 통역 모드 ON/OFF — 통화 중에 켜면 잠금 게이트를 풀고, 끄면 다시 잠근다 */
    fun setCallTranslationMode(on: Boolean, nowMs: Long) {
        callTranslationMode = on
        if (callActive) {
            gateUntilMs = if (on) maxOf(readingLockUntilMs, ttsCooldownUntilMs, nowMs) else Long.MAX_VALUE
        }
    }

    /** 이 시각(now)까지는 마이크를 열지 않는다 */
    var gateUntilMs: Long = 0L
        private set

    /** 읽기 잠금이 끝나는 시각 */
    var readingLockUntilMs: Long = 0L
        private set

    /** TTS 종료 후 쿨다운이 끝나는 시각 */
    var ttsCooldownUntilMs: Long = 0L
        private set

    fun onPronunciationShown(nowMs: Long, pronunciation: String) {
        val until = nowMs + readingLockMs(pronunciation)
        readingLockUntilMs = maxOf(readingLockUntilMs, until)
        gateUntilMs = maxOf(gateUntilMs, until)
    }

    /** 안경 1탭 — 읽기 잠금만 즉시 푼다(통화·TTS 재생 게이트는 유지) */
    fun releaseReadingLock(nowMs: Long) {
        readingLockUntilMs = nowMs
        gateUntilMs = maxOf(ttsCooldownUntilMs, if (ttsPlaying) Long.MAX_VALUE else 0L)
    }

    fun onTtsStart(nowMs: Long) {
        ttsPlaying = true
    }

    fun onTtsEnd(nowMs: Long) {
        ttsPlaying = false
        ttsCooldownUntilMs = maxOf(ttsCooldownUntilMs, nowMs + COOLDOWN_AFTER_TTS_MS)
        gateUntilMs = maxOf(gateUntilMs, ttsCooldownUntilMs)
    }

    /** AudioManager mode — MODE_IN_CALL(2)/MODE_IN_COMMUNICATION(3) */
    fun onAudioMode(mode: Int, nowMs: Long) {
        val active = callModeActive(mode)
        if (active && !callActive) {
            callActive = true
            gateUntilMs = if (callTranslationMode) maxOf(readingLockUntilMs, ttsCooldownUntilMs, nowMs) else Long.MAX_VALUE
        } else if (!active && callActive) {
            callActive = false
            // v1.5: 통화가 끝나면 전화 통역 모드를 자동으로 끈다(다음 통화는 다시 명시적으로)
            val wasTranslation = callTranslationMode
            callTranslationMode = false
            gateUntilMs = if (wasTranslation) maxOf(readingLockUntilMs, ttsCooldownUntilMs, nowMs) else maxOf(readingLockUntilMs, ttsCooldownUntilMs, nowMs)
        }
    }

    /**
     * v1.7.1-CALL-MODE-AUTO-OFF-FIX-01: HFP 경로는 매 프레임 `onCallActive(false)` 를 부른다.
     *  - 통화 중이 아닐 때(이미 callActive=false)는 **아무것도 바꾸지 않는다** — 켜 둔 전화 통역 모드(callTranslationMode)를
     *    매 프레임 지우던 회귀를 막는다.
     *  - 실제로 통화가 끝나는 전이(true → false)에서만 전화 통역 모드를 끈다.
     */
    fun onCallActive(active: Boolean, nowMs: Long) {
        if (active) {
            if (!callActive) {
                callActive = true
                gateUntilMs = if (callTranslationMode) maxOf(readingLockUntilMs, ttsCooldownUntilMs, nowMs) else Long.MAX_VALUE
            }
        } else if (callActive) {
            callActive = false
            callTranslationMode = false
            gateUntilMs = maxOf(readingLockUntilMs, ttsCooldownUntilMs, nowMs)
        }
    }

    fun canOpenMic(nowMs: Long): Boolean = micBlockReason(nowMs) == null

    /** 마이크를 열 수 없는 이유 — 열 수 있으면 null */
    fun micBlockReason(nowMs: Long): String? = when {
        callActive && !callTranslationMode -> CALL_BLOCK_REASON
        ttsPlaying -> "TTS 재생 중 — 끝나면 마이크가 열립니다"
        nowMs < readingLockUntilMs -> "읽는 동안 마이크 잠금 (1탭으로 재개)"
        nowMs < ttsCooldownUntilMs -> "TTS 끝 잔향 쿨다운(300ms)"
        else -> null
    }

    fun isReadingLocked(nowMs: Long): Boolean = nowMs < readingLockUntilMs

    companion object {
        const val COOLDOWN_AFTER_TTS_MS = 300L
        const val MODE_IN_CALL = 2
        const val MODE_IN_COMMUNICATION = 3
        const val CALL_BLOCK_REASON = "통화 중에는 마이크를 열지 않습니다"

        fun callModeActive(mode: Int): Boolean = mode == MODE_IN_CALL || mode == MODE_IN_COMMUNICATION
    }
}

/**
 * 발화 중 미확정(partial) → 확정(final) **깜빡임 억제** 필터 + 300ms 전송 스로틀.
 *  · partial 은 신뢰도 ≥ [MIN_PARTIAL_CONFIDENCE] 일 때만
 *  · 직전에 보여 준 글자를 **접두사로 유지**(글자가 뒤로 줄거나 바뀌지 않음 — 깜빡임 방지)
 *  · partial 전송 간격 ≥ [MIN_PARTIAL_INTERVAL_MS](300ms)
 *  · final 은 항상 통과(같은 최종문 중복만 버림)
 */
class PartialUpdateFilter(
    private val minPartialConfidence: Double = MIN_PARTIAL_CONFIDENCE,
    private val minIntervalMs: Long = MIN_PARTIAL_INTERVAL_MS
) {
    enum class Verdict { ACCEPT, REJECT_LOW_CONFIDENCE, REJECT_TOO_SOON, REJECT_NOT_PREFIX, REJECT_DUPLICATE, REJECT_BLANK }

    private var lastAcceptedText: String = ""
    private var lastSentAtMs: Long = Long.MIN_VALUE
    private var lastWasFinal: Boolean = false

    val shownText: String get() = lastAcceptedText

    fun offer(text: String, confidence: Double, isFinal: Boolean, nowMs: Long): Pair<Verdict, String?> {
        val clean = text.trim()
        if (clean.isBlank()) return Verdict.REJECT_BLANK to null
        if (isFinal) {
            if (lastWasFinal && clean == lastAcceptedText) return Verdict.REJECT_DUPLICATE to null
            lastAcceptedText = clean
            lastSentAtMs = nowMs
            lastWasFinal = true
            return Verdict.ACCEPT to clean
        }
        if (confidence < minPartialConfidence) return Verdict.REJECT_LOW_CONFIDENCE to null
        if (lastAcceptedText.isNotEmpty() && !clean.startsWith(lastAcceptedText)) return Verdict.REJECT_NOT_PREFIX to null
        if (clean == lastAcceptedText) return Verdict.REJECT_DUPLICATE to null
        if (lastSentAtMs != Long.MIN_VALUE && nowMs - lastSentAtMs < minIntervalMs) return Verdict.REJECT_TOO_SOON to null
        lastAcceptedText = clean
        lastSentAtMs = nowMs
        lastWasFinal = false
        return Verdict.ACCEPT to clean
    }

    fun reset() {
        lastAcceptedText = ""
        lastSentAtMs = Long.MIN_VALUE
        lastWasFinal = false
    }

    companion object {
        const val MIN_PARTIAL_CONFIDENCE = 0.85
        const val MIN_PARTIAL_INTERVAL_MS = 300L
    }
}

/** 안경 전송 스로틀 — `dt`/300ms 간격보다 자주 보내지 않는다(최종·비상 메시지는 예외) */
class HudSendThrottle(private val minIntervalMs: Long = MIN_PARTIAL_INTERVAL_MS) {
    private var lastSentAtMs: Long = Long.MIN_VALUE
    private var lastPayload: String = ""

    fun shouldSend(payload: String, nowMs: Long, important: Boolean = false): Boolean {
        if (important) {
            lastSentAtMs = nowMs
            lastPayload = payload
            return true
        }
        if (payload == lastPayload) return false
        if (lastSentAtMs != Long.MIN_VALUE && nowMs - lastSentAtMs < minIntervalMs) return false
        lastSentAtMs = nowMs
        lastPayload = payload
        return true
    }

    fun reset() {
        lastSentAtMs = Long.MIN_VALUE
        lastPayload = ""
    }

    companion object {
        const val MIN_PARTIAL_INTERVAL_MS = 300L
    }
}

/** 40초 무음이면 안경 자막을 자동으로 지운다 — 키 스트립은 확인 전까지 유지 */
object SilenceClearPolicy {
    /** v1.2: 40초 -> 90초 (가게에서 잠깐 기다려도 결과가 남는다) */
    const val AUTO_CLEAR_MS = 90_000L

    fun shouldClear(lastSpeechAtMs: Long, nowMs: Long, hasPending: Boolean = false): Boolean {
        if (lastSpeechAtMs <= 0L || hasPending) return false
        return nowMs - lastSpeechAtMs >= AUTO_CLEAR_MS
    }
}
