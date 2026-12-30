package com.balni.translator.shared

import com.balni.translator.shared.v18.LiveAudioFramer
import com.balni.translator.shared.v18.LiveAudioPolicy
import com.balni.translator.shared.v18.LiveEndpointPolicy
import com.balni.translator.shared.v18.LiveSessionPolicy
import com.balni.translator.shared.v183.LiveAudioChunkPolicy
import com.balni.translator.shared.v183.LiveCloseReasonPolicy
import com.balni.translator.shared.v183.LiveInputModePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * v1.8.3 (`versionCode 16`) 공용 정책 —
 *  ① `v1.8.3-LIVE-CLOSE-REASON-VISIBLE-01`: CLOSE 페이로드 UTF-8 사유 디코드·정리·160자 제한 · 안내 줄에 코드+사유
 *  ② `v1.8.3-LIVE-CHUNK-100MS-OFFICIAL-01`: 100ms(3,200바이트) 청크
 *  ③ `v1.8.3-LIVE-NO-TEXT-INPUT-GUARD-01`: live-translate 는 오디오 입력만 — 텍스트 빌더 제거
 */
class V183SharedFeatureTest {

    private fun projectFile(vararg parts: String): java.io.File {
        var dir = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!java.io.File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return java.io.File(dir, parts.joinToString("/"))
    }

    private fun closePayload(code: Int, reason: String): ByteArray {
        val out = ByteArrayOutputStream()
        out.write((code ushr 8) and 0xFF)
        out.write(code and 0xFF)
        out.write(reason.toByteArray(Charsets.UTF_8))
        return out.toByteArray()
    }

    // ── ① 1007 종료 사유 ───────────────────────────────────────────

    @Test fun `v1_8_3 closeReasonOf - 코드 뒤 UTF-8 사유를 읽고 빈 payload_2바이트 이하는 빈 문자열`() {
        val detail = "Invalid JSON payload received. Unknown name \"audio\": Cannot find field."
        val payload = closePayload(1007, detail)
        assertEquals(1007, LiveCloseReasonPolicy.closeCodeOf(payload))
        assertEquals(detail, LiveCloseReasonPolicy.closeReasonOf(payload))

        // 한글 등 비ASCII UTF-8 도 그대로
        assertEquals("한국어 사유도 UTF-8 로 읽는다", LiveCloseReasonPolicy.closeReasonOf(closePayload(1007, "한국어 사유도 UTF-8 로 읽는다")))
        // 코드 2바이트뿐 · 빈 payload · 1바이트 → 사유 없음
        assertEquals("", LiveCloseReasonPolicy.closeReasonOf(byteArrayOf(0x03, 0xEF.toByte())))
        assertEquals("", LiveCloseReasonPolicy.closeReasonOf(ByteArray(0)))
        assertEquals("", LiveCloseReasonPolicy.closeReasonOf(byteArrayOf(0x03)))
        assertEquals(0, LiveCloseReasonPolicy.closeCodeOf(ByteArray(0)))
        assertEquals(0, LiveCloseReasonPolicy.closeCodeOf(byteArrayOf(0x03)))
        // 빅엔디언 코드
        assertEquals(1000, LiveCloseReasonPolicy.closeCodeOf(byteArrayOf(0x03, 0xE8.toByte())))
        assertEquals(1011, LiveCloseReasonPolicy.closeCodeOf(byteArrayOf(0x03, 0xF3.toByte())))
    }

    @Test fun `v1_8_3 closeReasonOf - 제어문자_개행 정리 후 최대 160자`() {
        val messy = "  Invalid\nframe\tpayload\r\nreceived\u0000 \u0007 now  "
        assertEquals("Invalid frame payload received now", LiveCloseReasonPolicy.closeReasonOf(closePayload(1007, messy)))
        // 160자 제한
        val long = "A".repeat(300)
        val got = LiveCloseReasonPolicy.closeReasonOf(closePayload(1007, long))
        assertEquals(160, got.length)
        assertEquals(160, LiveCloseReasonPolicy.DETAIL_MAX)
        assertEquals(LiveCloseReasonPolicy.DETAIL_MAX, LiveCloseReasonPolicy.closeReasonOf(closePayload(1007, "가".repeat(200))).length)
    }

    @Test fun `v1_8_3 종료 사유 표시 - reason 은 close 코드_사유 · onError 는 코드_사유 · 안내 줄은 종료 1007 사유`() {
        val detail = "Invalid JSON payload received. Unknown name \"foo\" at 'setup': Cannot find field."
        // onClosed(reason)
        assertEquals("close:1007: $detail", LiveCloseReasonPolicy.closeReasonString(1007, detail))
        assertEquals("close:1007", LiveCloseReasonPolicy.closeReasonString(1007, "  "))
        assertEquals("close:1000", LiveCloseReasonPolicy.closeReasonString(1000, ""))
        assertEquals("server_close", LiveCloseReasonPolicy.closeReasonString(0, detail))
        // onError(closeCode, message)
        val msg = LiveCloseReasonPolicy.closeErrorMessage(1007, detail)
        assertEquals("Live WebSocket 종료 코드 1007: $detail", msg)
        assertEquals("Live WebSocket 종료 코드 1007", LiveCloseReasonPolicy.closeErrorMessage(1007, ""))
        assertEquals(detail, LiveCloseReasonPolicy.detailFromCloseMessage(msg))
        assertEquals("", LiveCloseReasonPolicy.detailFromCloseMessage("Live WebSocket 종료 코드 1007"))
        assertEquals("", LiveCloseReasonPolicy.detailFromCloseMessage("다른 문구"))
        // 안내 줄 사유 태그 — `종료 1007: <사유>`
        assertEquals("종료 1007: $detail", LiveCloseReasonPolicy.noticeTag(1007, msg))
        assertEquals("종료 1007", LiveCloseReasonPolicy.noticeTag(1007, "Live WebSocket 종료 코드 1007"))
        // JSON 오류 이벤트처럼 코드와 사유가 따로 오면 사유 그대로
        assertEquals("종료 1007: Request contains an invalid argument.", LiveCloseReasonPolicy.noticeTag(1007, "Request contains an invalid argument."))
        // HTTP 코드는 기존 형식 유지
        assertEquals("Live 400", LiveCloseReasonPolicy.noticeTag(400, "Live WebSocket 업그레이드 실패: HTTP/1.1 400 Bad Request"))
        assertEquals("Live 429", LiveCloseReasonPolicy.noticeTag(429, ""))
    }

