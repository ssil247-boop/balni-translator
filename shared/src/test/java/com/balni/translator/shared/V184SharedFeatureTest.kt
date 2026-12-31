package com.balni.translator.shared

import com.balni.translator.shared.v18.LiveEndpointPolicy
import com.balni.translator.shared.v18.LiveProtocol
import com.balni.translator.shared.v18.WebSocketFrameCodec
import com.balni.translator.shared.v184.HudPeriodicRedrawPolicy
import com.balni.translator.shared.v184.LiveSetupOrderPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.8.4 (`versionCode 17`) 공용 정책 —
 *  ① `v1.8.4-LIVE-SETUP-FIRST-GATE-01`: Gemini Live 첫 프레임은 반드시 `setup`(0x81·마스킹·최상위 키 setup),
 *     `running && setupSent && setupComplete` 전에는 오디오 전송 0건
 *  ② `v1.8.4-GLASSES-PERIODIC-REDRAW-01`: 안경 HudView 주기 갱신 정책(500~1000ms·붙어 있고 잠들지 않았을 때만)
 */
class V184SharedFeatureTest {

    private fun setupFrame(targetLang: String = "en"): ByteArray =
        WebSocketFrameCodec.encodeClientFrame(
            WebSocketFrameCodec.OP_TEXT,
            LiveProtocol.buildSetupMessage(targetLang, "ko").toByteArray(Charsets.UTF_8),
            byteArrayOf(0x12, 0x34, 0x56, 0x78)
        )

    // ── ① setup 첫 프레임 바이트 레벨 검증 ────────────────────────

    @Test fun `v1_8_4 setup 첫 프레임 - 첫 바이트 0x81 · 마스킹 비트 0x80 · 언마스크 JSON 최상위 키가 정확히 setup`() {
        val frame = setupFrame("en")
        assertEquals("첫 바이트 FIN|OP_TEXT = 0x81", 0x81, frame[0].toInt() and 0xFF)
        assertTrue("마스킹 비트(0x80) 켜짐", (frame[1].toInt() and 0x80) != 0)

        val inspected = LiveSetupOrderPolicy.inspectClientFrame(frame)
        assertTrue(inspected.isFinText)
        assertTrue(inspected.maskBitSet)
        assertEquals("최상위 키는 정확히 setup 하나", listOf("setup"), inspected.topLevelKeys)
        assertTrue(inspected.isSetupMessage)
        assertTrue("유효한 setup 첫 프레임", inspected.isValidSetupFirstFrame)
        assertTrue(LiveSetupOrderPolicy.isValidSetupFirstFrame(frame))

        // 언마스크한 payload 는 LiveProtocol 이 만든 setup JSON 과 바이트 단위로 같다
        val expectedJson = LiveProtocol.buildSetupMessage("en", "ko")
        assertEquals(expectedJson, String(inspected.payload, Charsets.UTF_8))
        assertEquals(expectedJson, inspected.json)
        assertTrue("setup 안에 model 이 있다", inspected.json.contains("\"model\":\"models/${LiveEndpointPolicy.MODEL}\""))
        assertFalse("setup 첫 프레임에 realtimeInput 이 없다", inspected.json.contains("realtimeInput"))
    }

    @Test fun `v1_8_4 setup 첫 프레임 - 재개(resume) setup 도 최상위 키 setup · 길이 126 확장 헤더 프레임도 통과`() {
        val resumeJson = LiveProtocol.buildResumeSetupMessage("ja", "resume-handle-abc", "ko")
        val payload = resumeJson.toByteArray(Charsets.UTF_8)
        assertTrue("setup JSON 은 126바이트 이상(확장 길이 헤더)", payload.size >= 126)
        val frame = WebSocketFrameCodec.encodeClientFrame(
            WebSocketFrameCodec.OP_TEXT, payload, byteArrayOf(0x0A, 0x0B, 0x0C, 0x0D)
        )
        assertEquals(0x81, frame[0].toInt() and 0xFF)
        assertEquals("확장 길이 표시 126", 126, frame[1].toInt() and 0x7F)
        assertTrue((frame[1].toInt() and 0x80) != 0)
        val inspected = LiveSetupOrderPolicy.inspectClientFrame(frame)
        assertEquals(listOf("setup"), inspected.topLevelKeys)
        assertEquals(resumeJson, inspected.json)
        assertTrue(inspected.isValidSetupFirstFrame)
        assertTrue("재개 핸들이 setup 안에 들어 있다", inspected.json.contains("sessionResumption"))
    }

