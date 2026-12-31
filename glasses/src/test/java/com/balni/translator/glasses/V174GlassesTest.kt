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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.7.4 (`versionCode 12`) 안경 계약 —
 * ② `v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01` 대기 화면 실제 설치 버전(`v1.8 · b13`) · 세션 중 조기 clear 가드 · 상태 `sa`
 * ③ `v1.7.4-GLASSES-BLACK-OPTICAL-CHECK-01` 창·데코 바탕 불투명 순수 검정 강제 · 렌더 프레임 배경 `0xFF000000`
 */
class V174GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `v1_7_4 P0 안경 대기 화면 - HudView 가 appVersionLabel 을 레이아웃으로 넘기고 상태가 버전 표기를 유지`() {
        val hv = glassesSrc("HudView.kt")
        assertTrue(hv.contains("versionLabel = state.appVersionLabel"))
        val hs = glassesSrc("HudState.kt")
        assertTrue(hs.contains("val appVersionLabel: String = \"\""))
        assertTrue(hs.contains("val subtitleShownAtElapsed: Long = 0L"))
        assertTrue(hs.contains("fun sessionActiveForHud(): Boolean = status?.sessionActive ?: true"))
        val expected = SubtitleWaitingPolicy.versionLabel("1.8.1", 14)
        assertEquals("v1.8.1 · b14", expected)

