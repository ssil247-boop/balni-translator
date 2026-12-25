package com.balni.translator.glasses

import com.balni.translator.shared.hud.HudFrame
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.ReplyMessage
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TapMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Balni 양방향 통역 v1.6 — 로키드 안경 모듈 테스트.
 * 스피커 버튼(KIND_SPEAK) · 안경테 원터치 즉시 화자 전환 · 10→0 카운트 · 내 말 3단 말풍선 겹침 0px.
 */
class V16GlassesTest {

    private fun src(name: String): String {
        val candidates = listOf(File("src/main/java/com/balni/translator/glasses/$name"), File("glasses/src/main/java/com/balni/translator/glasses/$name"))
        return candidates.first { it.exists() }.readText()
    }

    private fun assertClean(frame: HudFrame, label: String) {
        val findings = HudOverlapChecker.check(frame)
        assertTrue("겹침 ${findings.size}건 $label: $findings", findings.isEmpty())
    }

    private fun frameOf(state: HudState): HudFrame = HudLayoutEngine.build(
        subtitle = state.subtitle,
        status = state.effectiveStatus(),
        notice = state.noticeForHud(),
        connected = state.btConnected,
        batteryPercent = state.batteryPercent,
        micLabel = state.subtitle?.mic ?: "폰",
        stripText = state.stripForHud(),
        closingMessage = state.closingMessage,
        replies = state.replyOptions(),
        replySelected = state.replySelected,
        replyPicked = state.replyPicked(),
        nightMode = state.nightModeForHud(),
        toneLabel = state.status?.tone.orEmpty(),
        autoContinue = state.status?.autoContinue == true,
        earbudTts = state.status?.earbudTts == true,
        ecoMode = state.ecoModeForHud(),
        avatarBubble = state.avatarBubbleForHud(),
        countdownSec = state.countdownForHud()
    )

    @Test fun `v1_6 HudState - countdown(count 10→0) · 답장 스피커 가능 상태`() {
        val st = TranslatorCodec.decodeStatus("{\"t\":\"status\",\"text\":\"\",\"conn\":true,\"turn\":\"me\",\"n\":7}")!!
        val state = HudState(status = st, btConnected = true)
        assertEquals(7, state.countdownForHud())
        assertEquals(0, HudState(status = StatusMessage(connected = true)).countdownForHud())
        // 10 초과는 10으로 고정
        assertEquals(10, HudState(status = StatusMessage(count = 99)).countdownForHud())

        val rec = ReplyOption("Yes, here it is.", "예스, 히어 잇 이즈", "네, 여기 있어요")
        val withReply = state.withReply(ReplyMessage("r", listOf(rec), selected = 0, turn = "me"))
        assertTrue(withReply.canSpeakReply())
        assertFalse(HudState(status = st).canSpeakReply())
        assertFalse("이미 선택(picked)되면 스피커 버튼 대상 아님", state.withReply(ReplyMessage("r", listOf(rec), selected = 0, picked = 0)).canSpeakReply())
    }

    @Test fun `v1_6 HudView - 좌표 1탭 · 스피커 버튼 히트 테스트 · 카운트와 버튼 그리기 배선`() {
        val v = src("HudView.kt")
        assertTrue(v.contains("var onSingleTap: ((Float, Float) -> Unit)?"))
        assertTrue(v.contains("onSingleTap?.invoke(e.x, e.y)"))
        assertTrue(v.contains("fun hitTestSpeaker(viewX: Float, viewY: Float, margin: Float = 8f): Int"))
        assertTrue(v.contains("if (b.contains(fx, fy, margin)) return b.index"))
        assertTrue(v.contains("countdownSec = state.countdownForHud()"))
        assertTrue(v.contains("for (btn in frame.buttons)"))
        assertTrue(v.contains("canvas.drawArc(avatarRect, -55f, 110f, false, bubblePaint)"))
    }

    @Test fun `v1_6 HudActivity - 답장 대기 1탭 = 즉시 화자 전환 · 스피커 버튼 = KIND_SPEAK · 길게 = 직접 말하기 유지`() {
        val a = src("HudActivity.kt")
        assertTrue(a.contains("val speakerIdx = hudView.hitTestSpeaker(tapX, tapY)"))
        assertTrue(a.contains("btClient.sendTap(TapMessage.KIND_SPEAK, speakerIdx)"))
        assertTrue(a.contains("btClient.sendTap(TapMessage.KIND_TOGGLE)"))
        assertTrue(a.contains("btClient.sendTap(TapMessage.KIND_NEXT)"))
        assertTrue(a.contains("btClient.sendTap(TapMessage.KIND_RESUME)"))
        assertTrue("답장 표시 중 길게 = 직접 말하기 유지", a.contains("btClient.sendTap(TapMessage.KIND_ME)"))
        assertFalse("v1.6: 답장 1탭 선택 순환(KIND_PICK 전송) 제거", a.contains("btClient.sendTap(TapMessage.KIND_PICK"))
        // 순서: 스피커 → 다음 페이지 → 잠금 재개 → 화자 전환
        val speak = a.indexOf("TapMessage.KIND_SPEAK")
        val next = a.indexOf("TapMessage.KIND_NEXT")
        val resume = a.indexOf("TapMessage.KIND_RESUME")
        val toggle = a.indexOf("TapMessage.KIND_TOGGLE")
        assertTrue("스피커가 가장 먼저", speak in 0 until next)
        assertTrue("2페이지 next → 잠금 재개 → 화자 전환 순서", next < resume && resume < toggle)
        assertTrue(a.contains("withReplySelected(message?.selected?.coerceAtLeast(0) ?: 0)"))
        assertTrue(TapMessage.KIND_SPEAK == "speak")
    }

