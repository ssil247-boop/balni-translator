package com.balni.translator.glasses

import com.balni.translator.shared.hud.BrightnessSyncPolicy
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.v174.SubtitleWaitingPolicy
import com.balni.translator.shared.v184.HudPeriodicRedrawPolicy
import com.balni.translator.shared.v185.GlassesSleepBrightnessPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.5 (`versionCode 18`) 안경 계약 —
 *  · `v1.8.5-GLASSES-GREEN-NOISE-NEXT-CHECK-01` (H1): 수면(절전) 0.02 암흑 밝기 제거 — 잠들어도 시스템 밝기 그대로
 *  · D3 `HudView.bgPaint` 원복(PorterDuff SRC·isDither 없음) · D4 `setFormat(OPAQUE)` 제거 · D5 주기 갱신 기본 꺼짐
 *  · 대기 화면 `v1.8.6 · b19` · Live 부분 자막(상대 말/내 말) 겹침 0건
 *  ※ 실기기에서 옅은 녹색 지글지글이 사라졌는지는 육안 확인 전까지 미확정 — 이 테스트는 코드·정책만 고정한다.
 */
class V185GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `v1_8_5 H1 밝기 - 수면에 0_02 로 내려가지 않는다 · 시스템 밝기 그대로 · 저전력_야외 프리셋만`() {
        // 잠들어도(eco 기본 ON) 시스템 밝기 그대로 — 0.02 아님
        assertEquals(128f / 255f, BrightnessSyncPolicy.target(128, 0.5f, ecoOn = true, sleeping = true, lowBattery = false, outdoor = false), 0.0001f)
        assertTrue("0.02 가 아니다", BrightnessSyncPolicy.target(128, 0.5f, ecoOn = true, sleeping = true, lowBattery = false, outdoor = false) > 0.4f)
        // 시스템 밝기를 못 읽을 때도 수면 때문에 낮추지 않는다
        assertEquals(0.5f, BrightnessSyncPolicy.target(-1, 0.5f, ecoOn = true, sleeping = true, lowBattery = false, outdoor = false), 0.0001f)
        // 저전력 0.2 상한 · 야외 1.0 은 보존
        assertEquals(0.2f, BrightnessSyncPolicy.target(200, -1f, ecoOn = true, sleeping = false, lowBattery = true, outdoor = false), 0.0001f)
        assertEquals(1.0f, BrightnessSyncPolicy.target(100, -1f, ecoOn = true, sleeping = false, lowBattery = false, outdoor = true), 0.0001f)

        assertFalse(GlassesSleepBrightnessPolicy.SLEEP_LOWERS_BRIGHTNESS)
        assertTrue(GlassesSleepBrightnessPolicy.MIN_AWAKE_BRIGHTNESS >= 0.40f)
        assertFalse("수면 프리셋이 적용되지 않는다", GlassesSleepBrightnessPolicy.appliesSleepPreset(true))
    }

    @Test fun `v1_8_5 D3_D4_D5 원복 - bgPaint 평범한 검정 · setFormat 없음 · 주기 갱신 기본 꺼짐`() {
        val hv = glassesSrc("HudView.kt")
        assertFalse("PorterDuffXfermode import 없음", hv.contains("import android.graphics.PorterDuffXfermode"))
        assertFalse("PorterDuff import 없음", hv.trim().lines().any { it.trim() == "import android.graphics.PorterDuff" })
        val bg = hv.substringAfter("private val bgPaint = Paint().apply {").substringBefore("}")
        assertTrue(bg.contains("color = Color.BLACK"))
        assertTrue(bg.contains("style = Paint.Style.FILL"))
        assertFalse("xfermode 없음", bg.contains("xfermode"))
        assertFalse("isDither 없음", bg.contains("isDither"))
        assertFalse("isAntiAlias 없음", bg.contains("isAntiAlias"))

        val ha = glassesSrc("HudActivity.kt")
        assertFalse("setFormat(OPAQUE) 제거", ha.contains("window.setFormat(PixelFormat.OPAQUE)"))
        assertFalse("setFormat 호출 없음", ha.contains(".setFormat("))
        assertFalse("안경 onCreate 안에서 sleeping 으로 폴백 밝기를 낮추지 않는다", ha.contains("EcoModePolicy.screenBrightness(ecoOn = eco, sleeping = sleeping"))
        assertTrue("v1.8.6 D2: 폴백은 내비 곡선(주간 1.0/야간 0.40)", ha.contains("GlassesBrightnessCurveV186.fallbackBrightness(") && !ha.contains("EcoModePolicy.screenBrightness("))

        assertFalse(HudPeriodicRedrawPolicy.ENABLED)
        assertFalse(HudPeriodicRedrawPolicy.shouldRedraw(true, true))
    }

    @Test fun `v1_8_5 대기 화면 v1_8_5 b18 · 배경 0xFF000000 · Live 부분 자막 상대 말_내 말 겹침 0건`() {
        val label = SubtitleWaitingPolicy.versionLabel("1.8.6", 19)
        assertEquals("v1.8.6 · b19", label)

        val waiting = HudLayoutEngine.build(
            null,
            StatusMessage(connected = true, batteryPercent = 72, turn = "other", sessionActive = true),
            connected = true,
            versionLabel = label
        )
        assertEquals(0xFF000000.toInt(), waiting.background)
        assertNotNull("대기 화면 버전 표기 v1.8.6 · b19", waiting.texts.firstOrNull { it.text == "v1.8.6 · b19" })
        assertTrue("채움 박스 0건", waiting.boxes.none { it.filled })
        assertTrue("겹침 0건: ${HudOverlapChecker.check(waiting)}", HudOverlapChecker.check(waiting).isEmpty())

        // Live 상대 말 부분 자막 (B5 로 원문도 함께)
        val otherPartial = HudLayoutEngine.build(
            SubtitleMessage(
                mode = HudMode.OTHER_KO, main = "예약하셨나요? 창가 자리로 부탁드려요",
                original = "予約しましたか？窓側の席でお願いします",
                badge = "[JA → KO] 상대 말 · 실시간", turn = "other", state = "실시간 번역 중",
                page = 1, pages = 1, langName = "일본어"
            ),
            StatusMessage(connected = true, batteryPercent = 72, turn = "other"),
            connected = true
        )
        assertEquals(0xFF000000.toInt(), otherPartial.background)
        assertTrue("상대 말 부분 자막 겹침 0건: ${HudOverlapChecker.check(otherPartial)}", HudOverlapChecker.check(otherPartial).isEmpty())

        // Live 내 말(한국어 → 현지어) 부분 자막 — MY_PRON + koSource(입력 한국어)
        val minePartial = HudLayoutEngine.build(
            SubtitleMessage(
                mode = HudMode.MY_PRON, main = "予約しましたか？窓側の席でお願いします",
                original = "予約しましたか？窓側の席でお願いします",
                koSource = "예약했습니다. 창가 자리로 부탁드려요",
                badge = "[KO → JA] 내 말 · 실시간", turn = "me", state = "실시간 번역 중",
                page = 1, pages = 1, langName = "일본어"
            ),
            StatusMessage(connected = true, batteryPercent = 72, turn = "me"),
            connected = true
        )
        assertEquals(0xFF000000.toInt(), minePartial.background)
        assertTrue("내 말 부분 자막 겹침 0건: ${HudOverlapChecker.check(minePartial)}", HudOverlapChecker.check(minePartial).isEmpty())
    }
}
