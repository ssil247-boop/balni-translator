package com.balni.translator.shared

import com.balni.translator.shared.hud.HudAlign
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.hud.HudShade
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import com.balni.translator.shared.usage.DailyUsage
import com.balni.translator.shared.usage.UsageTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Balni 양방향 통역 v1.2 공통(shARED) 테스트 —
 * 상단 우측 배터리 %, 추천 답변 3단×2건 레이아웃, 안내(notice) 유지, 하단 상태줄 축약,
 * 프로토콜(autoContinue · earbudTts · battery), 3초 자동 이어듣기 턴 전이, 야간 색 하한, 월간 사용량.
 */
class V12SharedFeatureTest {

    private fun kst(year: Int, month: Int, day: Int, hour: Int, min: Int = 0): Long {
        val c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Seoul"))
        c.set(year, month - 1, day, hour, min, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun assertClean(frame: com.balni.translator.shared.hud.HudFrame, label: String = "") {
        val findings = HudOverlapChecker.check(frame)
        assertTrue("겹침/이탈 ${findings.size}건 $label: $findings", findings.isEmpty())
    }

    @Test fun `상단 우측 배터리 % - 미수신 --% · 20% 이하 강조 · 겹침 0px`() {
        val none = HudLayoutEngine.build(
            SubtitleMessage(main = "안녕하세요"), StatusMessage(connected = true), connected = true, batteryPercent = -1
        )
        assertClean(none, "미수신")
        val dash = none.texts.first { it.text == "--%" }
        assertEquals(HudAlign.RIGHT, dash.align)
        assertEquals(464f, dash.x, 0.01f)
        assertTrue("상단(40px 위)에 있어야 한다", dash.top < 40f)
        assertEquals(0, none.boxes.count { it.y < 100f })

        val low = HudLayoutEngine.build(
            SubtitleMessage(main = "안녕하세요"), StatusMessage(connected = true, batteryPercent = 12), connected = true, batteryPercent = 12
        )
        assertClean(low, "저전력")
        val lt = low.texts.first { it.text == "12%" }
        assertTrue(lt.bold)
        assertEquals(HudShade.BRIGHT, lt.shade)
        // 16px급 아이콘 상자 3개(테두리·꼬리·채움)
        assertEquals(3, low.boxes.count { it.y < 100f })

        val hi = HudLayoutEngine.build(
            SubtitleMessage(main = "안녕하세요"), StatusMessage(connected = true, batteryPercent = 80), connected = true, batteryPercent = 80
        )
        assertFalse(hi.texts.first { it.text == "80%" }.bold)

        for (b in listOf(-1, 0, 5, 20, 21, 100)) {
            val f = HudLayoutEngine.build(
                SubtitleMessage(main = "긴 문장입니다. ".repeat(6), original = "long original", badge = "[EN → KO] 상대 말", strip = "₩12,000"),
                StatusMessage(connected = true, batteryPercent = b, micOn = true, turn = "other"),
                connected = true, batteryPercent = b
            )
            assertClean(f, "bat=$b")
        }
    }

    @Test fun `추천 답변 v1_2 - 3단 2건 · 구분선 1개 · 선택 ▶ · 겹침 0px`() {
        val replies = listOf(
            ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
            ReplyOption("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요")
        )
        val sub = SubtitleMessage(
            main = "예약하셨나요?", original = "Do you have a reservation?",
            badge = "[EN → KO] 상대 말", strip = "19:00", turn = "other"
        )
        for (sel in listOf(0, 1)) {
            for (night in listOf(false, true)) {
                val f = HudLayoutEngine.build(
                    sub, StatusMessage(connected = true, batteryPercent = 80, micOn = true, turn = "other"),
                    connected = true, batteryPercent = 80, replies = replies, replySelected = sel, nightMode = night
                )
                assertClean(f, "sel=$sel night=$night")
                assertTrue(f.texts.any { it.text == "[추천 답변] ${sel + 1}/2 ↑ 질문 보기" })
                val selectedRow = f.texts.first { it.text.startsWith("▶ ${sel + 1}.") }
                assertTrue(selectedRow.bold)
                // 구분선 1개 (답장 블록 안)
                assertEquals(1, f.rules.count { it.y1 in 200f..430f })
                // 3단: 외국어 원문 → 한글 발음 → 해석
                assertTrue(f.texts.any { it.text.contains("Yes, I have a reservation.") })
                assertTrue(f.texts.any { it.text.contains("예스, 아이 해브") })
                assertTrue(f.texts.any { it.text.contains("노, 아일") })
                assertTrue(f.texts.any { it.text.contains("→ 예약했습니다") })
                assertTrue(f.texts.any { it.text.contains("→ 아니요, 기다릴게요") })
                // 선택되지 않은 항목에는 ▶ 가 없고 한 단계 어두운 색
                val otherIdx = if (sel == 0) 2 else 1
                val otherRow = f.texts.first { it.text.startsWith("$otherIdx.") }
                assertFalse(otherRow.bold)
            }
        }
    }

    @Test fun `실명은 이름 자리표시로 가린다`() {
        assertEquals("안녕하세요 [이름], 만나서 반가워요", HudLayoutEngine.maskName("안녕하세요 김 사장님, 만나서 반가워요", "김 사장님"))
        assertEquals("그대로", HudLayoutEngine.maskName("그대로", "A"))
    }

    @Test fun `안내(notice)는 자막 중에도 답장 블록 위에 표시되고 겹침 0px`() {
        val f = HudLayoutEngine.build(
            SubtitleMessage(main = "오프라인 번역입니다", badge = "[EN → KO] 상대 말"),
            StatusMessage(connected = true, batteryPercent = 60, micOn = true, turn = "other"),
            notice = "인터넷이 없어요 — 폰 안 번역으로 계속해요",
            connected = true, batteryPercent = 60
        )
        assertTrue(f.texts.any { it.text.contains("인터넷이 없어요") })
        assertClean(f, "자막+안내")

        val f2 = HudLayoutEngine.build(
            SubtitleMessage(main = "예약하셨나요?"),
            replies = listOf(ReplyOption("Yes", "예스", "예"), ReplyOption("No", "노", "아니요")),
            notice = "오프라인 번역", batteryPercent = 50, connected = true
        )
        assertTrue(f2.texts.any { it.text.contains("오프라인 번역") })
        assertClean(f2, "답장+안내")
    }

    @Test fun `하단 상태줄 v1_2 - 3초 이어듣기 대기 · 이어폰 TTS · 배터리는 상단`() {
        val line = HudLayoutEngine.bottomStatusLine(
            StatusMessage(connected = true, batteryPercent = 80, micOn = true, turn = "other", autoContinue = true, earbudTts = true),
            connected = true, micLabel = "폰"
        )
        assertTrue(line.contains("● 연결"))
        assertTrue(line.contains("3초 이어듣기 대기"))
        assertTrue(line.contains("이어폰 TTS"))
        assertFalse(line.contains("배터리"))

        val frame = HudLayoutEngine.build(
            SubtitleMessage(main = "네, 알겠습니다"), StatusMessage(connected = true, batteryPercent = 70, micOn = true, turn = "other", autoContinue = true, earbudTts = true),
            connected = true, batteryPercent = 70
        )
        assertClean(frame, "상태줄")
        assertTrue(frame.texts.any { it.text.contains("3초 이어듣기 대기") && it.text.contains("이어폰 TTS") })
    }

    @Test fun `프로토콜 v1_2 - status ac et 왕복 · battery 메시지 · 이전 버전 호환`() {
        val s = StatusMessage(
            text = "t", connected = true, batteryPercent = 64, micOn = true, turn = "me",
            locked = false, night = true, autoContinue = true, earbudTts = true
        )
        val d = TranslatorCodec.decodeStatus(TranslatorCodec.encodeStatus(s))!!
        assertTrue(d.autoContinue)
        assertTrue(d.earbudTts)
        assertEquals(64, d.batteryPercent)
        assertTrue(d.night)

        val b = TranslatorCodec.encodeBattery(37)
        assertEquals(Protocol.MessageType.BATTERY, TranslatorCodec.typeOf(b))
        assertEquals(37, TranslatorCodec.decodeBattery(b))
        assertNull(TranslatorCodec.decodeBattery("{\"t\":\"battery\",\"bat\":200}"))
        assertTrue(b.contains("\"bat\":37"))

        val old = TranslatorCodec.decodeStatus("{\"t\":\"status\",\"text\":\"\",\"conn\":true,\"bat\":50}")
        assertFalse(old!!.autoContinue)
        assertFalse(old.earbudTts)
        assertEquals(50, old.batteryPercent)
    }

    @Test fun `3초 자동 이어듣기 - AUTO_CONTINUE_TIMEOUT · 이어 말이 오면 그대로 번역`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START); m.handle(TurnEvent.VAD_END); m.handle(TurnEvent.RESULT_OTHER)
        m.handle(TurnEvent.LONG_PRESS_OTHER) // 3초 대기 진입(상대 말 듣기 유지)
        m.armAutoContinue()
        assertEquals(TurnState.LISTEN_OTHER, m.state)
        assertTrue(m.micShouldBeOpen())
        // 이어 말이 없으면 3초 뒤 내 차례
        assertEquals(TurnState.LISTEN_ME, m.handle(TurnEvent.AUTO_CONTINUE_TIMEOUT).state)

        // 이어 말이 들어오면 듣던 상태에서 그대로 번역
        val m2 = TurnStateMachine()
        m2.handle(TurnEvent.START); m2.handle(TurnEvent.VAD_END); m2.handle(TurnEvent.RESULT_OTHER); m2.handle(TurnEvent.LONG_PRESS_OTHER)
        m2.armAutoContinue()
        assertEquals(TurnState.TRANSLATING, m2.handle(TurnEvent.VAD_END).state)

        // 다른 상태에서는 타임아웃이 아무 일도 안 한다
        val m3 = TurnStateMachine(); m3.handle(TurnEvent.START)
        assertEquals(TurnState.LISTEN_OTHER, m3.handle(TurnEvent.AUTO_CONTINUE_TIMEOUT).state)
    }