    @Test fun `v1_6 안경 프레임 - 답장 3항 스피커 버튼 + 10→0 카운트 + 내 말 3단 말풍선 480x640·320x480 겹침 0px`() {
        val status = TranslatorCodec.decodeStatus("{\"t\":\"status\",\"text\":\"\",\"conn\":true,\"turn\":\"me\",\"bat\":66,\"bub\":true,\"n\":10}")!!
        val other = TranslatorCodec.decodeSubtitle(
            "{\"t\":\"subtitle\",\"id\":\"o\",\"mode\":\"ko\",\"main\":\"여권을 보여 주시겠어요?\",\"orig\":\"Could you show me your passport?\",\"badge\":\"[EN → KO] 상대 말\",\"turn\":\"other\",\"lang\":\"영어\"}"
        )!!
        val rec1 = ReplyOption("Yes, here it is.", "예스, 히어 잇 이즈", "네, 여기 있어요")
        val rec2 = ReplyOption("No, I don't have it.", "노, 아이 돈트 해브 잇", "아니요, 없어요")
        val custom = ReplyOption("Could I get a table by the window?", "쿠드 아이 겟 어 테이블 바이 더 윈도우", "창가 자리로 주실 수 있나요?", ReplyOption.KIND_CUSTOM)
        val state = HudState(
            status = status, btConnected = true, batteryPercent = 66,
            subtitle = other,
            replyMessage = ReplyMessage("r", listOf(rec1, rec2, custom), selected = 0, turn = "me", sentAtMillis = 1L)
        )
        val frame = frameOf(state)
        assertClean(frame, "v1.6 glasses reply+countdown")
        assertEquals(3, frame.buttons.size)
        assertEquals(10, HudState(status = status).countdownForHud())
        assertEquals(66, state.batteryPercent)
        // status count 10 → countdown text
        val s10 = frameOf(state.copy(status = status.copy(count = 10)))
        assertTrue(s10.texts.any { it.text == "남은 10초" })
        assertClean(s10, "v1.6 glasses countdown 10")
        assertClean(HudLayoutEngine.scaleFrame(s10, 320, 480), "v1.6 glasses countdown 10 320x480")
        val s1 = frameOf(state.copy(status = status.copy(count = 1)))
        assertTrue(s1.texts.any { it.text == "남은 1초" })
        assertClean(s1, "v1.6 glasses countdown 1")

        // 내 말: ① 한글 원문 → ② 외국어 원문 → ③ 한글 발음
        val mine = TranslatorCodec.decodeSubtitle(
            "{\"t\":\"subtitle\",\"id\":\"m\",\"mode\":\"pron\",\"main\":\"아리가토 고자이마스\",\"orig\":\"ありがとうございます\",\"pron\":\"아리가토 고자이마스\",\"ko\":\"감사합니다\",\"badge\":\"[KO → JA] 내 말 · 한글 발음\",\"turn\":\"me\",\"lang\":\"일본어\"}"
        )!!
        val mstate = HudState(status = status.copy(count = 0), btConnected = true, batteryPercent = 66).withSubtitle(mine)
        val mframe = frameOf(mstate)
        assertClean(mframe, "v1.6 glasses mine 3-step")
        assertEquals(1, mframe.avatars.size)
        val t = mframe.texts
        val iKo = t.indexOfFirst { it.text == "감사합니다" }
        val iOrig = t.indexOfFirst { it.text == "ありがとうございます" }
        val iPron = t.indexOfFirst { it.text == "아리가토 고자이마스" }
        assertTrue(iKo >= 0 && iOrig > iKo && iPron > iOrig)
        assertTrue(t.any { it.text == "내 말 · KO" && it.text != null })
        assertClean(HudLayoutEngine.scaleFrame(mframe, 320, 480), "v1.6 glasses mine 3-step 320x480")
        // 버튼 없는 화면에는 buttons 0
        assertTrue(mframe.buttons.isEmpty())
    }
}