    @Test fun `v1_8_3 폴백 안내 - REASON_MAX 160 으로 Google 필드명이 잘리지 않는다`() {
        assertEquals(160, LiveSessionPolicy.REASON_MAX)
        assertTrue("24자에서 확대", LiveSessionPolicy.REASON_MAX > 24)

        val detail = "Invalid JSON payload received. Unknown name \"translationConfig\" at 'setup': Cannot find field."
        val tag = LiveCloseReasonPolicy.noticeTag(1007, LiveCloseReasonPolicy.closeErrorMessage(1007, detail))
        val notice = LiveSessionPolicy.fallbackNoticeForReason(tag)
        assertTrue(notice.startsWith(LiveSessionPolicy.FALLBACK_NOTICE + " ("))
        assertTrue("정확한 사유가 잘리지 않고 그대로", notice.contains(detail))
        assertTrue(notice.contains("종료 1007: "))
        assertTrue(notice.endsWith(")"))

        val reconnect = LiveSessionPolicy.reconnectingNotice(tag)
        assertTrue(reconnect.startsWith(LiveSessionPolicy.RECONNECTING_NOTICE + " ("))
        assertTrue(reconnect.contains(detail))

        // 160자를 넘으면 자른다
        val longTag = "종료 1007: " + "가".repeat(400)
        val cut = LiveSessionPolicy.fallbackNoticeForReason(longTag)
        assertEquals(LiveSessionPolicy.FALLBACK_NOTICE + " (" + longTag.take(LiveSessionPolicy.REASON_MAX) + ")", cut)
        assertEquals(LiveSessionPolicy.FALLBACK_NOTICE, LiveSessionPolicy.fallbackNoticeForReason("   "))
    }

    // ── ② 100ms 청크 ──────────────────────────────────────────────

    @Test fun `v1_8_3 Live 청크 - 공식 100ms · 3,200바이트 프레임 · 20ms 640바이트에서 확대`() {
        assertEquals(100, LiveAudioPolicy.FRAME_MS)
        assertEquals(3_200, LiveAudioPolicy.FRAME_BYTES)
        assertEquals(100, LiveAudioChunkPolicy.CHUNK_MS)
        assertEquals(3_200, LiveAudioChunkPolicy.CHUNK_BYTES)
        assertEquals(3_200, LiveAudioChunkPolicy.OFFICIAL_DOC_BYTES)
        assertEquals(20, LiveAudioChunkPolicy.PREVIOUS_CHUNK_MS)
        assertEquals(640, LiveAudioChunkPolicy.PREVIOUS_CHUNK_BYTES)
        assertTrue(LiveAudioPolicy.FRAME_BYTES > LiveAudioChunkPolicy.PREVIOUS_CHUNK_BYTES)

        // 100ms = 16,000Hz × 2byte × 0.1s
        assertEquals(LiveAudioPolicy.INPUT_SAMPLE_RATE / 10 * 2, LiveAudioPolicy.FRAME_BYTES)

        val framer = LiveAudioFramer()
        assertEquals(0, framer.push(ByteArray(3_199)).size)
        assertEquals(3_199, framer.pendingBytes())
        val one = framer.push(ByteArray(1))
        assertEquals(1, one.size)
        assertEquals(3_200, one[0].size)
        assertEquals(0, framer.pendingBytes())
        val two = framer.push(ByteArray(6_500))
        assertEquals(2, two.size)
        assertEquals(100, framer.pendingBytes())
    }

    // ── ③ 텍스트 입력 가드 ─────────────────────────────────────────

    @Test fun `v1_8_3 Live 오디오 전용 - 텍스트 빌더_전송 경로 제거 · 정책은 텍스트 전송 불가`() {
        assertTrue(LiveInputModePolicy.AUDIO_ONLY)
        assertFalse(LiveInputModePolicy.TEXT_INPUT_SUPPORTED)
        assertFalse(LiveInputModePolicy.canSendTextToLive())

        val lp = projectFile("shared/src/main/java/com/balni/translator/shared/v18/LiveTranslateProtocol.kt").readText()
        assertFalse("buildTextMessage 제거", lp.contains("fun buildTextMessage"))
        assertFalse("realtimeInput.text 메시지 없음", lp.contains("\\\"realtimeInput\\\":{\\\"text\\\":"))
        assertTrue("오디오 메시지는 유지", lp.contains("fun buildAudioMessage("))
        assertTrue("User-Agent 1.8.3", LiveEndpointPolicy.USER_AGENT == "BalniTranslator/1.8.5")
    }
}
