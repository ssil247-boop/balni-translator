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
 * v1.8 (`versionCode 13`) 안경 계약 —
 *  · `#16 v1.7.5-GLASSES-BG-PARITY-WITH-NAVI-01`: Balni 내비(rokid-maps)와 창·테마·밝기·그리기 구조 1:1 통일
 *  · `S2-T06`: clear_reply 가 자막 자동 소멸 타이머를 취소하지 않는다
 *  · 대기 화면 실제 설치 버전 `v1.8 · b13` · 렌더 프레임 배경 0xFF000000 · 겹침 0
 */
class V18GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `v1_8 16 안경 배경 - 내비 1_1 통일(테마·매니페스트·창 배경 제거·HudView bgPaint drawRect·밝기 연동)`() {
        val theme = projectFile("glasses", "src/main/res/values/themes.xml").readText()
        assertTrue(theme.contains("<item name=\"android:windowBackground\">#000000</item>"))
        assertTrue(theme.contains("<item name=\"android:colorBackground\">#000000</item>"))
        assertTrue(theme.contains("Theme.BalniTranslatorGlasses.Fullscreen"))
        assertTrue(theme.contains("<item name=\"android:windowFullscreen\">true</item>"))
        assertTrue(theme.contains("<item name=\"android:windowContentOverlay\">@null</item>"))
        assertFalse("내비와 동일: windowIsTranslucent 항목 없음", theme.contains("android:windowIsTranslucent"))
        assertFalse("내비와 동일: statusBarColor 항목 없음", theme.contains("android:statusBarColor"))
        assertFalse("내비와 동일: navigationBarColor 항목 없음", theme.contains("android:navigationBarColor"))

        val manifest = projectFile("glasses", "src/main/AndroidManifest.xml").readText()
        assertTrue("screenOrientation nosensor 통일", manifest.contains("android:screenOrientation=\"nosensor\""))
        assertFalse(manifest.contains("android:screenOrientation=\"portrait\""))
        assertTrue("Fullscreen 테마 적용", manifest.contains("android:theme=\"@style/Theme.BalniTranslatorGlasses.Fullscreen\""))

        val ha = glassesSrc("HudActivity.kt")
        assertFalse(ha.contains("window.setBackgroundDrawable(ColorDrawable(Color.BLACK))"))
        assertFalse(ha.contains("window.decorView.setBackgroundColor(Color.BLACK)"))
        assertFalse(ha.contains("import android.graphics.drawable.ColorDrawable"))
        assertTrue("BrightnessSyncPolicy 연동", ha.contains("BrightnessSyncPolicy.target("))
        assertTrue("시스템 밝기 읽기", ha.contains("Settings.System.SCREEN_BRIGHTNESS"))
        assertTrue("시스템 밝기 옵저버", ha.contains("ContentObserver"))
        assertTrue(ha.contains("startBaseBrightnessSync()"))
        assertTrue(ha.contains("stopBaseBrightnessSync()"))

        val hv = glassesSrc("HudView.kt")
        assertTrue(hv.contains("private val bgPaint = Paint().apply {"))
        assertTrue(hv.contains("canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)"))
        assertFalse(hv.contains("canvas.drawColor(Color.BLACK)"))
        assertFalse(hv.contains("setBackgroundColor(Color.BLACK)"))
    }

    @Test fun `v1_8 S2-T06 clear_reply 는 자막 소멸 타이머를 취소하지 않는다`() {
        val ha = glassesSrc("HudActivity.kt")
        val onReply = ha.substring(ha.indexOf("onReply = { message ->"), ha.indexOf("onMicRequest = {"))
        assertTrue(onReply.contains("if (message != null) handler.removeCallbacks(clearSubtitleRunnable)"))
        assertFalse("clear_reply(message==null)에서 무조건 취소하지 않는다", onReply.contains("runOnUiThread {\n                    handler.removeCallbacks(clearSubtitleRunnable)"))
    }

    @Test fun `v1_8 완결성 - 대기 화면 v1_8 · b13 · 렌더 배경 0xFF000000 · 겹침 0건 · versionCode 13`() {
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

        val gradle = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 17"))
        assertTrue(gradle.contains("versionName = \"1.8.4\""))
        assertTrue(gradle.contains("isMinifyEnabled = false"))
        assertTrue(gradle.contains("isShrinkResources = false"))
    }
}
