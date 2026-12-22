package com.balni.translator.glasses

import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 안경 앱 v1.2 — 터치 복구(P0-04) · 배터리 보고/오래됨 · 밝기 원복 · notice 표시 · 이어폰 TTS/이어듣기 표시 */
class V12GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `HudView P0_04 - 터치 DOWN 소비(onDown true · isClickable) · 밑줄 제거`() {
        val src = glassesSrc("HudView.kt")
        assertTrue(src.contains("override fun onDown(e: MotionEvent): Boolean = true"))
        assertTrue(src.contains("isClickable = true"))
        assertTrue(src.contains("isUnderlineText = false"))
        assertTrue("자동 이어듣기 상태 전달", src.contains("autoContinue = state.status?.autoContinue == true"))
        assertTrue("이어폰 TTS 상태 전달", src.contains("earbudTts = state.status?.earbudTts == true"))
    }

    @Test fun `HudActivity - 배터리 5분 오래됨 · 저전력 밝기 원복 · 안경 배터리 폰 보고`() {
        val src = glassesSrc("HudActivity.kt")
        assertTrue(src.contains("BATTERY_STALE_MS = 300_000L"))
        assertTrue(src.contains("batteryStaleCheck"))
        assertTrue(src.contains("withBattery(-1)"))
        assertTrue("저전력 해제 시 밝기 원복", src.contains("BRIGHTNESS_OVERRIDE_NONE"))
        assertTrue(src.contains("sendBatteryThrottled"))
        assertTrue(src.contains("btClient.sendBattery("))
    }

    @Test fun `BluetoothClient - battery 메시지 전송`() {
        val src = glassesSrc("BluetoothClient.kt")
        assertTrue(src.contains("fun sendBattery(percent: Int): Boolean = send(TranslatorCodec.encodeBattery(percent))"))
        val json = TranslatorCodec.encodeBattery(82)
        assertEquals(Protocol.MessageType.BATTERY, TranslatorCodec.typeOf(json))
        assertEquals(82, TranslatorCodec.decodeBattery(json))
    }

    @Test fun `HudState 프레임 - 자막 중 notice · 3초 이어듣기와 이어폰 TTS 상태줄 모두 겹침 0px`() {
        val state = HudState(
            btConnected = true,
            subtitle = SubtitleMessage(main = "예약하셨나요?", badge = "[EN → KO] 상대 말", strip = "19:00", turn = "other", mic = "폰"),
            status = StatusMessage(connected = true, batteryPercent = 78, micOn = true, turn = "other", autoContinue = true, earbudTts = true),
            notice = "인터넷이 없어요 — 폰 안 번역으로 계속해요",
            batteryPercent = 78
        )
        val frame = HudLayoutEngine.build(
            subtitle = state.subtitle,
            status = state.effectiveStatus(),
            notice = state.noticeForHud(),
            connected = state.btConnected,
            batteryPercent = state.batteryPercent,
            micLabel = "폰",
            stripText = state.stripForHud(),
            autoContinue = state.status?.autoContinue == true,
            earbudTts = state.status?.earbudTts == true
        )
        val findings = HudOverlapChecker.check(frame)
        assertTrue("겹침 ${findings.size}건: $findings", findings.isEmpty())
        assertTrue(frame.texts.any { it.text.contains("인터넷이 없어요") })
        assertTrue(frame.texts.any { it.text == "78%" })
        assertTrue(frame.texts.any { it.text.contains("3초 이어듣기 대기") && it.text.contains("이어폰 TTS") })
    }

    @Test fun `GlassesMicRecorder - stop 에서 UI 스레드 join 제거(P2_15)`() {
        val src = glassesSrc("GlassesMicRecorder.kt")
        assertTrue(src.contains("Thread { try { t.join(400) }"))
    }
}
