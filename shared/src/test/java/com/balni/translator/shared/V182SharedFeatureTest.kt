package com.balni.translator.shared

import com.balni.translator.shared.turn.HudSendThrottle
import com.balni.translator.shared.v18.LiveEndpointPolicy
import com.balni.translator.shared.v18.LiveSessionPolicy
import com.balni.translator.shared.v182.HudOpaqueBlackPolicy
import com.balni.translator.shared.v182.LiveLowLatencyPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.MalformedURLException
import java.net.URL

/**
 * v1.8.2 (`versionCode 15`) 공용 정책 —
 *  ① `v1.8.2-GEMINI-LIVE-WSS-URL-FIX-01`: `wss://` 는 `java.net.URI` 로만 파싱(URL 은 MalformedURLException) · 업그레이드 요청 전문 · 예외 이유
 *  ② `v1.8.2-LIVE-AUDIO-LOW-LATENCY-01`: 출력 버퍼 200ms → 83ms · 부분 자막 스로틀 80ms · 남은 시간(remainingMs)
 *  ③ `v1.8.2-GLASSES-BG-HARD-BLACK-01`: 순검정(alpha=255) 계약
 */
class V182SharedFeatureTest {

    // ── ① WSS URL/URI ─────────────────────────────────────────────

    @Test fun `v1_8_2 WSS 원인 재현 - java_net_URL 은 wss 를 거부하고 URI 파싱은 호스트_포트_경로를 읽는다`() {
        // 원인: java.net.URL 은 wss:// 프로토콜을 모른다 (unknown protocol: wss)
        var urlFailed = false
        try {
            URL(LiveEndpointPolicy.WS_ENDPOINT)
        } catch (e: MalformedURLException) {
            urlFailed = true
            assertTrue("원인 메시지", e.message.orEmpty().contains("wss"))
        }
        assertTrue("java.net.URL 은 wss:// 에서 MalformedURLException 을 던진다", urlFailed)

        // 수정: java.net.URI 파싱은 스킴·호스트·포트·경로를 그대로 읽는다
        val ep = LiveEndpointPolicy.parseEndpoint()
        assertEquals("wss", ep.scheme)
        assertEquals("generativelanguage.googleapis.com", ep.host)
        assertEquals(443, ep.port)
        assertTrue(ep.path.startsWith("/ws/google.ai.generativelanguage.v1beta"))
        assertTrue(ep.path.endsWith("BidiGenerateContent"))
        assertEquals(LiveEndpointPolicy.HOST, ep.host)
        // 포트 없는 URI 기본값 · 다른 스킴
        assertEquals(443, LiveEndpointPolicy.defaultPort("wss"))
        assertEquals(80, LiveEndpointPolicy.defaultPort("ws"))
        val custom = LiveEndpointPolicy.parseEndpoint("wss://example.com:8443/a/b?x=1")
        assertEquals("example.com", custom.host)
        assertEquals(8443, custom.port)
        assertEquals("/a/b", custom.path)
    }

    @Test fun `v1_8_2 업그레이드 요청 전문 - RFC6455 헤더·BidiGenerateContent 경로·키는 헤더로만·Origin 없음`() {
        val req = LiveEndpointPolicy.buildUpgradeRequest("secret-key", "dGhlIHNhbXBsZSBub25jZQ==")
        val lines = req.split("\r\n")
        val path = LiveEndpointPolicy.parseEndpoint().path
        assertEquals("GET $path HTTP/1.1", lines[0])
        assertFalse("첫 줄에 키 없음", lines[0].contains("secret-key"))
        assertTrue(req.endsWith("\r\n\r\n"))
        assertTrue(req.contains("Host: generativelanguage.googleapis.com\r\n"))
        assertTrue(req.contains("Upgrade: websocket\r\n"))
        assertTrue(req.contains("Connection: Upgrade\r\n"))
        assertTrue(req.contains("Sec-WebSocket-Version: 13\r\n"))
        assertTrue(req.contains("Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n"))
        assertTrue(req.contains("x-goog-api-key: secret-key\r\n"))
        assertTrue(req.contains("User-Agent: BalniTranslator/1.8.5\r\n"))
        assertFalse("Origin 헤더는 필요 없다", req.contains("Origin:"))
        // 키가 든 헤더는 정확히 한 줄뿐
        assertEquals(1, req.split("\r\n").count { it.startsWith("x-goog-api-key:") })
        // 업그레이드 응답 코드 판정
        assertEquals(101, LiveEndpointPolicy.httpStatusOf("HTTP/1.1 101 Switching Protocols"))
        assertEquals(403, LiveEndpointPolicy.httpStatusOf("HTTP/1.1 403 Forbidden"))
        assertEquals(0, LiveEndpointPolicy.httpStatusOf("garbage"))
        assertTrue(LiveEndpointPolicy.isUpgradeAccepted("HTTP/1.1 101 Switching Protocols"))
        assertFalse(LiveEndpointPolicy.isUpgradeAccepted("HTTP/1.1 200 OK"))
        assertFalse(LiveEndpointPolicy.isUpgradeAccepted("HTTP/1.1 1010 Nope"))
    }

