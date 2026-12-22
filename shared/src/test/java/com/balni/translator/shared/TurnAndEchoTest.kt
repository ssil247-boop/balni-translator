package com.balni.translator.shared

import com.balni.translator.shared.turn.EchoGuard
import com.balni.translator.shared.text.HangulPronunciation
import com.balni.translator.shared.turn.HudSendThrottle
import com.balni.translator.shared.turn.PartialUpdateFilter
import com.balni.translator.shared.turn.SilenceClearPolicy
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnAndEchoTest {

    @Test fun `시작하면 상대 말 듣기부터`() {
        val m = TurnStateMachine()
        assertEquals(TurnState.IDLE, m.state)
        val step = m.handle(TurnEvent.START)
        assertEquals(TurnState.LISTEN_OTHER, step.state)
        assertEquals("other", step.turn)
        assertTrue(step.micOpen)
    }

    @Test fun `1탭은 나 말하기 · 길게 누르기는 상대 말하기`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START)
        assertEquals(TurnState.LISTEN_ME, m.handle(TurnEvent.TAP_ME).state)
        assertEquals("me", m.turn)
        assertEquals(TurnState.LISTEN_OTHER, m.handle(TurnEvent.LONG_PRESS_OTHER).state)
        assertEquals("other", m.turn)
    }

    @Test fun `수동 토글로 방향을 바꾼다`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START)
        m.handle(TurnEvent.TOGGLE_TURN)
        assertEquals(TurnState.LISTEN_ME, m.state)
        m.handle(TurnEvent.TOGGLE_TURN)
        assertEquals(TurnState.LISTEN_OTHER, m.state)
    }

    @Test fun `상대 말 번역이 끝나면 내 차례로`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START)
        m.handle(TurnEvent.VAD_END)
        assertEquals(TurnState.TRANSLATING, m.state)
        val step = m.handle(TurnEvent.RESULT_OTHER)
        assertEquals(TurnState.SHOW_OTHER, step.state)
        assertEquals("me", step.turn)
        assertEquals(TurnState.LISTEN_ME, m.handle(TurnEvent.DISPLAY_DONE).state)
    }

    @Test fun `내 말은 발음 표시 후 읽기 잠금 상태가 된다`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START)
        m.handle(TurnEvent.TAP_ME)
        m.handle(TurnEvent.VAD_END)
        val step = m.handle(TurnEvent.RESULT_MINE)
        assertEquals(TurnState.SHOW_MINE, step.state)
        assertFalse("읽는 중에는 마이크가 닫힌다", step.micOpen)
        // 잠금 시간이 끝나면 상대 차례로 복귀
        val after = m.handle(TurnEvent.LOCK_TIMEOUT)
        assertEquals(TurnState.LISTEN_OTHER, after.state)
        assertTrue(after.micOpen)
    }

    @Test fun `안경 1탭으로 읽기 잠금을 즉시 풀고 상대 말로`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START); m.handle(TurnEvent.TAP_ME); m.handle(TurnEvent.VAD_END); m.handle(TurnEvent.RESULT_MINE)
        val step = m.handle(TurnEvent.GLASSES_TAP)
        assertEquals(TurnState.LISTEN_OTHER, step.state)
        assertEquals("other", step.turn)
    }

    @Test fun `TTS 와 통화 중에는 LOCKED 로 멈췄다가 원래대로`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START)
        m.handle(TurnEvent.TAP_ME)
        assertEquals(TurnState.LOCKED, m.handle(TurnEvent.TTS_START).state)
        assertFalse(m.micShouldBeOpen())
        assertEquals(TurnState.LISTEN_ME, m.handle(TurnEvent.TTS_END).state)
        assertEquals(TurnState.LOCKED, m.handle(TurnEvent.CALL_START).state)
        assertEquals(TurnState.LISTEN_ME, m.handle(TurnEvent.CALL_END).state)
    }

    @Test fun `에러 나면 상대 말 듣기로 복귀 · 정지하면 IDLE`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START); m.handle(TurnEvent.VAD_END)
        assertEquals(TurnState.LISTEN_OTHER, m.handle(TurnEvent.ERROR).state)
        assertEquals(TurnState.IDLE, m.handle(TurnEvent.STOP).state)
    }

    @Test fun `에코 가드 - 읽는 동안 v1_2 글자수 비례 잠금 후 자동 해제`() {
        val g = EchoGuard()
        assertTrue(g.canOpenMic(0L))
        val pron = "웨어 이즈 더 게이트?"
        val lockMs = HangulPronunciation.readingLockMs(pron)
        g.onPronunciationShown(1_000L, pron)
        assertFalse(g.canOpenMic(1_000L))
        assertFalse(g.canOpenMic(1_000L + lockMs - 1))
        assertTrue(g.isReadingLocked(1_000L + lockMs - 1))
        assertTrue(g.canOpenMic(1_000L + lockMs))
        assertNull(g.micBlockReason(1_000L + lockMs + 100))
        assertTrue(g.micBlockReason(1_100L)!!.contains("읽는 동안"))
    }

    @Test fun `에코 가드 - 안경 1탭으로 즉시 재개`() {
        val g = EchoGuard()
        g.onPronunciationShown(1_000L, "웨어 이즈 더 게이트 트웰브")
        assertFalse(g.canOpenMic(1_500L))
        g.releaseReadingLock(1_600L)
        assertTrue(g.canOpenMic(1_600L))
        assertFalse(g.isReadingLocked(1_600L))
    }

    @Test fun `에코 가드 - TTS 재생 중 차단 + 종료 후 300ms 쿨다운`() {
        val g = EchoGuard()
        g.onTtsStart(0L)
        assertFalse(g.canOpenMic(100L))
        assertTrue(g.micBlockReason(100L)!!.contains("TTS 재생"))
        g.onTtsEnd(1_000L)
        assertFalse("쿨다운 300ms 동안 닫힘", g.canOpenMic(1_100L))
        assertFalse(g.canOpenMic(1_299L))
        assertTrue(g.canOpenMic(1_300L))
        assertEquals(300L, EchoGuard.COOLDOWN_AFTER_TTS_MS)
    }

    @Test fun `에코 가드 - 통화 중에는 마이크를 열지 않는다`() {
        val g = EchoGuard()
        g.onAudioMode(EchoGuard.MODE_IN_CALL, 0L)
        assertFalse(g.canOpenMic(10_000L))
        assertTrue(g.micBlockReason(10_000L)!!.contains("통화"))
        g.onAudioMode(EchoGuard.MODE_IN_COMMUNICATION, 11_000L)
        assertFalse(g.canOpenMic(20_000L))
        g.onAudioMode(0, 21_000L)
        assertTrue(g.canOpenMic(21_000L))
        assertTrue(EchoGuard.callModeActive(2))
        assertTrue(EchoGuard.callModeActive(3))
        assertFalse(EchoGuard.callModeActive(0))
    }

    @Test fun `에코 가드 - TTS 재생 중에는 1탭으로도 안 열린다`() {
        val g = EchoGuard()
        g.onPronunciationShown(1_000L, "웨어")
        g.onTtsStart(1_200L)
        g.releaseReadingLock(1_300L)
        assertFalse(g.canOpenMic(1_400L))
        assertTrue(g.micBlockReason(1_400L)!!.contains("TTS"))
    }

    @Test fun `부분 자막 필터 - 신뢰도 85 미만·300ms 미만·접두사가 아니면 버린다`() {
        val f = PartialUpdateFilter()
        assertEquals(PartialUpdateFilter.Verdict.REJECT_LOW_CONFIDENCE, f.offer("안녕", 0.6, false, 1_000L).first)
        assertEquals(PartialUpdateFilter.Verdict.ACCEPT, f.offer("안녕하세요", 0.9, false, 1_000L).first)
        assertEquals(PartialUpdateFilter.Verdict.REJECT_TOO_SOON, f.offer("안녕하세요 반갑", 0.9, false, 1_100L).first)
        assertEquals(PartialUpdateFilter.Verdict.REJECT_NOT_PREFIX, f.offer("전혀 다른 말", 0.95, false, 1_500L).first)
        assertEquals(PartialUpdateFilter.Verdict.REJECT_DUPLICATE, f.offer("안녕하세요", 0.9, false, 1_500L).first)
        assertEquals(PartialUpdateFilter.Verdict.ACCEPT, f.offer("안녕하세요 반갑습니다", 0.9, false, 1_400L).first)
    }

    @Test fun `확정 자막은 항상 통과하고 같은 최종문만 중복 버린다`() {
        val f = PartialUpdateFilter()
        f.offer("안녕", 0.9, false, 1_000L)
        val final1 = f.offer("안녕하세요", 0.5, true, 1_100L)
        assertEquals(PartialUpdateFilter.Verdict.ACCEPT, final1.first)
        assertEquals("안녕하세요", final1.second)
        assertEquals(PartialUpdateFilter.Verdict.REJECT_DUPLICATE, f.offer("안녕하세요", 0.5, true, 1_200L).first)
        assertEquals(PartialUpdateFilter.Verdict.REJECT_BLANK, f.offer("  ", 1.0, true, 1_300L).first)
    }

    @Test fun `전송 스로틀 - 300ms 간격 · 중요한 메시지는 예외`() {
        val t = HudSendThrottle()
        assertTrue(t.shouldSend("a", 0L))
        assertFalse(t.shouldSend("b", 100L))
        assertFalse(t.shouldSend("a", 200L))
        assertTrue(t.shouldSend("b", 300L))
        assertTrue(t.shouldSend("final", 310L, important = true))
        assertFalse(t.shouldSend("final", 700L))
    }

    @Test fun `90초 무음이면 자동으로 지운다 (v1_2)`() {
        assertFalse(SilenceClearPolicy.shouldClear(0L, 100_000L))
        assertFalse(SilenceClearPolicy.shouldClear(1_000L, 90_999L))
        assertTrue(SilenceClearPolicy.shouldClear(1_000L, 91_000L))
        assertFalse("번역 대기 중이면 지우지 않는다", SilenceClearPolicy.shouldClear(1_000L, 99_000L, hasPending = true))
    }
}
