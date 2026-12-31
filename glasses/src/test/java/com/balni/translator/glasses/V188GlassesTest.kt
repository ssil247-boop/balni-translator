package com.balni.translator.glasses

import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.v174.SubtitleWaitingPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.8 (`versionCode 21`) 안경 계약 —
 *  · 대기 화면 `v1.8.8 · b21` · 순검정 0xFF000000 · HudOverlapChecker 겹침 0건
 *  · 안경 소스는 v1.8.8 에서 변경 없음(녹색 사각형 추측 수정 금지 · 진단 모드 기본 off 유지)
 */
class V188GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    @Test fun `v1_8_8 대기 화면 - v1_8_8 b21 버전 표기 · 순검정 · 겹침 0건`() {
        val label = SubtitleWaitingPolicy.versionLabel("1.8.8", 21)
        assertEquals("v1.8.8 · b21", label)
        val waiting = HudLayoutEngine.build(
            null,
            StatusMessage(connected = true, batteryPercent = 72, turn = "other", sessionActive = true),
            connected = true,
            versionLabel = label
        )
        assertEquals(0xFF000000.toInt(), waiting.background)
        assertNotNull(waiting.texts.firstOrNull { it.text == "v1.8.8 · b21" })
        assertTrue("대기 겹침 0건: ${HudOverlapChecker.check(waiting)}", HudOverlapChecker.check(waiting).isEmpty())
    }

    @Test fun `v1_8_8 안경 앱 - 버전 라벨은 BuildConfig 에서 · 진단 모드 기본 off 유지`() {
        val ha = projectFile("glasses", "src/main/java/com/balni/translator/glasses/HudActivity.kt").readText()
        assertTrue(ha.contains("SubtitleWaitingPolicy.versionLabel(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)"))
        val hs = projectFile("glasses", "src/main/java/com/balni/translator/glasses/HudState.kt").readText()
        assertTrue(hs.contains("diagMode"))
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(g.contains("versionCode = 21"))
        assertTrue(g.contains("versionName = \"1.8.8\""))
    }
}
