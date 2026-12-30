package com.balni.translator.glasses

import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.HudMode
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
 * v1.7.3 (`versionCode 11`) 안경 계약 — `v1.7.3-HUD-FORCE-PURE-BLACK-01`:
 * v1.7 에서 바꾼 투명 바탕을 원복해 순수 검정 `#000000`(0xFF000000)을 강제한다.
 */
class V173GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `v1_7_3 P0 HudView - onDraw 첫 그리기 문장이 drawColor(Color_BLACK) · 뷰 바탕 Color_BLACK`() {
        // v1.8 #16: Balni 내비와 1:1 통일 — bgPaint FILL #000000 drawRect / setBackgroundColor 없음
        val src = glassesSrc("HudView.kt")
        val drawIdx = src.indexOf("canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)")
        val frameIdx = src.indexOf("val frame = buildFrame(width, height)", drawIdx)
        val saveIdx = src.indexOf("canvas.save()", drawIdx)
        assertTrue("v1.8: bgPaint drawRect 존재", drawIdx > 0)
        assertTrue("drawRect 가 buildFrame 보다 먼저", frameIdx > drawIdx)
        assertTrue("drawRect 가 canvas.save 보다 먼저", saveIdx > drawIdx)
        assertTrue("bgPaint FILL Color.BLACK", src.contains("private val bgPaint = Paint().apply {") && src.contains("color = Color.BLACK"))
        assertFalse("투명 뷰 바탕 제거", src.contains("setBackgroundColor(Color.TRANSPARENT)"))
    }

    @Test fun `v1_7_3 P0 테마·레이아웃 - 리터럴 #000000 · 반투명 창 아님 · 투명 제거`() {
        val theme = projectFile("glasses", "src/main/res/values/themes.xml").readText()
        assertTrue(theme.contains("<item name=\"android:windowBackground\">#000000</item>"))
        assertTrue(theme.contains("<item name=\"android:colorBackground\">#000000</item>"))
        // v1.8 #16: 내비 Theme.RokidGlasses 와 1:1 — windowIsTranslucent/statusBarColor/navigationBarColor 항목 없음
        assertFalse("v1.8 내비 동일: windowIsTranslucent 항목 없음", theme.contains("android:windowIsTranslucent"))
        assertFalse("v1.8 내비 동일: statusBarColor 항목 없음", theme.contains("android:statusBarColor"))
        assertFalse("v1.8 내비 동일: navigationBarColor 항목 없음", theme.contains("android:navigationBarColor"))
        assertTrue(theme.contains("<item name=\"android:windowContentOverlay\">@null</item>"))
        assertFalse("리소스 참조 @android:color/black 대신 리터럴 #000000", theme.contains("@android:color/black"))

        val layout = projectFile("glasses", "src/main/res/layout/activity_hud.xml").readText()
        assertTrue("activity_hud 루트 #000000", layout.contains("android:background=\"#000000\""))
        assertFalse("activity_hud 투명 제거", layout.contains("@android:color/transparent"))
    }

    @Test fun `v1_7_3 P0 HUD 렌더 프레임 - 순수 검정 바탕 + 말풍선·답장 3칸 겹침 0건`() {
        val state = HudState(
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "other"),
            btConnected = true,
            batteryPercent = 66
        ).withSubtitle(
            SubtitleMessage(
                mode = HudMode.OTHER_KO,
                main = "예약하셨나요? 창가 자리로 부탁드려요",
                original = "Do you have a reservation?",
                badge = "[EN → KO] 상대 말",
                strip = "19:00 · 2명",
                turn = "other",
                langName = "영어"
            )
        ).withReply(
            ReplyMessage(
                "reply-v173",
                listOf(
                    ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
                    ReplyOption("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요")
                )
            )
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
            nightMode = state.nightModeForHud(),
            ecoMode = state.ecoModeForHud(),
            avatarBubble = state.avatarBubbleForHud(),
            countdownSec = state.countdownForHud()
        )
        assertEquals("프레임 바탕 0xFF000000", 0xFF000000.toInt(), frame.background)
        assertTrue("채움 박스 0", frame.boxes.none { it.filled })
        assertTrue("겹침 0건: ${HudOverlapChecker.check(frame)}", HudOverlapChecker.check(frame).isEmpty())
    }

    @Test fun `v1_7_3 R8 리소스 축소 설정 유지 - 안경 HudActivity·HudView keep 규칙`() {
        val gradle = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 17"))
        assertTrue(gradle.contains("versionName = \"1.8.4\""))
        assertTrue(gradle.contains("isMinifyEnabled = false"))
        assertTrue(gradle.contains("isShrinkResources = false"))
        val rules = projectFile("glasses", "proguard-rules.pro").readText()
        assertTrue(rules.contains("-keep class com.balni.translator.glasses.HudActivity"))
        assertTrue(rules.contains("-keep class com.balni.translator.glasses.HudView"))
    }
}
