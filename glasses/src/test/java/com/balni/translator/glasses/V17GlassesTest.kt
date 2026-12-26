package com.balni.translator.glasses

import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.ReplyMessage
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.7 (`versionCode 8`) 안경 계약 — 바탕 채움 제거(완전 투명) · 답장 대기 페이지 넘김 유지 */
class V17GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `v1_7 HudView - 화면 전체 바탕 채움 제거 · 뷰 바탕 투명 · 채움 박스 없음`() {
        val src = glassesSrc("HudView.kt")
        assertTrue("뷰 바탕 투명", src.contains("setBackgroundColor(Color.TRANSPARENT)"))
        assertTrue("전체 화면 바탕 사각형을 그리지 않는다", !src.contains("canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)"))
        assertTrue("bgPaint 제거", !src.contains("private val bgPaint"))

        val state = HudState(status = StatusMessage(connected = true, batteryPercent = 72, turn = "other"), btConnected = true, batteryPercent = 66)
            .withSubtitle(
                SubtitleMessage(
                    mode = HudMode.OTHER_KO, main = "예약하셨나요? 창가 자리로 부탁드려요", original = "Do you have a reservation?",
                    badge = "[EN → KO] 상대 말", strip = "19:00 · 2명", turn = "other", langName = "영어"
                )
            )
        val frame = HudLayoutEngine.build(
            subtitle = state.subtitle, status = state.effectiveStatus(), notice = state.noticeForHud(),
            connected = state.btConnected, batteryPercent = state.batteryPercent, micLabel = "폰",
            stripText = state.stripForHud(), replies = state.replyOptions(), replySelected = state.replySelected,
            replyPicked = state.replyPicked(), nightMode = state.nightModeForHud(), ecoMode = state.ecoModeForHud(),
            avatarBubble = state.avatarBubbleForHud(), countdownSec = state.countdownForHud()
        )
        assertEquals("v1.7: HUD 바탕 완전 투명", 0, frame.background)
        assertTrue("v1.7: 채움 박스 0", frame.boxes.none { it.filled })
        assertTrue("겹침 0: ${HudOverlapChecker.check(frame)}", HudOverlapChecker.check(frame).isEmpty())
    }

    @Test fun `v1_7 테마·레이아웃 - 창 바탕 #000000(안경 투명) · AppCompat 회색 바탕 제거 · 레이아웃 투명`() {
        val theme = projectFile("glasses", "src/main/res/values/themes.xml").readText()
        assertTrue(theme.contains("android:colorBackground"))
        assertTrue(theme.contains("android:windowContentOverlay"))
        assertTrue(theme.contains("@android:color/black"))
        val layout = projectFile("glasses", "src/main/res/layout/activity_hud.xml").readText()
        assertTrue(layout.contains("@android:color/transparent"))
    }

    @Test fun `v1_7 답장 대기 페이지 넘김 - 같은 턴 page 2 자막은 답장 제안 3개를 유지한다`() {
        val rec1 = ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다")
        val rec2 = ReplyOption("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요")
        val custom = ReplyOption("창가 자리로 주세요", "창가 자리로 주세요", "창가 자리로 주세요", ReplyOption.KIND_CUSTOM)
        val reply = ReplyMessage("reply-req-1", listOf(rec1, rec2, custom), selected = 0, turn = "me")
        val state = HudState(btConnected = true).withSubtitle(
            SubtitleMessage(id = "req-1-p1", main = "예약하셨나요?", page = 1, pages = 2)
        ).withReply(reply)
        assertEquals(3, state.replyOptions().size)

        // 같은 턴의 다음 페이지 → 답장 제안 유지
        val page2 = state.withSubtitle(SubtitleMessage(id = "req-1-p2", main = "창가 자리를 원하시면 말씀해 주세요", page = 2, pages = 2))
        assertNotNull("v1.7: page 2 에서도 답장 제안 유지", page2.replyMessage)
        assertEquals(3, page2.replyOptions().size)
        assertTrue(page2.replyMessage!!.options.last().isCustom)

        // 새 턴 자막 → 이전 답장 제안은 지운다
        val newTurn = page2.withSubtitle(SubtitleMessage(id = "req-2-p1", main = "감사합니다", page = 1, pages = 1))
        assertNull("새 턴이면 답장 지움", newTurn.replyMessage)
    }

    @Test fun `v1_7 HudActivity - 새 자막이 와도 page 2 는 withReply(null) 로 지우지 않는다`() {
        val src = glassesSrc("HudActivity.kt")
        assertTrue(src.contains("hudView.state = hudView.state.withSubtitle(message)"))
        assertTrue("withReply(null) 로 페이지 넘김 답장을 지우지 않는다", !src.contains("withSubtitle(message).withReply(null)"))
    }
}
