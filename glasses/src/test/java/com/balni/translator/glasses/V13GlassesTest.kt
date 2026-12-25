package com.balni.translator.glasses

import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.ReplyMessage
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 안경 앱 v1.3 — ③ 탄력 레이아웃 · ④ 안경 1탭 나↔상대 전환 · 길게 = 직접 말하기 ·
 * ⑤ [직접 말하기] · ⑧ 글자 크기 3단계 · 중복 invalidate 정리.
 */
class V13GlassesTest {

    private fun glassesSrc(name: String): String {
        val candidates = listOf(
            File("../glasses/src/main/java/com/balni/translator/glasses/$name"),
            File("glasses/src/main/java/com/balni/translator/glasses/$name"),
            File("src/main/java/com/balni/translator/glasses/$name")
        )
        return candidates.first { it.exists() }.readText()
    }

    private val rec1 = ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다")
    private val rec2 = ReplyOption("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요")
    private val custom = ReplyOption("Could I get a table by the window?", "쿠드 아이 겟 어 테이블 바이 더 윈도우", "창가 자리로 주실 수 있나요?", ReplyOption.KIND_CUSTOM)

    @Test fun `HudState - 3칸 답장 · picked · custom 헬퍼`() {
        val state = HudState(
            btConnected = true,
            subtitle = SubtitleMessage(main = "예약하셨나요?", badge = "[EN → KO] 상대 말", turn = "other"),
            status = StatusMessage(connected = true, batteryPercent = 80, micOn = true, turn = "me"),
            replyMessage = ReplyMessage("r", listOf(rec1, rec2, custom), selected = 2, turn = "me", sentAtMillis = 1L, picked = 2)
        )
        assertEquals(3, state.replyOptions().size)
        assertEquals(2, state.replyPicked())
        assertTrue(state.hasCustomReply())
        assertEquals(3, state.replyCount())
        // picked 메시지가 오면 그 항목이 강조 대상
        val pickedState = state.withReply(state.replyMessage!!.copy(picked = 1, selected = 1))
        assertEquals(1, pickedState.replyPicked())
        assertEquals(1, pickedState.replySelected)
        // 구버전(2칸, picked 없음)
        val old = HudState(replyMessage = ReplyMessage("r", listOf(rec1, rec2), selected = 0, turn = "me"))
        assertEquals(2, old.replyOptions().size)
        assertEquals(-1, old.replyPicked())
        assertFalse(old.hasCustomReply())
        // 빈 옵션이 오면 답장 블록 제거
        assertEquals(null, state.withReply(ReplyMessage("r", emptyList())).replyMessage)
    }

    @Test fun `HudState 프레임 - 3칸 + picked + 글자 크기 3단계 모두 겹침 0px`() {
        for (font in listOf("auto", "small", "medium", "large")) {
            for (picked in listOf(-1, 0, 2)) {
                val state = HudState(
                    btConnected = true,
                    subtitle = SubtitleMessage(
                        main = "예약하셨나요? 창가 자리로 부탁드려요", badge = "[EN → KO] 상대 말", strip = "19:00 · 2명",
                        turn = "other", mic = "폰", fontSize = font, maxLines = 3
                    ),
                    status = StatusMessage(connected = true, batteryPercent = 55, micOn = true, turn = "me"),
                    replyMessage = ReplyMessage("r", listOf(rec1, rec2, custom), selected = 2, turn = "me", sentAtMillis = 1L, picked = picked),
                    batteryPercent = 55
                )
                val frame = HudLayoutEngine.build(
                    subtitle = state.subtitle,
                    status = state.effectiveStatus(),
                    notice = state.noticeForHud(),
                    connected = state.btConnected,
                    batteryPercent = state.batteryPercent,
                    micLabel = "폰",
                    stripText = state.stripForHud(),
                    replies = state.replyOptions(),
                    replySelected = state.replySelected,
                    replyPicked = state.replyPicked(),
                    nightMode = state.nightModeForHud()
                )
                val findings = HudOverlapChecker.check(frame)
                assertTrue("font=$font picked=$picked 겹침 ${findings.size}건: $findings", findings.isEmpty())
                if (picked == 2) assertTrue(frame.texts.any { it.text.contains("[직접 말하기] ✓ 완료") })
                assertTrue(frame.texts.any { it.text == "55%" })
            }
        }
    }

    @Test fun `HudActivity - v1_3 1탭 전환 · 답장 표시 중 길게 = 직접 말하기 · 답장 선택 순환`() {
        val src = glassesSrc("HudActivity.kt")
        // v1.6: 답장 표시 중 1탭 = 화자 즉시 전환(스피커 버튼은 KIND_SPEAK) · 다음 페이지 → 잠금 재개 → 1탭 나↔상대 전환
        assertTrue(src.contains("btClient.sendTap(TapMessage.KIND_SPEAK, speakerIdx)"))
        assertTrue(src.contains("hudView.hitTestSpeaker(tapX, tapY)"))
        assertTrue(src.contains("btClient.sendTap(TapMessage.KIND_NEXT)"))
        assertTrue(src.contains("btClient.sendTap(TapMessage.KIND_RESUME)"))
        assertTrue(src.contains("btClient.sendTap(TapMessage.KIND_TOGGLE)"))
        // 답장 표시 중 길게 누르면 내 턴 직접 말하기
        assertTrue(src.contains("btClient.sendTap(TapMessage.KIND_ME)"))
        assertTrue(src.contains("state.replyPicked() < 0"))
        // 길게 두 번 = 터치 잠금 유지 · 두 번 탭 = 종료 유지
        assertTrue(src.contains("hudView.state.withTouchLocked(locked)"))
        assertTrue(src.contains("hudView.onDoubleTap = { requestExit() }"))
        // 구버전 KIND_CONFIRM 은 쓰지 않고(1탭 전환 때 폰이 스트립 확인까지 처리), 원문 로그 금지 유지
        assertFalse(src.contains("message.main.take"))
        assertTrue(src.contains("message.main.length"))
    }

    @Test fun `HudView - v1_3 같은 상태면 다시 그리지 않는다(중복 invalidate 정리) · replyPicked 전달`() {
        val src = glassesSrc("HudView.kt")
        assertTrue(src.contains("if (field == value) return"))
        assertTrue(src.contains("replyPicked = state.replyPicked()"))
        assertTrue(src.contains("replies = state.replyOptions()"))
    }

    @Test fun `HudActivity - 리스너·오디오 안전 해제 점검`() {
        val src = glassesSrc("HudActivity.kt")
        assertTrue("브로드캐스트 수신 해제", src.contains("unregisterReceiver(doubleBackReceiver)"))
        assertTrue(src.contains("unregisterReceiver(batteryReceiver)"))
        assertTrue("핸들러 콜백 제거", src.contains("handler.removeCallbacksAndMessages(null)"))
        assertTrue("마이크 반납", src.contains("micRecorder.stop()"))
        assertTrue("블루투스 종료", src.contains("btClient.stop()"))
        assertTrue("onStop 지연 종료 취소(onStart)", src.contains("exitRunnable?.let { handler.removeCallbacks(it) }"))
    }
}