    @Test fun `야간 색 하한 - DIM #00A344 (3_83대1 폐기)`() {
        assertEquals(0xFF00A344.toInt(), HudShade.DIM.argb)
        assertEquals(0xFF00FF66.toInt(), HudShade.BRIGHT.argb)
        assertEquals(0xFF00CC52.toInt(), HudShade.NORMAL.argb)
        // 야간 모드는 한 단계씩 낮춘다
        assertEquals(HudShade.NORMAL, HudShade.BRIGHT.night())
        assertEquals(HudShade.DIM, HudShade.NORMAL.night())
        assertEquals(HudShade.DIM, HudShade.DIM.night())
    }

    @Test fun `월간 사용량 누적 - 날짜가 바뀌어도 달 유지 · 다음 달 초기화`() {
        val t = UsageTracker(
            DailyUsage(dayKey = "2026-12-20", monthKey = "2026-12", monthRequests = 10, monthInputTokens = 1000, monthOutputTokens = 100)
        )
        val now = kst(2026, 12, 21, 12)
        t.record(now, "gemini-3.5-flash-lite", 100, 50)
        val u = t.current(now)
        assertEquals(1, u.requests)
        assertEquals(11, u.monthRequests)
        assertEquals(1100L, u.monthInputTokens)
        assertEquals(150L, u.monthOutputTokens)
        val report = t.usageReportText(now, "gemini-3.5-flash-lite")
        assertTrue(report.contains("이번 달 호출 11회"))
        assertTrue(report.contains("입력 1100 토큰"))
        assertTrue(report.contains("추정치"))
        assertTrue(report.contains("오늘 1번 / 무료 한도 500번"))

        val next = kst(2027, 1, 2, 12)
        t.record(next, "gemini-3.5-flash-lite", 100, 50)
        assertEquals(1, t.current(next).monthRequests)
        assertEquals(1, t.current(next).requests)
        assertTrue(t.usageReportText(next, "gemini-3.5-flash-lite").contains("이번 달 호출 1회"))
    }
}