    @Test fun `v1_8_4 setup 첫 프레임 - 잘못된 프레임은 거부(다른 opcode · 마스킹 없음 · 최상위 키가 setup 이 아님)`() {
        val payload = LiveProtocol.buildSetupMessage("en", "ko").toByteArray(Charsets.UTF_8)
        val mask = byteArrayOf(1, 2, 3, 4)

        // 첫 바이트가 OP_BINARY(0x82) 이면 거부
        val binary = WebSocketFrameCodec.encodeClientFrame(WebSocketFrameCodec.OP_BINARY, payload, mask)
        assertEquals(0x82, binary[0].toInt() and 0xFF)
        assertFalse(LiveSetupOrderPolicy.isValidSetupFirstFrame(binary))

        // 마스킹 비트가 꺼진 프레임(서버→클라이언트 형식, 확장 길이 126) 거부
        val unmasked = byteArrayOf(0x81.toByte(), 126, ((payload.size ushr 8) and 0xFF).toByte(), (payload.size and 0xFF).toByte()) + payload
        val unmaskedInspect = LiveSetupOrderPolicy.inspectClientFrame(unmasked)
        assertFalse(unmaskedInspect.maskBitSet)
        assertEquals(listOf("setup"), unmaskedInspect.topLevelKeys)
        assertFalse(LiveSetupOrderPolicy.isValidSetupFirstFrame(unmasked))

        // 마스킹 없이 짧은 길이 헤더(126 미만)로 만든 프레임도 거부
        val shortJson = "{\"setup\":{}}"
        val plain = byteArrayOf(0x81.toByte(), shortJson.length.toByte()) + shortJson.toByteArray(Charsets.UTF_8)
        val plainInspect = LiveSetupOrderPolicy.inspectClientFrame(plain)
        assertFalse(plainInspect.maskBitSet)
        assertFalse(LiveSetupOrderPolicy.isValidSetupFirstFrame(plain))

        // 최상위 키가 setup 이 아닌 오디오 메시지 거부
        val audioJson = LiveProtocol.buildAudioMessage("AAAA")
        val audio = WebSocketFrameCodec.encodeClientFrame(WebSocketFrameCodec.OP_TEXT, audioJson.toByteArray(Charsets.UTF_8), mask)
        assertEquals(0x81, audio[0].toInt() and 0xFF)
        val audioInspect = LiveSetupOrderPolicy.inspectClientFrame(audio)
        assertTrue(audioInspect.maskBitSet)
        assertEquals(listOf("realtimeInput"), audioInspect.topLevelKeys)
        assertFalse(LiveSetupOrderPolicy.isValidSetupFirstFrame(audio))

        // 최상위 키가 setup 을 포함하되 정확히 setup 이 아니면 거부(예: {"setup":{},"realtimeInput":{}})
        val extra = "{\"setup\":{},\"realtimeInput\":{}}".toByteArray(Charsets.UTF_8)
        val extraFrame = WebSocketFrameCodec.encodeClientFrame(WebSocketFrameCodec.OP_TEXT, extra, mask)
        assertFalse(LiveSetupOrderPolicy.isValidSetupFirstFrame(extraFrame))

        // 너무 짧은·깨진 바이트
        assertFalse(LiveSetupOrderPolicy.isValidSetupFirstFrame(ByteArray(0)))
        assertFalse(LiveSetupOrderPolicy.isValidSetupFirstFrame(byteArrayOf(0x81.toByte())))
    }

    // ── ① setup 게이트: setupSent/setupComplete 전에는 오디오 0건 ──

    @Test fun `v1_8_4 canSendAudio - running_setupSent_setupComplete 셋 다 true 일 때만 허용`() {
        assertTrue(LiveSetupOrderPolicy.canSendAudio(running = true, setupSent = true, setupComplete = true))
        // 하나라도 false 면 0건
        assertFalse("setup 쓰기 전(setupSent=false) — 1007 원인", LiveSetupOrderPolicy.canSendAudio(true, false, false))
        assertFalse("setup 썼지만 setupComplete 전", LiveSetupOrderPolicy.canSendAudio(true, true, false))
        assertFalse("setupComplete 만 먼저 true 일 수 없음", LiveSetupOrderPolicy.canSendAudio(true, false, true))
        assertFalse("running=false", LiveSetupOrderPolicy.canSendAudio(false, true, true))
        assertFalse(LiveSetupOrderPolicy.canSendAudio(false, false, false))
        assertFalse(LiveSetupOrderPolicy.canSendAudio(true, false, true))
        assertFalse(LiveSetupOrderPolicy.canSendAudio(false, true, false))
    }

    @Test fun `v1_8_4 User-Agent 1_8_4`() {
        assertEquals("BalniTranslator/1.8.8", LiveEndpointPolicy.USER_AGENT)
        val req = LiveEndpointPolicy.buildUpgradeRequest("dummy-key", "dGhlIHNhbXBsZSBub25jZQ==")
        assertTrue(req.contains("User-Agent: BalniTranslator/1.8.8\r\n"))
    }

    // ── ② 안경 주기 갱신 정책 ─────────────────────────────────────

    @Test fun `v1_8_4 HudPeriodicRedrawPolicy - 간격 500~1000ms · 붙어 있고 허용일 때만 다시 그린다`() {
        assertTrue(HudPeriodicRedrawPolicy.INTERVAL_MS in HudPeriodicRedrawPolicy.MIN_INTERVAL_MS..HudPeriodicRedrawPolicy.MAX_INTERVAL_MS)
        assertEquals(500L, HudPeriodicRedrawPolicy.MIN_INTERVAL_MS)
        assertEquals(1000L, HudPeriodicRedrawPolicy.MAX_INTERVAL_MS)
        assertEquals(HudPeriodicRedrawPolicy.INTERVAL_MS, HudPeriodicRedrawPolicy.nextDelayMs())

        assertTrue(HudPeriodicRedrawPolicy.shouldRedraw(attached = true, allowed = true) == HudPeriodicRedrawPolicy.ENABLED)
        assertFalse("화면에 붙기 전", HudPeriodicRedrawPolicy.shouldRedraw(false, true))
        assertFalse("잠들었거나 화면이 가려짐", HudPeriodicRedrawPolicy.shouldRedraw(true, false))
        assertFalse(HudPeriodicRedrawPolicy.shouldRedraw(false, false))
    }
}