    @Test fun `v1_8_2 연결 예외 이유 - 전송 계층 오류(code 0)는 삼키지 않고 이유를 안내 줄에 남긴다`() {
        val msg = LiveSessionPolicy.exceptionMessage(MalformedURLException("unknown protocol: wss"))
        assertEquals("Live 연결 예외: MalformedURLException", msg)
        assertEquals("Live 연결 예외: SSLHandshakeException", LiveSessionPolicy.exceptionMessage(javax.net.ssl.SSLHandshakeException("x")))
        assertTrue(LiveSessionPolicy.isTransportError(0))
        assertFalse(LiveSessionPolicy.isTransportError(400))
        assertFalse(LiveSessionPolicy.isTransportError(429))
        // 안내 줄에 넣을 짧은 이유 — 예외 이름만(REASON_MAX 160자 안에 통째로)
        assertEquals("MalformedURLException", LiveSessionPolicy.transportErrorReason(msg))
        assertEquals("전송 오류", LiveSessionPolicy.transportErrorReason("  "))
        assertEquals("SSLHandshakeException", LiveSessionPolicy.transportErrorReason("Live 연결 예외: SSLHandshakeException"))
        // 재연결 안내 줄에도 사유를 붙인다
        val rn = LiveSessionPolicy.reconnectingNotice("Live 연결 예외: MalformedURLException")
        assertTrue(rn.startsWith(LiveSessionPolicy.RECONNECTING_NOTICE + " ("))
        assertTrue("사유 앞부분이 안내 줄에 보인다", rn.contains("Live 연결 예외:") && rn.length <= LiveSessionPolicy.RECONNECTING_NOTICE.length + 3 + LiveSessionPolicy.REASON_MAX)
        assertEquals(LiveSessionPolicy.RECONNECTING_NOTICE, LiveSessionPolicy.reconnectingNotice("  "))
        // 사유가 길면 REASON_MAX(160자 · v1.8.3에서 24→160 확대) 로 자른다
        val long = "X".repeat(400)
        assertEquals(LiveSessionPolicy.RECONNECTING_NOTICE + " (" + "X".repeat(LiveSessionPolicy.REASON_MAX) + ")", LiveSessionPolicy.reconnectingNotice(long))
        val fb = LiveSessionPolicy.fallbackNoticeForReason("MalformedURLException: unknown protocol: wss")
        assertTrue("폴백 안내에 예외 이름", fb.contains("MalformedURLException"))
        assertTrue("사유는 REASON_MAX 로 자른다", fb.endsWith("(" + "MalformedURLException: unknown protocol: wss".take(LiveSessionPolicy.REASON_MAX) + ")"))
        // 전송 계층 오류는 즉시 폴백 대상이 아니다(재연결 뒤 폴백)
        assertFalse(LiveSessionPolicy.shouldFallbackOnError(0))
    }

    // ── ② 저지연 ─────────────────────────────────────────────────