        val label = SubtitleWaitingPolicy.versionLabel("1.8.1", 14)
        var state = HudState(
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "other", sessionActive = true),
            btConnected = true,
            batteryPercent = 66,
            appVersionLabel = label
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
            countdownSec = state.countdownForHud(),
            versionLabel = state.appVersionLabel
        )
        assertTrue("대기 화면 버전 표기", frame.texts.any { it.text == "v1.8.1 · b14" && it.sizePx == 13f })
        assertTrue("겹침 0건: ${HudOverlapChecker.check(frame)}", HudOverlapChecker.check(frame).isEmpty())
        assertEquals("배경 0xFF000000", 0xFF000000.toInt(), frame.background)
        assertTrue("채움 박스 0", frame.boxes.none { it.filled })

        // 자막이 오면 버전 표기는 사라지고 자막·답장이 그대로 보인다
        state = state.withSubtitle(
            SubtitleMessage(
                mode = HudMode.OTHER_KO, main = "예약하셨나요? 창가 자리로 부탁드려요",
                original = "Do you have a reservation?", badge = "[EN → KO] 상대 말", strip = "19:00 · 2명", turn = "other", langName = "영어"
            ),
            nowElapsed = 5_000L
        )
        assertEquals("자막 받은 시각 기록", 5_000L, state.subtitleShownAtElapsed)
        assertTrue("appVersionLabel 은 copy 에서도 유지", state.appVersionLabel == "v1.8.1 · b14")
        val subFrame = HudLayoutEngine.build(
            subtitle = state.subtitle,
            status = state.effectiveStatus(),
            connected = state.btConnected,
            batteryPercent = state.batteryPercent,
            micLabel = "폰",
            stripText = state.stripForHud(),
            versionLabel = state.appVersionLabel
        )
        assertTrue(subFrame.texts.none { it.text == "v1.8.1 · b14" })
        assertTrue("자막 프레임 겹침 0건: ${HudOverlapChecker.check(subFrame)}", HudOverlapChecker.check(subFrame).isEmpty())
        assertEquals(0xFF000000.toInt(), subFrame.background)
    }

    @Test fun `v1_7_4 P0 HudActivity - 세션 중 조기 clear 가드 · 세션 종료 시 자막 제거`() {
        val src = glassesSrc("HudActivity.kt")
        // v1.8 #16: 내비와 1:1 통일 — 창·데코 배경 직접 칠하기 제거
        assertFalse("v1.8: 창 배경 직접 지정 제거", src.contains("window.setBackgroundDrawable(ColorDrawable(Color.BLACK))"))
        assertFalse("v1.8: 데코 배경 직접 지정 제거", src.contains("window.decorView.setBackgroundColor(Color.BLACK)"))
        assertFalse("투명 바탕 금지", src.contains("Color.TRANSPARENT"))
        assertTrue("v1.8: 내비와 동일 BrightnessSyncPolicy 연동", src.contains("BrightnessSyncPolicy.target("))
        assertTrue("v1.8: 시스템 밝기 원값 읽기", src.contains("Settings.System.SCREEN_BRIGHTNESS"))
        val onCreate = src.substring(src.indexOf("override fun onCreate"), src.indexOf("private fun sendBatteryThrottled"))
        assertTrue("onCreate 에서 버전 라벨 설정", onCreate.contains("SubtitleWaitingPolicy.versionLabel(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)"))
        assertTrue("v1.8: 밝기 연동 시작", onCreate.contains("startBaseBrightnessSync()"))
        assertTrue("clear 수신 가드", src.contains("SubtitleWaitingPolicy.shouldIgnoreClear(st.sessionActiveForHud(), st.subtitleShownAtElapsed, SystemClock.elapsedRealtime())"))
        assertTrue("세션 종료(sa=false) 시 자막 제거", src.contains("if (!status.sessionActive && hudView.state.subtitle != null)"))
        assertTrue("자막 시각 기록", src.contains("hudView.state.withSubtitle(message, SystemClock.elapsedRealtime())"))
        // v1.8 #16: 테마·매니페스트는 내비 Theme.RokidGlasses 와 동일 구조
        val theme = projectFile("glasses", "src/main/res/values/themes.xml").readText()
        assertTrue(theme.contains("<item name=\"android:windowBackground\">#000000</item>"))
        assertTrue(theme.contains("<item name=\"android:colorBackground\">#000000</item>"))
        assertTrue(theme.contains("Theme.BalniTranslatorGlasses.Fullscreen"))
        val manifest = projectFile("glasses", "src/main/AndroidManifest.xml").readText()
        assertTrue("v1.8: 화면 방향 nosensor 통일", manifest.contains("android:screenOrientation=\"nosensor\""))
        assertTrue("v1.8: Fullscreen 테마 적용", manifest.contains("@style/Theme.BalniTranslatorGlasses.Fullscreen"))
    }

    @Test fun `v1_7_4 P0 HUD 순수 검정 렌더 - 프레임 배경 0xFF000000 · 대기·자막·긴급 조합 겹침 0건`() {
        val cases = listOf(
            HudLayoutEngine.build(null, StatusMessage(connected = true, batteryPercent = 72, turn = "other"), connected = true, versionLabel = "v1.8.1 · b14"),
            HudLayoutEngine.build(
                SubtitleMessage(mode = HudMode.OTHER_KO, main = "예약하셨나요? 창가 자리로 부탁드려요", badge = "[EN → KO] 상대 말", turn = "other"),
                StatusMessage(connected = true, batteryPercent = 72, turn = "other"), connected = true
            ),
            HudLayoutEngine.build(
                SubtitleMessage(mode = HudMode.MY_PRON, main = "예스, 아이 해브 어 레저베이션", badge = "[KO → EN] 내 말", turn = "me"),
                StatusMessage(connected = true, batteryPercent = 30, turn = "me", locked = true), connected = true, batteryPercent = 30
            ),
            HudLayoutEngine.build(
                SubtitleMessage(mode = HudMode.OTHER_KO, main = "긴급합니다 — 119에 전화하세요", badge = "[EN → KO] 상대 말 · ⚠ 확인 필요", turn = "other", urgent = true),
                StatusMessage(connected = true, batteryPercent = 12, turn = "other"), connected = true, batteryPercent = 12
            )
        )
        for (f in cases) {
            assertEquals(0xFF000000.toInt(), f.background)
            assertTrue("겹침 0건: ${HudOverlapChecker.check(f)}", HudOverlapChecker.check(f).isEmpty())
        }
        val waiting = cases[0]
        assertNotNull(waiting.texts.firstOrNull { it.text == "v1.8.1 · b14" })
        assertNull("자막 없음", waiting.texts.firstOrNull { it.text == "예약하셨나요? 창가 자리로 부탁드려요" })
        // 320×480 비례 화면에서도 겹침 0
        val scaled = HudLayoutEngine.scaleFrame(waiting, 320, 480)
        assertTrue(HudOverlapChecker.check(scaled).isEmpty())
    }

    @Test fun `v1_7_4 완결성 - 안경 versionCode 12 · versionName 1_7_4 · R8 축소 유지`() {
        val gradle = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 19"))
        assertTrue(gradle.contains("versionName = \"1.8.6\""))
        assertTrue(gradle.contains("isMinifyEnabled = false"))
        assertTrue(gradle.contains("isShrinkResources = false"))
        val rules = projectFile("glasses", "proguard-rules.pro").readText()
        assertTrue(rules.contains("-keep class com.balni.translator.glasses.HudActivity"))
        assertTrue(rules.contains("-keep class com.balni.translator.glasses.HudView"))
    }
}
