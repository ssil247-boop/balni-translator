package com.balni.translator.glasses

import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.hud.HudRegion
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.MicChunk
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TapMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GlassesHudTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path (cwd=${File(".").absolutePath})")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `HudState - 자막·상태·배터리·키 스트립 유지`() {
        var s = HudState(btConnected = true)
        s = s.withSubtitle(SubtitleMessage(main = "게이트는 12번입니다", mode = HudMode.OTHER_KO, strip = "Gate 12 · 14:30", turn = "other", mic = "폰"))
        assertTrue(s.hasSubtitle)
        assertEquals("Gate 12 · 14:30", s.stripForHud())
        s = s.withStatus(StatusMessage(text = "상대 말 번역", connected = true, batteryPercent = 80, micOn = true, turn = "me", locked = false))
        assertEquals("me", s.status!!.turn)
        s = s.withBattery(64)
        assertEquals(64, s.effectiveStatus()!!.batteryPercent)
        assertTrue(s.effectiveStatus()!!.micOn)
        // 자막이 지워져도 키 스트립은 사용자가 확인할 때까지 남는다
        s = s.cleared()
        assertFalse(s.hasSubtitle)
        assertEquals("Gate 12 · 14:30", s.stripForHud())
        s = s.confirmStrip()
        assertEquals("", s.stripForHud())
        assertEquals("", s.noticeForHud())
    }

    @Test fun `HudState - 연결 끊기면 마이크 표시도 꺼진다`() {
        val s = HudState(
            status = StatusMessage(connected = true, micOn = true, turn = "me"),
            btConnected = false,
            batteryPercent = 33
        )
        val eff = s.effectiveStatus()!!
        assertFalse(eff.connected)
        assertFalse("연결이 없으면 마이크 켜짐 표시도 꺼진다", eff.micOn)
        assertEquals(33, eff.batteryPercent)
    }

    @Test fun `HudState - 안내 우선순위 자막 notice statusText (v1_2 자막 중에도 유지)`() {
        var s = HudState(notice = "업데이트 중")
        assertEquals("업데이트 중", s.noticeForHud())
        // v1.2 P1-08: 자막이 있어도 안내를 보여 준다
        s = s.withSubtitle(SubtitleMessage(main = "안녕하세요"))
        assertEquals("업데이트 중", s.noticeForHud())
        // 빈 text 의 status 는 notice 를 지우지 않는다
        s = s.withStatus(StatusMessage(connected = true, text = "", batteryPercent = 70, micOn = true))
        assertEquals("업데이트 중", s.noticeForHud())
        s = s.withStatus(StatusMessage(connected = true, text = "오프라인", batteryPercent = 70, micOn = true))
        assertEquals("업데이트 중", s.noticeForHud())
        assertEquals("오프라인", s.copy(notice = "").noticeForHud())
        s = s.cleared()
        assertEquals("", s.noticeForHud())
        s = s.withStatusText("연결됨")
        assertEquals("연결됨", s.noticeForHud())
        // 터치 잠금 안내가 최우선
        assertEquals("🔒 터치 잠금 — 길게 두 번으로 해제", s.withTouchLocked(true).noticeForHud())
        // v1.2 P2-08: 확인(1탭) 하면 자막에 붙은 스트립도 함께 지운다
        val withSub = HudState().withSubtitle(SubtitleMessage(main = "가", strip = "Gate 12"))
        assertEquals("", withSub.confirmStrip().stripForHud())
    }

    @Test fun `안경 HUD 프레임 - 실제 상태 12종 겹침 0건`() {
        val states = listOf(
            HudState(),
            HudState(btConnected = true, notice = "안경 앱 업데이트 중 42%"),
            HudState(btConnected = true, subtitle = SubtitleMessage(main = "게이트 12번은 어디에 있나요?", original = "Where is Gate 12?", badge = "[EN → KO] 상대 말", strip = "Gate 12", turn = "other", mic = "폰"), status = StatusMessage(connected = true, micOn = true, turn = "other"), batteryPercent = 82),
            HudState(btConnected = true, subtitle = SubtitleMessage(mode = HudMode.MY_PRON, main = "웨어 이즈 더 게이트 트웰브?", original = "Where is Gate 12?", badge = "[KO → EN] 내 말 · 한글 발음", state = "읽는 중 · 마이크 꺼짐 — 안경 1탭 = 재개", strip = "Gate 12 · 14:30", turn = "me", mic = "안경", urgent = false), status = StatusMessage(connected = true, batteryPercent = 55, micOn = true, turn = "me", locked = true), batteryPercent = 55),
            HudState(btConnected = true, subtitle = SubtitleMessage(main = "지금 당장 구급차를 불러 주세요. 아버지가 가슴 통증을 느끼고 숨을 쉬지 못하고 있어요. 빨리 도와주세요.", urgent = true, strip = "119", badge = "[EN → KO] 상대 말 1/2", pages = 2, page = 1), batteryPercent = 12),
            HudState(btConnected = true, subtitle = SubtitleMessage(main = "가나다라마바사아자차카타파하".repeat(4), badge = "1/2", pages = 2, page = 1), batteryPercent = 100),
            HudState(btConnected = true, subtitle = SubtitleMessage(main = "🙋‍♀️👨‍👩‍👧‍👦 ✈️ 여권과 탑승권을 보여 주세요 🎫", original = "Passport and boarding pass", strip = "Gate A12 · 09:05"), batteryPercent = 5),
            HudState(btConnected = false, subtitle = SubtitleMessage(main = "연결이 끊겨도 마지막 자막은 보인다"), status = StatusMessage(connected = false)),
            HudState(btConnected = true, closingMessage = "Balni 양방향 통역을 종료합니다"),
            HudState(btConnected = true, subtitle = SubtitleMessage(main = "Total is ₩65,000 at Gate 12 at 14:30", original = "총 65,000원, 14:30 게이트 12", strip = "₩65,000 · 14:30 · Gate 12"), batteryPercent = 77),
            HudState(btConnected = true, subtitle = SubtitleMessage(main = "駅はどこですか。東京駅までいくらですか。", original = "역은 어디예요? 도쿄역까지 얼마예요?", badge = "[JA → KO] 상대 말"), batteryPercent = 48),
            HudState(btConnected = true, subtitle = SubtitleMessage(main = "我们今天晚上七点见，请带好护照。", original = "오늘 저녁 7시에 만나요. 여권 챙기세요.", badge = "[ZH → KO] 상대 말", strip = "19:00 · 여권"), batteryPercent = 31)
        )
        for (st in states) {
            val frame = HudLayoutEngine.build(
                subtitle = st.subtitle,
                status = st.effectiveStatus(),
                notice = st.noticeForHud(),
                connected = st.btConnected,
                batteryPercent = st.batteryPercent,
                micLabel = st.subtitle?.mic ?: "폰",
                stripText = st.stripForHud(),
                closingMessage = st.closingMessage
            )
            val findings = HudOverlapChecker.check(frame)
            assertTrue("겹침/이탈 ${findings.size}건: $findings", findings.isEmpty())
            assertTrue(frame.texts.filter { it.region == HudRegion.MAIN }.all { it.bottom <= frame.mainRegionBottom + 0.5f })
            assertTrue(frame.texts.filter { it.region == HudRegion.BOTTOM }.all { it.top >= frame.bottomStripTop - 0.5f })
        }
    }

    @Test fun `BluetoothClient - 본드 검증 · secure 우선 · synchronized writer · 64KB 줄`() {
        val src = glassesSrc("BluetoothClient.kt")
        assertTrue("본드 검증", src.contains("it.bondState == BluetoothDevice.BOND_BONDED"))
        val secureIdx = src.indexOf("createRfcommSocketToServiceRecord")
        val insecureIdx = src.indexOf("createInsecureRfcommSocketToServiceRecord")
        val channelIdx = src.indexOf("createRfcommSocket\", Int::class.javaPrimitiveType")
        assertTrue("secure 우선", secureIdx in 0 until insecureIdx)
        assertTrue("insecure → 채널1 폴백", insecureIdx < channelIdx)
        assertTrue("writer synchronized", src.contains("synchronized(w)"))
        assertTrue("줄 길이 제한 64KB", src.contains("MAX_LINE_CHARS = 65_536"))
        assertTrue("mic_req 처리", src.contains("Protocol.MessageType.MIC_REQ"))
        assertTrue("mic_chunk 전송", src.contains("sendMicChunk"))
        assertTrue("apk 펌업 수신", src.contains("MessageType.APK_START") && src.contains("MessageType.APK_END"))
        assertTrue("SHA-256 검증", src.contains("ReleaseManifest.sha256Matches"))
        assertTrue("hello + version_info 전송", src.contains("sendHello()") && src.contains("sendVersionInfo()"))
        // 로그에 발화 원문을 남기지 않는다
        assertFalse(Regex("Log\\.[dwei]\\([^\\n]*(message\\.main|subtitle\\.main)").containsMatchIn(src))
    }

    @Test fun `HudActivity - 탭 매핑 · 길게 상대 말 · 두 번 탭 또는 ENTER 종료 · 마이크 권한`() {
        val src = glassesSrc("HudActivity.kt")
        assertTrue(src.contains("TapMessage.KIND_NEXT"))
        // v1.3: 키 스트립 확인은 1탭 전환(KIND_TOGGLE) 때 폰이 함께 처리 — 구버전 안경의 KIND_CONFIRM 은 폰이 계속 받는다
        assertTrue(src.contains("TapMessage.KIND_TOGGLE"))
        assertTrue(src.contains("TapMessage.KIND_RESUME"))
        assertTrue(src.contains("hudView.onLongPress"))
        assertTrue(src.contains("sendLongPress()"))
        assertTrue(src.contains("hudView.onDoubleTap = { requestExit() }"))
        assertTrue(src.contains("private fun requestExit()"))
        assertTrue(src.contains("KeyEvent.KEYCODE_ENTER"))
        assertTrue(src.contains("ROKID_DOUBLE_BACK_ACTION"))
        assertTrue(src.contains("Manifest.permission.RECORD_AUDIO"))
        assertTrue(src.contains("handleMicRequest"))
        assertTrue(src.contains("ACTION_BATTERY_CHANGED"))
        assertTrue(src.contains("micRecorder.stop()"))
        assertTrue(src.contains("goFullscreen()"))
        // v1.6: 답장 스피커 버튼(KIND_SPEAK) · 1탭 화자 전환 · 잠금 중 2페이지 next 우선 · 터치 잠금(길게 2번) · 저전력 경고 · 원문 로그 금지
        assertTrue(src.contains("TapMessage.KIND_SPEAK"))
        assertTrue(src.contains("withReplySelected"))
        assertTrue(src.contains("touchLocked"))
        assertTrue(src.contains("lastLongPressAt"))
        assertTrue(src.contains("lowBatteryWarned"))
        assertTrue(src.contains("pct <= 15"))
        // v1.3 ④: 2페이지 next → 잠금 재개 → 일반 1탭 나↔상대 전환(KIND_TOGGLE) 순서
        val nextIdx = src.indexOf("sub != null && sub.pages > 1 && sub.page < sub.pages")
        val resumeIdx = src.indexOf("state.status?.locked == true")
        val toggleIdx = src.indexOf("TapMessage.KIND_TOGGLE")
        assertTrue("2페이지 next 가 먼저", nextIdx in 0 until resumeIdx)
        assertTrue("잠금 재개가 토글보다 먼저", resumeIdx in 0 until toggleIdx)
        assertTrue("v1.3 안경 1탭 = 나↔상대 전환", src.contains("TapMessage.KIND_TOGGLE"))
        assertTrue("v1.3 답장 표시 중 길게 = 직접 말하기", src.contains("TapMessage.KIND_ME"))
        assertTrue("v1.3 답장 picked 강조용", src.contains("state.replyPicked()"))
        assertFalse("자막 원문을 로그에 남기지 않는다", src.contains("message.main.take"))
        assertTrue(src.contains("message.main.length}자"))
    }

    @Test fun `GlassesMicRecorder - 16kHz 모노 100ms 조각 · 즉시 반납`() {
        val src = glassesSrc("GlassesMicRecorder.kt")
        assertTrue(src.contains("SAMPLE_RATE = 16000"))
        assertTrue(src.contains("CHUNK_BYTES = 3200"))
        assertTrue(src.contains("CHANNEL_IN_MONO"))
        assertTrue(src.contains("ENCODING_PCM_16BIT"))
        assertTrue(src.contains("Base64.NO_WRAP"))
        assertTrue(src.contains("sendMicStart"))
        assertTrue(src.contains("sendMicStop"))
        assertTrue(src.contains("rec.release()"))
        assertTrue(src.contains("실기기 미확인"))
    }

    @Test fun `HudView - shared 레이아웃 엔진 그대로 그리고 #00FF66 녹색`() {
        val src = glassesSrc("HudView.kt")
        assertTrue(src.contains("HudLayoutEngine.build("))
        assertTrue(src.contains("HudAlign.LEFT -> Paint.Align.LEFT"))
        assertTrue(src.contains("boxFillPaint"))
        assertTrue(src.contains("state.effectiveStatus()"))
        assertTrue(src.contains("state.stripForHud()"))
        assertTrue(src.contains("state.noticeForHud()"))
        val layout = projectFile("glasses", "src/main/res/layout/activity_hud.xml").readText()
        assertTrue(layout.contains("com.balni.translator.glasses.HudView"))
        // v1.7-HUD-BG-BLACK-CLEAR-01: 레이아웃 바탕 채움 제거(투명) · 창 바탕(#000000 = 안경 투명)은 themes.xml 이 담당
        assertTrue(layout.contains("@android:color/transparent"))
        assertTrue(!layout.contains("android:background=\"#000000\""))
        val strings = projectFile("glasses", "src/main/res/values/strings.xml").readText()
        assertTrue(strings.contains("Balni 통역 HUD"))
    }

    @Test fun `안경 SPP 프로토콜 왕복 - 자막 · 마이크 조각 · 터치`() {
        val sub = SubtitleMessage(id = "s", mode = HudMode.MY_PRON, main = "웨어 이즈 게이트 트웰브?", original = "Where is gate 12?", badge = "[KO → EN] 내 말", strip = "Gate 12", turn = "me", mic = "안경", urgent = true, page = 1, pages = 2)
        assertEquals(sub, TranslatorCodec.decodeSubtitle(TranslatorCodec.encodeSubtitle(sub)))
        val chunk = MicChunk(seq = 3, sampleRate = 16000, data = "AAAA", final = false)
        assertEquals(chunk, TranslatorCodec.decodeMicChunk(TranslatorCodec.encodeMicChunk(chunk)))
        assertEquals(TapMessage.KIND_CONFIRM, TranslatorCodec.decodeTap(TranslatorCodec.encodeTap(TapMessage.KIND_CONFIRM))!!.kind)
        assertEquals(Protocol.MessageType.MIC_REQ, TranslatorCodec.typeOf(TranslatorCodec.encodeMicRequest(true)))
    }
}
