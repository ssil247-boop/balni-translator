package com.balni.translator.glasses

import com.balni.translator.shared.hud.BrightnessSyncPolicy
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.v174.SubtitleWaitingPolicy
import com.balni.translator.shared.v186.GlassesBrightnessCurveV186
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.6 (`versionCode 19`) 안경 계약 —
 *  · ⑥ D10 첫 프레임 뒤 지연 초기화(내비 runDeferredInit 과 동일)
 *  · ⑥ D2 밝기 폴백 내비 곡선(주간 1.0 / 야간 0.40)
 *  · ⑨ 내 말 Live 3줄(한국어 / 일본어 / 한글 발음) 겹침 0건 · 대기 화면 `v1.8.6 · b19`
 */
class V186GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `v1_8_6 ⑥ D10 지연 초기화 - btClient_start·배터리·밝기 동기화가 첫 프레임 뒤 decorView post`() {
        val ha = glassesSrc("HudActivity.kt")
        assertTrue("decorView.post { runDeferredInit() }", ha.contains("window.decorView.post { runDeferredInit() }"))
        val deferred = ha.substringAfter("private fun runDeferredInit()").substringBefore("private fun sendBatteryThrottled")
        assertTrue("BT 시작 지연", deferred.contains("btClient.start()"))
        assertTrue("배터리 읽기 지연", deferred.contains("sendStickyBattery()"))
        assertTrue("배터리 주기 점검 지연", deferred.contains("handler.postDelayed(batteryStaleCheck, 30_000L)"))
        assertTrue("밝기 동기화 지연", deferred.contains("startBaseBrightnessSync()"))
        // onCreate 끝(창 setup ~ runDeferredInit 앞)에는 동기 btClient.start() 가 없다
        val onCreateTail = ha.substringAfter("requestPermissions()\n        // v1.8.6 ⑥ D10").substringBefore("private fun runDeferredInit()")
        assertFalse("onCreate 에서 동기 btClient.start() 없음", onCreateTail.contains("btClient.start()"))
        assertFalse("onCreate 에서 동기 startBaseBrightnessSync() 없음", onCreateTail.contains("startBaseBrightnessSync()"))
    }

    @Test fun `v1_8_6 ⑥ D2 밝기 폴백 - EcoModePolicy 0_5 대신 내비 곡선(주간 1_0 · 야간 0_40)`() {
        val ha = glassesSrc("HudActivity.kt")
        assertTrue("내비 곡선 폴백", ha.contains("GlassesBrightnessCurveV186.fallbackBrightness(minuteOfDay"))
        assertFalse("v1.8.5 의 EcoModePolicy 폴백 제거", ha.contains("EcoModePolicy.screenBrightness("))
        assertEquals(1.0f, GlassesBrightnessCurveV186.DAY_BRIGHTNESS, 0.0001f)
        assertEquals(0.40f, GlassesBrightnessCurveV186.NIGHT_BRIGHTNESS, 0.0001f)
        // 시스템 밝기를 못 읽으면 폴백 그대로(수면이어도 낮추지 않음)
        assertEquals(1.0f, BrightnessSyncPolicy.target(-1, 1.0f, ecoOn = true, sleeping = true, lowBattery = false, outdoor = false), 0.0001f)
        assertEquals(0.40f, BrightnessSyncPolicy.target(-1, 0.40f, ecoOn = true, sleeping = true, lowBattery = false, outdoor = false), 0.0001f)
        // 저전력 0.2 · 야외 1.0 프리셋은 그대로
        assertEquals(0.2f, BrightnessSyncPolicy.target(-1, 0.40f, ecoOn = true, sleeping = false, lowBattery = true, outdoor = false), 0.0001f)
        assertEquals(1.0f, BrightnessSyncPolicy.target(-1, 0.40f, ecoOn = true, sleeping = false, lowBattery = false, outdoor = true), 0.0001f)
    }

    @Test fun `v1_8_6 ⑨ 내 말 Live 3줄 - 한국어_일본어_한글 발음 · 겹침 0건 · 대기 화면 v1_8_6 b19`() {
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
        assertTrue("대기 겹침 0건: ${HudOverlapChecker.check(waiting)}", HudOverlapChecker.check(waiting).isEmpty())

        // Live 내 말 최종 자막 — koSource(한국어) / original(일본어) / pronunciation(한글 발음) 3줄
        val mine = SubtitleMessage(
            id = "v186-mine-1",
            mode = HudMode.MY_PRON,
            main = "요야쿠시마시타 마도기와노 세키데 오네가이시마스",
            original = "予約しました。窓側の席でお願いします",
            pronunciation = "요야쿠시마시타 마도기와노 세키데 오네가이시마스",
            koSource = "예약했습니다. 창가 자리로 부탁드려요",
            badge = "[KO → JA] 내 말 · 실시간",
            turn = "me", state = "실시간 번역", page = 1, pages = 1, langName = "일본어"
        )
        // 실제 HudView 와 같은 말풍선 모드(avatarBubble 기본 true) — MY_PRON 3단계(한국어/일본어/한글 발음)
        val frame = HudLayoutEngine.build(
            mine,
            StatusMessage(connected = true, batteryPercent = 72, turn = "me"),
            connected = true,
            avatarBubble = true
        )
        assertEquals(0xFF000000.toInt(), frame.background)
        assertTrue("내 말 3줄 겹침 0건: ${HudOverlapChecker.check(frame)}", HudOverlapChecker.check(frame).isEmpty())
        val allText = frame.texts.joinToString(" | ") { it.text }
        assertTrue("① 한국어 원문 표시: $allText", allText.contains("예약했습니다"))
        assertTrue("② 일본어 원문 표시: $allText", allText.contains("予約しました"))
        assertTrue("③ 한글 발음 표시: $allText", allText.contains("요야쿠시마시타"))
        assertTrue("한글 발음 태그", allText.contains("한글 발음"))
    }
}
