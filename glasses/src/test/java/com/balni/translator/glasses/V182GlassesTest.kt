package com.balni.translator.glasses

import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.v174.SubtitleWaitingPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.2 (`versionCode 15`) 안경 계약 —
 *  · `v1.8.2-GLASSES-BG-HARD-BLACK-01`: `HudView.bgPaint` 순검정(alpha=255) 강제(SRC·비안티앨리어스·비디더)
 *    · `window.setFormat(PixelFormat.OPAQUE)` 로 불투명 표면 고정 · 내비와 같은 wake 플래그
 *  · 대기 화면 `v1.8.3 · b16` · 모든 글자·박스·선이 불투명(alpha=255) · 채움 박스 0건 · 겹침 0건
 */
class V182GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `v1_8_2 ① HudView 바탕 - 순검정 paint 강제(SRC_비안티앨리어스_비디더) · super onDraw 먼저 유지`() {
        val hv = glassesSrc("HudView.kt")
        val bg = hv.substringAfter("private val bgPaint = Paint().apply {").substringBefore("}")
        assertTrue(bg.contains("color = Color.BLACK"))
        assertTrue(bg.contains("style = Paint.Style.FILL"))
        assertTrue("비안티앨리어스", bg.contains("isAntiAlias = false"))
        assertTrue("비디더", bg.contains("isDither = false"))
        assertTrue("PorterDuff SRC 로 alpha 까지 덮는다", bg.contains("xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)"))
        assertTrue(hv.contains("import android.graphics.PorterDuffXfermode"))

        val onDraw = hv.substringAfter("override fun onDraw(canvas: Canvas)").substringBefore("val frame = buildFrame")
        val superIdx = onDraw.indexOf("super.onDraw(canvas)")
        val drawIdx = onDraw.indexOf("canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)")
        assertTrue("super.onDraw(canvas) 가 drawRect 보다 먼저", superIdx >= 0 && drawIdx >= 0 && superIdx < drawIdx)
        assertFalse("drawColor(Color.BLACK) 없음", hv.contains("canvas.drawColor(Color.BLACK)"))
    }

    @Test fun `v1_8_2 ① HudActivity 창 - 불투명 표면 setFormat(OPAQUE) 를 setContentView 전에 · 내비와 같은 wake 플래그`() {
        val ha = glassesSrc("HudActivity.kt")
        val onCreate = ha.substringAfter("override fun onCreate(savedInstanceState: Bundle?)").substringBefore("hudView = findViewById(R.id.hudView)")
        assertTrue("setFormat(OPAQUE)", onCreate.contains("window.setFormat(PixelFormat.OPAQUE)"))
        assertTrue("setContentView 보다 먼저", onCreate.indexOf("window.setFormat(PixelFormat.OPAQUE)") in 0 until onCreate.indexOf("setContentView(R.layout.activity_hud)"))
        assertTrue("goFullscreen 뒤 wake 플래그", onCreate.indexOf("goFullscreen()") in 0 until onCreate.indexOf("applyWakeFlags()"))
        assertTrue("import PixelFormat", ha.contains("import android.graphics.PixelFormat"))
        assertTrue(ha.contains("setShowWhenLocked(true)"))
        assertTrue(ha.contains("setTurnScreenOn(true)"))
        assertTrue(ha.contains("WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED"))
        assertTrue(ha.contains("WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON"))
        assertFalse("데코 배경 직접 지정 없음(v1.8 계약 유지)", ha.contains("window.decorView.setBackgroundColor(Color.BLACK)"))
    }

    @Test fun `v1_8_2 ② 픽셀 계약 - 바탕 0xFF000000 · 반투명_채움 박스 0건 · 모든 색 alpha 255 · v1_8_2 b15`() {
        val label = SubtitleWaitingPolicy.versionLabel("1.8.3", 16)
        assertEquals("v1.8.3 · b16", label)

        val waiting = HudLayoutEngine.build(
            null,
            StatusMessage(connected = true, batteryPercent = 72, turn = "other", sessionActive = true),
            connected = true,
            versionLabel = label
        )
        assertEquals(0xFF000000.toInt(), waiting.background)
        assertNotNull("대기 화면 버전 표기 v1.8.3 · b16", waiting.texts.firstOrNull { it.text == "v1.8.3 · b16" })
        assertTrue("대기 화면 글자 모두 불투명", waiting.texts.all { (it.shade.argb ushr 24) == 0xFF })
        assertTrue("채움 박스 0건", waiting.boxes.none { it.filled })
        assertTrue("박스·선·말풍선 모두 불투명", (waiting.boxes.map { it.shade } + waiting.rules.map { it.shade } + waiting.bubbles.map { it.shade }).all { (it.argb ushr 24) == 0xFF })
        assertTrue("겹침 0건: ${HudOverlapChecker.check(waiting)}", HudOverlapChecker.check(waiting).isEmpty())

        val sub = HudLayoutEngine.build(
            SubtitleMessage(mode = HudMode.OTHER_KO, main = "예약하셨나요? 창가 자리로 부탁드려요", badge = "[EN → KO] 상대 말 · 실시간", turn = "other"),
            StatusMessage(connected = true, batteryPercent = 72, turn = "other"),
            connected = true
        )
        assertEquals(0xFF000000.toInt(), sub.background)
        assertTrue("자막 화면 채움 박스 0건", sub.boxes.none { it.filled })
        assertTrue(
            "자막 화면 모든 색 불투명",
            (sub.texts.map { it.shade } + sub.boxes.map { it.shade } + sub.rules.map { it.shade } + sub.bubbles.map { it.shade } + sub.avatars.map { it.shade }).all { (it.argb ushr 24) == 0xFF }
        )
        assertTrue("자막 화면 겹침 0건", HudOverlapChecker.check(sub).isEmpty())
    }
}
