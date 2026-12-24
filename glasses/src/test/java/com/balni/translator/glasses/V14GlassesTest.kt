package com.balni.translator.glasses

import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.text.PronunciationGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 안경 앱 v1.4 — ⑬ 발음 억양 카드 · ㉒ 배터리 절약 + 눈 피로 방지(자동 슬립·채움 박스 제거·휴식 배지) ·
 * ㉑ 무음 대기 표시 · 상대 안내/상태 표시.
 */
class V14GlassesTest {

    private fun glassesSrc(name: String): String {
        val candidates = listOf(
            File("../glasses/src/main/java/com/balni/translator/glasses/$name"),
            File("glasses/src/main/java/com/balni/translator/glasses/$name"),
            File("src/main/java/com/balni/translator/glasses/$name")
        )
        return candidates.first { it.exists() }.readText()
    }

    private val jaGuide = PronunciationGuide.fromGemini(
        listOf("토|▲|3|0", "이|→|2|0", "레|→|2|0", "와|→|2|0", "도|▲|3|0", "코|↘|1|0", "데|→|2|0", "스|→|2|0", "카|↗|3|0"),
        "토이레와 도코데스카?", "ja"
    )!!

    @Test fun `HudState v1_4 - 생태·대기·휴식 헬퍼`() {
        val idle = HudState(status = StatusMessage(connected = true, eco = true, rest = true, idlePaused = true))
        assertTrue(idle.ecoModeForHud())
        assertTrue(idle.idlePausedForHud())
        assertTrue(idle.restBadgeDue())
        val plain = HudState(status = StatusMessage(connected = true))
        assertFalse(plain.ecoModeForHud())
        assertFalse(plain.idlePausedForHud())
        assertFalse(plain.restBadgeDue())
    }

    @Test fun `HudView v1_4 - 발음 안내·생태모드 전달 · 프레임 겹침 0px`() {
        val view = glassesSrc("HudView.kt")
        assertTrue(view.contains("ecoMode = state.ecoModeForHud()"))
        assertTrue(view.contains("replyPicked = state.replyPicked()"))

        for (eco in listOf(false, true)) {
            val state = HudState(
                btConnected = true,
                subtitle = SubtitleMessage(
                    mode = HudMode.MY_PRON, main = "토이레와 도코데스카?", pronunciation = "토이레와 도코데스카?",
                    badge = "[KO → JA] 내 말 · 한글 발음", turn = "me", pronGuide = jaGuide.encode()
                ),
                status = StatusMessage(connected = true, batteryPercent = 72, eco = eco, turn = "me"),
                batteryPercent = 72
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
                ecoMode = state.ecoModeForHud()
            )
            val findings = HudOverlapChecker.check(frame)
            assertTrue("eco=$eco 겹침 ${findings.size}건: $findings", findings.isEmpty())
            assertTrue(frame.texts.any { it.text.contains("한글 발음 ·") })
            if (eco) assertTrue(frame.boxes.none { it.filled })
        }
    }

    @Test fun `HudActivity v1_4 - 9초 자동 슬립·발화·1탭 즉시 복귀·TTS·안내 중 슬립 금지`() {
        val src = glassesSrc("HudActivity.kt")
        assertTrue(src.contains("import com.balni.translator.shared.hud.EcoModePolicy"))
        assertTrue(src.contains("EcoModePolicy.canSleep("))
        assertTrue(src.contains("EcoModePolicy.SLEEP_AFTER_MS"))
        assertTrue(src.contains("handler.postDelayed(sleepRunnable, EcoModePolicy.SLEEP_AFTER_MS)"))
        assertTrue(src.contains("EcoModePolicy.screenBrightness(ecoOn = eco, sleeping = sleeping, lowBattery = lowBatteryActive)"))
        assertTrue("슬립 중 탭 즉시 깨기", src.contains("if (sleeping) touchHudActivity()"))
        assertTrue("새 자막 즉시 깨기", src.contains("touchHudActivity()"))
        assertTrue("TTS·통역 대기(잠금)·안내·종료 중 슬립 금지", src.contains("locked = state.status?.locked ?: false"))
        assertTrue(src.contains("hasNotice = state.noticeForHud().isNotBlank()"))
        assertTrue(src.contains("closing = state.closingMessage.isNotBlank()"))
        assertTrue("저전력 15% 우선 유지", src.contains("lowBatteryActive = true"))
    }

    @Test fun `HudActivity v1_4 - 20분 휴식 배지 2_5초 표시 · 배터리 절약 밝기 적용`() {
        val src = glassesSrc("HudActivity.kt")
        assertTrue(src.contains("if (status.rest) {"))
        assertTrue(src.contains("EcoModePolicy.REST_BADGE_LINE"))
        assertTrue(src.contains("handler.postDelayed(clearStatusRunnable, EcoModePolicy.REST_BADGE_MS)"))
        assertTrue(src.contains("applyBrightness()"))
        assertTrue("자막 삭제 뒤 슬립 예약", src.contains("hudView.state = hudView.state.cleared()\n        lastHudActivityAt = SystemClock.elapsedRealtime()\n        scheduleSleep()"))
    }

    @Test fun `HudActivity v1_4 - 무음 대기 문구는 상태줄로 표시 · 수신기·핸들러 해제 유지`() {
        val src = glassesSrc("HudActivity.kt")
        // 상태 text 가 비어 있지 않으면 8초 유지(대기 문구 포함)
        assertTrue(src.contains("if (status.text.isNotBlank()) {"))
        assertTrue(src.contains("unregisterReceiver(doubleBackReceiver)"))
        assertTrue(src.contains("unregisterReceiver(batteryReceiver)"))
        assertTrue(src.contains("handler.removeCallbacksAndMessages(null)"))
        assertTrue(src.contains("micRecorder.stop()"))
        assertTrue(src.contains("btClient.stop()"))
        // 원문 로그 금지 유지
        assertFalse(src.contains("message.main.take"))
    }
}
