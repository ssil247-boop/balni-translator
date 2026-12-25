package com.balni.translator.glasses

import com.balni.translator.shared.hud.EcoModePolicy
import com.balni.translator.shared.hud.HudFrame
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Balni 양방향 통역 v1.5 — 로키드 안경 모듈 테스트.
 * 아바타·말풍선 렌더 배선, 야외 밝기/슬립, 조용한 곳/전화통역 상태 전달, 480×640·320×480 겹침 0px.
 */
class V15GlassesTest {

    private fun src(name: String): String {
        val candidates = listOf(File("src/main/java/com/balni/translator/glasses/$name"), File("glasses/src/main/java/com/balni/translator/glasses/$name"))
        return candidates.first { it.exists() }.readText()
    }

    private fun assertClean(frame: HudFrame, label: String) {
        val findings = HudOverlapChecker.check(frame)
        assertTrue("겹침 ${findings.size}건 $label: $findings", findings.isEmpty())
    }

    /** HudView.buildFrame 과 같은 입력으로 프레임을 만든다(안드로이드 View 없이 순수 JVM 에서 검증) */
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
        avatarBubble = state.avatarBubbleForHud()
    )

    @Test fun `v1_5 HudState - 말풍선 기본 ON · outdoor · quiet 상태 파싱`() {
        val plain = HudState(status = StatusMessage(connected = true))
        assertTrue("기본 말풍선 ON", plain.avatarBubbleForHud())
        assertFalse(plain.outdoorModeForHud())
        assertFalse(plain.quietModeForHud())
        val status = TranslatorCodec.decodeStatus("{\"t\":\"status\",\"text\":\"\",\"conn\":true,\"turn\":\"other\",\"out\":true,\"bub\":true,\"q\":true}")!!
        val st = HudState(status = status)
        assertTrue(st.outdoorModeForHud())
        assertTrue(st.quietModeForHud())
        assertTrue(st.avatarBubbleForHud())
        val old = TranslatorCodec.decodeStatus("{\"t\":\"status\",\"text\":\"\",\"conn\":true,\"turn\":\"other\"}")!!
        assertTrue("구버전 폰도 말풍선 기본 ON", HudState(status = old).avatarBubbleForHud())
        val off = TranslatorCodec.decodeStatus("{\"t\":\"status\",\"text\":\"\",\"conn\":true,\"bub\":false}")!!
        assertFalse(HudState(status = off).avatarBubbleForHud())
        val merged = HudState(status = old).withStatus(off.copy(outdoor = true))
        assertTrue(merged.outdoorModeForHud())
        assertFalse(merged.quietModeForHud())
    }

    @Test fun `v1_5 HudView - 말풍선 둥근 사각형·삼각 꼬리·라인 아바타(머리+어깨) 그리기 배선`() {
        val v = src("HudView.kt")
        assertTrue(v.contains("avatarBubble = state.avatarBubbleForHud()"))
        assertTrue(v.contains("for (b in frame.bubbles)"))
        assertTrue(v.contains("canvas.drawRoundRect(b.x, b.y, b.x + b.w, b.y + b.h, b.corner, b.corner, bubblePaint)"))
        assertTrue(v.contains("tailPath.moveTo"))
        assertTrue(v.contains("canvas.drawPath(tailPath, tailPaint)"))
        assertTrue(v.contains("for (a in frame.avatars)"))
        assertTrue(v.contains("canvas.drawCircle(a.cx, a.cy - a.r * 0.26f, a.r * 0.32f, avatarPaint)"))
        assertTrue(v.contains("canvas.drawArc(avatarRect, 196f, 148f, false, avatarPaint)"))
        assertTrue(v.contains("if (b.tailSide == \"right\")"))
    }

    @Test fun `v1_5 HudActivity - 야외 밝기 1_0 · 슬립 30초 · 기존 eco 0_5_9초 유지 · 조용한 곳·outdoor 터치`() {
        val a = src("HudActivity.kt")
        assertTrue(a.contains("outdoor = state.outdoorModeForHud()"))
        assertTrue(a.contains("EcoModePolicy.BRIGHTNESS_OUTDOOR"))
        assertTrue("기존 밝기 호출 유지", a.contains("EcoModePolicy.screenBrightness(ecoOn = eco, sleeping = sleeping, lowBattery = lowBatteryActive)"))
        assertTrue(a.contains("handler.postDelayed(sleepRunnable, EcoModePolicy.SLEEP_AFTER_OUTDOOR_MS)"))
        assertTrue("기존 슬립 예약 유지", a.contains("handler.postDelayed(sleepRunnable, EcoModePolicy.SLEEP_AFTER_MS)"))
        assertTrue(a.contains("status.outdoor || status.quiet"))
        assertTrue(a.contains("hudView.state.outdoorModeForHud()"))
        assertEquals(30_000L, EcoModePolicy.sleepAfterMs(true))
        assertEquals(9_000L, EcoModePolicy.sleepAfterMs(false))
        assertTrue(EcoModePolicy.canSleep(true, 30_000L, false, false, false, false, false, outdoor = true))
        assertFalse(EcoModePolicy.canSleep(true, 12_000L, false, false, false, false, false, outdoor = true))
    }

    @Test fun `v1_5 안경 말풍선 - 실제 StatusMessage → HudFrame 480x640 · 320x480 겹침 0px`() {
        val status = TranslatorCodec.decodeStatus("{\"t\":\"status\",\"text\":\"\",\"conn\":true,\"turn\":\"me\",\"mic\":\"glasses\",\"battery\":77,\"bub\":true,\"eco\":true}")!!
        val sub = TranslatorCodec.decodeSubtitle("{\"t\":\"subtitle\",\"id\":\"a\",\"mode\":\"pron\",\"main\":\"아이 로스트 마이 패스포트\",\"orig\":\"I lost my passport.\",\"pron\":\"아이 로스트 마이 패스포트\",\"ko\":\"여권을 잃어버렸어요\",\"badge\":\"[KO → EN] 내 말 · 한글 발음\",\"turn\":\"me\",\"lang\":\"영어\"}")!!
        assertEquals("여권을 잃어버렸어요", sub.koSource)
        val state = HudState(status = status, btConnected = true, batteryPercent = 77).withSubtitle(sub)
        val frame = frameOf(state)
        assertClean(frame, "v1.5 glasses mine")
        assertEquals(1, frame.avatars.size)
        assertEquals(1, frame.bubbles.size)
        assertEquals("left", frame.avatars[0].side)
        assertEquals("left", frame.bubbles[0].tailSide)
        assertTrue(frame.texts.any { it.text == "나 · 실시간" })
        assertTrue("v1.6: ① 내 말 한글 원문 태그", frame.texts.any { it.text == "내 말 · KO" })
        assertClean(HudLayoutEngine.scaleFrame(frame, 320, 480), "v1.5 glasses 320x480")

        // 상대 말(오른쪽 말풍선)
        val other = SubtitleMessage(
            mode = HudMode.OTHER_KO, main = "여권을 보여 주시겠어요?", original = "Could you show me your passport?",
            badge = "[EN → KO] 상대 말", turn = "other", langName = "영어"
        )
        val state2 = HudState(status = status.copy(turn = "other", bubble = true), btConnected = true, batteryPercent = 77).withSubtitle(other)
        val f2 = frameOf(state2)
        assertClean(f2, "v1.5 glasses other")
        assertEquals("right", f2.avatars[0].side)
        assertEquals("right", f2.bubbles[0].tailSide)
        assertTrue(f2.texts.any { it.text == "듣는 중" })
        assertTrue(f2.texts.any { it.text.startsWith("상대방 · ") })
        assertTrue(f2.texts.any { it.text.startsWith("원문 · ") })
        assertClean(HudLayoutEngine.scaleFrame(f2, 320, 480), "v1.5 glasses other 320x480")

        // 구버전 폰(말풍선 OFF)은 기존 레이아웃 유지
        val state3 = HudState(status = status.copy(turn = "other", bubble = false), btConnected = true, batteryPercent = 77).withSubtitle(other)
        val f3 = frameOf(state3)
        assertTrue(f3.bubbles.isEmpty() && f3.avatars.isEmpty())
        assertClean(f3, "v1.5 glasses legacy")
        // 야외 프리셋 상태에서도 말풍선 겹침 0
        val state4 = HudState(status = status.copy(outdoor = true, bubble = true, quiet = true), btConnected = true, batteryPercent = 77).withSubtitle(sub)
        assertClean(frameOf(state4), "v1.5 glasses outdoor quiet")
    }
}
