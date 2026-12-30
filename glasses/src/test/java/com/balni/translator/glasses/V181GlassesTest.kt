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
 * v1.8.1 (`versionCode 14`) 안경 계약 —
 *  · `v1.8.1-GLASSES-SIGNAL-NOISE-PARITY-01`: 내비(rokid-maps)와 남은 4가지 코드 차이 통일
 *    (기본 밝기 패스스루 · super.onDraw 먼저 → drawRect · minSdk 28 · 비축소 빌드)
 *  · 대기 화면 실제 설치 버전 `v1.8.1 · b14` · 렌더 프레임 배경 0xFF000000 · 겹침 0
 */
class V181GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `v1_8_1 ①-2 HudView - super onDraw 먼저 → bgPaint drawRect 순서 (내비와 동일)`() {
        val hv = glassesSrc("HudView.kt")
        val onDraw = hv.substringAfter("override fun onDraw(canvas: Canvas)").substringBefore("val frame = buildFrame")
        val superIdx = onDraw.indexOf("super.onDraw(canvas)")
        val drawIdx = onDraw.indexOf("canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)")
        assertTrue("onDraw 안에 super.onDraw(canvas) 존재", superIdx >= 0)
        assertTrue("onDraw 안에 bgPaint drawRect 존재", drawIdx >= 0)
        assertTrue("super.onDraw(canvas) 가 drawRect 보다 먼저여야 한다", superIdx < drawIdx)
        assertTrue("bgPaint FILL #000000", hv.contains("private val bgPaint = Paint().apply {") && hv.contains("color = Color.BLACK") && hv.contains("style = Paint.Style.FILL"))
        assertFalse("drawColor(Color.BLACK) 없음", hv.contains("canvas.drawColor(Color.BLACK)"))
    }

    @Test fun `v1_8_1 ①-3 minSdk 28 통일 - 안경·shared 28 · 버전 1_8_1 code 14 · 안경 비축소 빌드`() {
        val gradle = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue("안경 minSdk 28", gradle.contains("minSdk = 28"))
        assertFalse("안경 minSdk 29 잔존 없음", gradle.contains("minSdk = 29"))
        assertTrue(gradle.contains("versionCode = 16"))
        assertTrue(gradle.contains("versionName = \"1.8.3\""))
        assertTrue("내비와 동일 비축소 빌드", gradle.contains("isMinifyEnabled = false"))
        assertTrue(gradle.contains("isShrinkResources = false"))
        assertTrue("기존 debug 서명 키 유지", gradle.contains("signingConfig = signingConfigs.getByName(\"debug\")"))

        val sharedGradle = projectFile("shared", "build.gradle.kts").readText()
        assertTrue("shared 라이브러리 minSdk 28", sharedGradle.contains("minSdk = 28"))
    }

    @Test fun `v1_8_1 ①-1 HudActivity 밝기 - BrightnessSyncPolicy target 사용 · 기본 패스스루`() {
        val ha = glassesSrc("HudActivity.kt")
        assertTrue(ha.contains("BrightnessSyncPolicy.target("))
        assertTrue(ha.contains("Settings.System.SCREEN_BRIGHTNESS"))
        assertTrue(ha.contains("startBaseBrightnessSync()"))
        // eco 만 켜져 있을 때는 프리셋을 얹지 않는다(내비처럼 시스템 기본 밝기 그대로)
        val target = com.balni.translator.shared.hud.BrightnessSyncPolicy.target(200, -1f, ecoOn = true, sleeping = false, lowBattery = false, outdoor = false)
        assertEquals(200f / 255f, target, 0.0001f)
    }

    @Test fun `v1_8_1 완결성 - 대기 화면 v1_8_1 · b14 · 렌더 배경 0xFF000000 · 겹침 0건`() {
        val label = SubtitleWaitingPolicy.versionLabel("1.8.1", 14)
        assertEquals("v1.8.1 · b14", label)
        val waiting = HudLayoutEngine.build(
            null,
            StatusMessage(connected = true, batteryPercent = 72, turn = "other", sessionActive = true),
            connected = true,
            versionLabel = label
        )
        assertNotNull("대기 화면 버전 표기", waiting.texts.firstOrNull { it.text == "v1.8.1 · b14" })
        assertEquals(0xFF000000.toInt(), waiting.background)
        assertTrue("겹침 0건: ${HudOverlapChecker.check(waiting)}", HudOverlapChecker.check(waiting).isEmpty())
        assertTrue("320×480 겹침 0", HudOverlapChecker.check(HudLayoutEngine.scaleFrame(waiting, 320, 480)).isEmpty())

        val sub = HudLayoutEngine.build(
            SubtitleMessage(mode = HudMode.OTHER_KO, main = "예약하셨나요? 창가 자리로 부탁드려요", badge = "[EN → KO] 상대 말 · 실시간", turn = "other"),
            StatusMessage(connected = true, batteryPercent = 72, turn = "other"),
            connected = true
        )
        assertEquals(0xFF000000.toInt(), sub.background)
        assertTrue(HudOverlapChecker.check(sub).isEmpty())
    }
}