    @Test fun `v1_8_2 Live 출력 버퍼 - 200ms(9600B) 에서 83ms(4000B) 로 줄이고 기기 최소 버퍼보다 작게 잡지 않는다`() {
        assertEquals(4_000, LiveLowLatencyPolicy.targetBufferBytes(24_000))
        assertEquals(83, LiveLowLatencyPolicy.bufferMs(24_000, 4_000))
        assertTrue("목표 버퍼 100ms 이하", LiveLowLatencyPolicy.bufferMs(24_000, LiveLowLatencyPolicy.targetBufferBytes(24_000)) <= LiveLowLatencyPolicy.MAX_TARGET_MS)
        // 옛 공식(rate*2/5) = 200ms
        assertEquals(9_600, LiveLowLatencyPolicy.oldOutputBufferBytes(24_000))
        assertEquals(200, LiveLowLatencyPolicy.bufferMs(24_000, 9_600))
        assertTrue("새 버퍼가 옛 버퍼보다 훨씬 짧다", LiveLowLatencyPolicy.targetBufferBytes(24_000) < LiveLowLatencyPolicy.oldOutputBufferBytes(24_000) / 2)

        // 기기 최소 버퍼가 더 크면 그 값을 쓴다(AudioTrack 요구사항)
        assertEquals(4_000, LiveLowLatencyPolicy.outputBufferBytes(24_000, 0))
        assertEquals(4_000, LiveLowLatencyPolicy.outputBufferBytes(24_000, 2_048))
        assertEquals(8_192, LiveLowLatencyPolicy.outputBufferBytes(24_000, 8_192))
        assertEquals(0, LiveLowLatencyPolicy.bufferMs(0, 4_000))
        // 48kHz 에서도 같은 비율(83ms)
        val b48 = LiveLowLatencyPolicy.outputBufferBytes(48_000, 0)
        assertEquals(83, LiveLowLatencyPolicy.bufferMs(48_000, b48))
    }

    @Test fun `v1_8_2 스트리밍 자막 스로틀 - 200ms 에서 80ms 최소 상한 · 남은 시간_마지막 조각 지연`() {
        assertEquals(80L, LiveLowLatencyPolicy.PARTIAL_THROTTLE_MS)
        assertEquals(200L, LiveLowLatencyPolicy.PREVIOUS_PARTIAL_THROTTLE_MS)
        assertTrue(LiveLowLatencyPolicy.PARTIAL_THROTTLE_MS < LiveLowLatencyPolicy.PREVIOUS_PARTIAL_THROTTLE_MS)

        // 순수 정책: 남은 시간 계산
        assertEquals(0L, LiveLowLatencyPolicy.trailingDelayMs(Long.MIN_VALUE, 1_000L))
        assertEquals(80L, LiveLowLatencyPolicy.trailingDelayMs(1_000L, 1_000L))
        assertEquals(30L, LiveLowLatencyPolicy.trailingDelayMs(1_000L, 1_050L))
        assertEquals(0L, LiveLowLatencyPolicy.trailingDelayMs(1_000L, 1_080L))
        assertEquals(0L, LiveLowLatencyPolicy.trailingDelayMs(1_000L, 5_000L))
        // 시계가 거꾸로 가도 간격을 넘지 않는다
        assertEquals(80L, LiveLowLatencyPolicy.trailingDelayMs(2_000L, 1_000L))

        // HudSendThrottle.remainingMs: 80ms 창
        val t = HudSendThrottle(LiveLowLatencyPolicy.PARTIAL_THROTTLE_MS)
        assertEquals(0L, t.remainingMs(500L))
        assertTrue(t.shouldSend("a", 1_000L))
        assertEquals(80L, t.remainingMs(1_000L))
        assertEquals(30L, t.remainingMs(1_050L))
        assertEquals(0L, t.remainingMs(1_080L))
        assertFalse("같은 창 안에서는 막힌다", t.shouldSend("ab", 1_050L))
        assertTrue("80ms 뒤에는 통과", t.shouldSend("ab", 1_080L))
        assertFalse("같은 글자는 다시 보내지 않는다", t.shouldSend("ab", 1_200L))
        t.reset()
        assertEquals(0L, t.remainingMs(1_200L))
    }

    // ── ③ 안경 바탕 순검정 ────────────────────────────────────────

    @Test fun `v1_8_2 안경 바탕 계약 - 불투명 순검정(alpha 255, RGB 0) · 반투명_녹색 기운 판정`() {
        assertTrue(HudOpaqueBlackPolicy.isPureOpaqueBlack(0xFF000000.toInt()))
        assertFalse(HudOpaqueBlackPolicy.isPureOpaqueBlack(0x00000000))
        assertFalse(HudOpaqueBlackPolicy.isPureOpaqueBlack(0xFF00FF66.toInt()))
        assertFalse(HudOpaqueBlackPolicy.isTranslucent(0xFF000000.toInt()))
        assertTrue(HudOpaqueBlackPolicy.isTranslucent(0x80000000.toInt()))
        assertTrue(HudOpaqueBlackPolicy.isTranslucent(0x00000000))
        assertFalse(HudOpaqueBlackPolicy.isBackgroundContaminated(0xFF000000.toInt()))
        assertTrue(HudOpaqueBlackPolicy.isBackgroundContaminated(0xFF00A344.toInt()))
        assertTrue(HudOpaqueBlackPolicy.isBackgroundContaminated(0x00000001))
    }
}
