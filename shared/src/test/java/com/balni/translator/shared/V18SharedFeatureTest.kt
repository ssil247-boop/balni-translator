package com.balni.translator.shared

import com.balni.translator.shared.audio.ListenRangePolicy
import com.balni.translator.shared.audio.UtteranceChunker
import com.balni.translator.shared.audio.UtteranceQueue
import com.balni.translator.shared.hud.BrightnessSyncPolicy
import com.balni.translator.shared.turn.EchoGuard
import com.balni.translator.shared.v18.DeferredReplyPolicy
import com.balni.translator.shared.v18.LiveAudioFramer
import com.balni.translator.shared.v18.LiveAudioPolicy
import com.balni.translator.shared.v18.LiveEndpointPolicy
import com.balni.translator.shared.v18.LiveProtocol
import com.balni.translator.shared.v18.LiveSessionPolicy
import com.balni.translator.shared.v18.MicStopFragmentPolicy
import com.balni.translator.shared.v18.NetLatencyPolicy
import com.balni.translator.shared.v18.ReplayPartialPolicy
import com.balni.translator.shared.v18.SimultaneousStreamPolicy
import com.balni.translator.shared.v18.TtsSentencePolicy
import com.balni.translator.shared.v18.TtsSentenceQueue
import com.balni.translator.shared.v18.TtsTimeoutPolicy
import com.balni.translator.shared.v18.TurnOverrideGuardPolicy
import com.balni.translator.shared.v18.WebSocketFrameCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * v1.8 (`versionCode 13`) 신규 계약 회귀 테스트 — Wave 2 16건 + Gemini Live 동시통역.
 *  · #16 안경 배경 내비 1:1 통일 — BrightnessSyncPolicy
 *  · #4 짧은 슬라이딩 청커 · 문장 단위 TTS 큐(발화 중 보류 · 부분 조각 speak 금지)
 *  · #9 지연·4xx 폴백 금지·큐 용량 · #13 끼어들기 턴 가드 · #18 보류 답변힌트 폴백 · S2-T01/T04 · #17 후처리
 *  · v1.8-GEMINI-LIVE-TRANSLATE-WS-01 — Live 프로토콜·프레이밍·WebSocket 프레임·세션 수명/폴백
 */
class V18SharedFeatureTest {

    // ── #16 안경 배경·밝기 내비 1:1 ─────────────────────────────────

    @Test fun `v1_8 16 안경 밝기 - 시스템 밝기 연동 · 프리셋(절전 0_02 · 저전력 0_2 · 야외 1_0 · eco 0_5)`() {
        assertTrue(BrightnessSyncPolicy.hasSystemBrightness(128))
        assertFalse(BrightnessSyncPolicy.hasSystemBrightness(0))
        assertFalse(BrightnessSyncPolicy.hasSystemBrightness(300))
        assertEquals(5, BrightnessSyncPolicy.levelFromSystem(128))
        assertEquals(-1, BrightnessSyncPolicy.levelFromSystem(-1))
        // 시스템 밝기 200(0.784) — 프리셋 없음이면 그대로 연동
        assertEquals(200f / 255f, BrightnessSyncPolicy.target(200, -1f, ecoOn = false, sleeping = false, lowBattery = false, outdoor = false), 0.001f)
        // v1.8.1 GLASSES-SIGNAL-NOISE-PARITY-01: 배터리 절약 모드만 켜져 있고 깨어 있으면(기본값) 내비처럼 시스템 밝기 그대로 — 0.5 상한 없음
        assertEquals(200f / 255f, BrightnessSyncPolicy.target(200, -1f, ecoOn = true, sleeping = false, lowBattery = false, outdoor = false), 0.001f)
        // v1.8.5 H1 계약 변경(의도적): 잠들어도 0.02 로 낙추지 않는다 — 시스템 밝기 그대로
        assertEquals(200f / 255f, BrightnessSyncPolicy.target(200, -1f, ecoOn = true, sleeping = true, lowBattery = false, outdoor = false), 0.001f)
        // 저전력 — 0.2 상한
        assertEquals(0.2f, BrightnessSyncPolicy.target(200, -1f, ecoOn = true, sleeping = false, lowBattery = true, outdoor = false), 0.001f)
        // 야외 — 1.0
        assertEquals(1.0f, BrightnessSyncPolicy.target(100, -1f, ecoOn = true, sleeping = false, lowBattery = false, outdoor = true), 0.001f)
        // 시스템 밝기 없음 → 종전 폴백(깨워 있을 때 기본은 폴백 그대로 0.5)
        assertEquals(0.5f, BrightnessSyncPolicy.target(-1, 0.5f, ecoOn = true, sleeping = false, lowBattery = false, outdoor = false), 0.001f)
        assertEquals(-1f, BrightnessSyncPolicy.target(-1, -1f, ecoOn = false, sleeping = false, lowBattery = false, outdoor = false), 0.001f)
        // needsApply
        assertTrue(BrightnessSyncPolicy.needsApply(-1f, 0.5f))
        assertFalse(BrightnessSyncPolicy.needsApply(0.5f, 0.51f))
        assertTrue(BrightnessSyncPolicy.needsApply(0.5f, 0.8f))
        assertTrue(BrightnessSyncPolicy.changed(-1, 120))
        assertFalse(BrightnessSyncPolicy.changed(120, 120))
    }

    // ── #4 짧은 슬라이딩 구간 · 문장 단위 TTS ─────────────────────────

    @Test fun `v1_8 4 동시통역 방법 A - 1_5초 슬라이딩 · de_ja 8_5초 유지 · dip 은 무음 구간에서 세지 않는다`() {
        val en = SimultaneousStreamPolicy.chunkSpec("en")
        assertEquals(1_500, en.minChunkMs)
        assertEquals(120, en.dipFramesMs)
        assertEquals(0.70, en.dipRatio, 0.0001)
        assertEquals(4_000, en.maxChunkMs)
        assertEquals(1_500 to 4_000, ListenRangePolicy.chunkParams("en"))
        val ja = SimultaneousStreamPolicy.chunkSpec("ja")
        assertEquals(8_500, ja.minChunkMs)
        assertEquals(12_000, ja.maxChunkMs)
        assertEquals(8_500 to 12_000, ListenRangePolicy.chunkParams("de"))

        // 10초 연속 발화 — 1.5초 뒤 120ms 호흡 틈(rms < 문턱×0.70)에서 첫 조각(첫 자막 요청) → 2.5초 안에 첫 글자
        val chunker = UtteranceChunker(
            minChunkMs = en.minChunkMs, dipFramesMs = en.dipFramesMs, dipRatio = en.dipRatio, maxChunkMs = en.maxChunkMs
        )
        var t = 0
        var firstCutAt = -1
        for (i in 0 until 100) {
            t += 100
            val rms = if (i in 16..17) 60.0 else 600.0 // 1500ms 직후 200ms 틈
            val cut = chunker.onFrame(rms, 100, threshold = 250.0)
            if (cut && firstCutAt < 0) firstCutAt = t
        }
        assertTrue("첫 조각은 2.5초 안(실측 ${firstCutAt}ms)", firstCutAt in 1..SimultaneousStreamPolicy.FIRST_SUBTITLE_TARGET_MS)

        // 같은 틈이어도 VAD 가 종료 대기(무음) 중이면 dip 을 세지 않는다 — 최대 4초까지 자르지 않음
        val chunker2 = UtteranceChunker(
            minChunkMs = en.minChunkMs, dipFramesMs = en.dipFramesMs, dipRatio = en.dipRatio, maxChunkMs = en.maxChunkMs
        )
        var cutAt = -1
        t = 0
        for (i in 0 until 50) {
            t += 100
            val rms = if (i in 16..21) 50.0 else 600.0 // 600ms 저에너지
            if (chunker2.onFrame(rms, 100, 250.0, inSilence = true)) { cutAt = t; break }
        }
        assertEquals("무음 구간 dip 무시 → 4초 강제 분할", 4_000, cutAt)

        // de·ja 8.5초 청커는 일괄 단축하지 않는다
        val deChunker = UtteranceChunker(minChunkMs = ja.minChunkMs, dipFramesMs = ja.dipFramesMs, dipRatio = ja.dipRatio, maxChunkMs = ja.maxChunkMs)
        var deCutAt = -1
        t = 0
        for (i in 0 until 100) {
            t += 100
            val rms = if (i in 86..87) 50.0 else 600.0
            if (deChunker.onFrame(rms, 100, 250.0)) { deCutAt = t; break }
        }
        assertTrue("de·ja 첫 조각은 8.5초 이후", deCutAt >= 8_500)
    }

    @Test fun `v1_8 4 문장 단위 TTS - 종결 부호 경계 · 숫자 구분자 제외 · 중복 0 · 발화 중 보류`() {
        val text = "Hello, how are you? I am fine. It is 1.5 dollars and 1,000 won"
        val (sentences, cursor) = TtsSentencePolicy.takeCompleteSentences(text, 0)
        assertEquals(listOf("Hello,", "how are you?", "I am fine."), sentences)
        val tail = TtsSentencePolicy.finalRemainder(text, cursor)
        assertTrue("남은 꼬리는 최종 때 읽는다: $tail", tail.contains("1.5 dollars") && tail.contains("1,000 won"))

        val q = TtsSentenceQueue()
        q.addAll(sentences)
        q.addAll(sentences) // 같은 문장 중복 — 다시 넣지 않는다
        assertEquals(3, q.size)
        assertEquals(listOf("Hello,", "how are you?", "I am fine."), q.drainAll())
        assertTrue(q.isEmpty)
        q.addAll(listOf("안녕하세요.", "잘 지내요?"))
        assertEquals(2, q.drainAll().size)
        // 발화 중에는 보류(shouldDeferTts=true) — 부분 조각엔 speak 금지
        assertTrue(SimultaneousStreamPolicy.shouldDeferTts(deferReply = true))
        assertFalse(SimultaneousStreamPolicy.shouldDeferTts(deferReply = false))
        // 커서 이후만 새 문장
        val (next, c2) = TtsSentencePolicy.takeCompleteSentences(text, cursor)
        assertTrue(next.isEmpty())
        assertEquals(cursor, c2)
    }

    // ── #9 지연·폴백·큐 ────────────────────────────────────────────

    @Test fun `v1_8 9 지연 정책 - connect 3초 · read 8초 · 9초 예산 · 4xx 폴백 금지(429 포함) · 큐 4`() {
        assertEquals(3_000, NetLatencyPolicy.CONNECT_TIMEOUT_MS)
        assertEquals(8_000, NetLatencyPolicy.READ_TIMEOUT_MS)
        assertEquals(9_000L, NetLatencyPolicy.TOTAL_BUDGET_MS)
        assertEquals(4, NetLatencyPolicy.UTTERANCE_QUEUE_CAPACITY)
        assertFalse("429 는 비스트리밍 재호출 금지", NetLatencyPolicy.shouldFallbackToNonStream(429))
        assertFalse(NetLatencyPolicy.shouldFallbackToNonStream(400))
        assertFalse(NetLatencyPolicy.shouldFallbackToNonStream(403))
        assertTrue(NetLatencyPolicy.shouldFallbackToNonStream(503))
        assertTrue(NetLatencyPolicy.shouldFallbackToNonStream(500))
        assertTrue(NetLatencyPolicy.isRateLimit(429))
        assertTrue(NetLatencyPolicy.overBudget(0L, 9_000L))
        assertFalse(NetLatencyPolicy.overBudget(0L, 8_999L))
        assertEquals(1_000L, NetLatencyPolicy.remainingBudgetMs(0L, 8_000L))
        assertEquals(300L, NetLatencyPolicy.delayMs(0))
        assertEquals(1_200L, NetLatencyPolicy.delayMs(9))
        // UtteranceQueue 4건 — 5번째부터 가장 오래된 것을 버린다
        val q = UtteranceQueue<String>(NetLatencyPolicy.UTTERANCE_QUEUE_CAPACITY)
        for (i in 1..5) q.enqueue("u$i")
        assertEquals(4, q.size)
        assertEquals("u2", q.poll())
    }

    // ── #13 · #18 · S2-T01 · S2-T04 · #16-orig ────────────────────

    @Test fun `v1_8 13 끼어들기 턴 가드 - 전환 직후 반대 턴 발화만 버린다`() {
        assertTrue(TurnOverrideGuardPolicy.shouldDropStaleUtterance("other", "me", 200L))
        assertTrue(TurnOverrideGuardPolicy.shouldDropStaleUtterance("me", "other", 0L))
        assertFalse("같은 턴은 유지", TurnOverrideGuardPolicy.shouldDropStaleUtterance("me", "me", 200L))
        assertFalse("가드 시간 지나면 정상 처리", TurnOverrideGuardPolicy.shouldDropStaleUtterance("other", "me", 5_000L))
        assertFalse(TurnOverrideGuardPolicy.shouldDropStaleUtterance("other", "me", -1L))
    }

    @Test fun `v1_8 18 보류 답변힌트 폴백 - 1_5초 뒤 조건 충족 시에만 1회 표시`() {
        assertEquals(1_500L, DeferredReplyPolicy.FLUSH_MS)
        assertTrue(DeferredReplyPolicy.shouldFlush(true, true, false, false, true, false))
        assertFalse("표시 중이면 아님", DeferredReplyPolicy.shouldFlush(true, true, true, false, true, false))
        assertFalse("요청 진행 중", DeferredReplyPolicy.shouldFlush(true, true, false, true, true, false))
        assertFalse("대기열 남음", DeferredReplyPolicy.shouldFlush(true, true, false, false, false, false))
        assertFalse("상대 말 중", DeferredReplyPolicy.shouldFlush(true, true, false, false, true, true))
        assertFalse("세션 꺼짐", DeferredReplyPolicy.shouldFlush(false, true, false, false, true, false))
        assertFalse("후보 없음", DeferredReplyPolicy.shouldFlush(true, false, false, false, true, false))
    }

    @Test fun `v1_8 S2-T01_04_16 - 안경 파편 폐기 · TTS 타임아웃 60초 · 부분 자막 replay 제외`() {
        assertTrue(MicStopFragmentPolicy.shouldDropFragment(force = true, voicedMs = 120, minSpeechMs = 150))
        assertFalse(MicStopFragmentPolicy.shouldDropFragment(force = true, voicedMs = 300, minSpeechMs = 150))
        assertFalse("정상 VAD 종료는 파편 아님", MicStopFragmentPolicy.shouldDropFragment(force = false, voicedMs = 100, minSpeechMs = 150))

        assertEquals(50_900L, TtsTimeoutPolicy.timeoutMs(220, 1.0f))
        assertTrue("155자+ 도 25초 상한 없음", TtsTimeoutPolicy.timeoutMs(220, 1.0f) > 25_000L)
        assertEquals(60_000L, TtsTimeoutPolicy.timeoutMs(999, 1.0f))
        assertEquals(3_000L, TtsTimeoutPolicy.timeoutMs(1, 1.0f))
        assertTrue(TtsTimeoutPolicy.shouldEndGate(0))
        assertFalse("큐에 문장이 남아 있으면 게이트 유지", TtsTimeoutPolicy.shouldEndGate(1))

        assertTrue(ReplayPartialPolicy.isPartialSubtitle("{\"t\":\"subtitle\",\"main\":\"안녕 · 받는 중\"}"))
        assertFalse(ReplayPartialPolicy.isPartialSubtitle("{\"t\":\"subtitle\",\"main\":\"안녕하세요\"}"))
    }

    @Test fun `v1_8 S2-T05 BT A2DP 지연 보정 - 블루투스 TTS 종료 쿨다운 550ms · 유선 300ms`() {
        val g = EchoGuard()
        g.onTtsStart(0L)
        g.onTtsEnd(1_000L, btOutput = true)
        assertFalse("BT 300ms 시점 잠금 유지", g.canOpenMic(1_300L))
        assertTrue("BT 550ms 뒤 열림", g.canOpenMic(1_550L))
        val g2 = EchoGuard()
        g2.onTtsStart(0L)
        g2.onTtsEnd(1_000L)
        assertTrue("유선·스피커 기존 300ms 유지", g2.canOpenMic(1_300L))
        assertEquals(250L, EchoGuard.BT_COOLDOWN_EXTRA_MS)
    }

    // ── v1.8 Gemini Live ─────────────────────────────────────────

    @Test fun `v1_8 Live 프로토콜 - setup 핸드셰이크 · 오디오 프레이밍 · 24kHz 출력 파싱`() {
        val setup = LiveProtocol.buildSetupMessage("en", "ko")
        assertTrue(setup.contains("\"model\":\"models/gemini-4-live-translate\""))
        assertTrue(setup.contains("\"responseModalities\":[\"AUDIO\"]"))
        // v1.8.1 GEMINI-LIVE-SETUP-FIX-01: 공식 스키마 — 전사 설정은 setup 최상위, translationConfig 는 generationConfig 안, realtimeInputConfig 없음
        assertTrue(setup.contains("\"inputAudioTranscription\":{}"))
        assertTrue(setup.contains("\"outputAudioTranscription\":{}"))
        // v1.8.5 LIVE-TARGET-LANG-BY-TURN-01: echoTargetLanguage 기본 false(패러팅 차단)
        assertTrue(setup.contains("\"translationConfig\":{\"targetLanguageCode\":\"en\",\"echoTargetLanguage\":false}"))
        assertFalse("에이전트용 automaticActivityDetection 제거", setup.contains("automaticActivityDetection"))
        assertFalse("realtimeInputConfig 제거", setup.contains("realtimeInputConfig"))
        val resume = LiveProtocol.buildResumeSetupMessage("en", "H-123", "ko")
        assertTrue(resume.contains("\"sessionResumption\":{\"handle\":\"H-123\"}"))

        val audio = LiveProtocol.buildAudioMessage("AAAA")
        assertTrue(audio.contains("\"realtimeInput\":{\"audio\":{\"data\":\"AAAA\""))
        assertTrue(audio.contains("audio/pcm;rate=16000"))
        // v1.8.3 LIVE-NO-TEXT-INPUT-GUARD-01: live-translate 는 오디오 입력만 지원 — 텍스트 빌더 제거
        assertTrue(LiveProtocol.buildAudioStreamEndMessage().contains("audioStreamEnd\":true"))

        // v1.8.3 LIVE-CHUNK-100MS-OFFICIAL-01: 16kHz PCM → 100ms(3,200바이트) 프레임
        val framer = LiveAudioFramer()
        assertEquals(0, framer.push(ByteArray(3_000)).size)
        assertEquals(3_000, framer.pendingBytes())
        val f1 = framer.push(ByteArray(4_000))
        assertEquals(2, f1.size) // 3,000+4,000=7,000 → 2×3,200, 남음 600
        assertEquals(3_200, f1[0].size)
        assertEquals(600, framer.pendingBytes())
        assertEquals(1, framer.push(ByteArray(2_600)).size)
        assertEquals(0, framer.pendingBytes())
        assertEquals(100, LiveAudioPolicy.FRAME_MS)
        assertEquals(3_200, LiveAudioPolicy.FRAME_BYTES)
        assertEquals(16_000, LiveAudioPolicy.INPUT_SAMPLE_RATE)
        assertEquals(24_000, LiveAudioPolicy.OUTPUT_SAMPLE_RATE)
        // 24kHz 보간 — 16kHz 샘플 n 개 → 1.5n 개
        val pcm16 = ByteArray(320) { 1 }
        assertEquals(480, LiveAudioPolicy.resample16kTo24k(pcm16).size)
    }

    @Test fun `v1_8 Live 서버 메시지 파싱 - setupComplete · 텍스트 자막 · 24kHz 오디오 · goAway · 재개 · 오류`() {
        val sc = LiveProtocol.parseServerMessage("{\"setupComplete\":{}}")
        assertTrue(sc.setupComplete)

        val sc2 = LiveProtocol.parseServerMessage(
            "{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"audio/pcm;rate=24000\",\"data\":\"QUJD\"}}]}," +
                "\"outputTranscription\":{\"text\":\"안녕하세요\"},\"turnComplete\":true}}"
        )
        assertEquals("안녕하세요", sc2.text)
        assertEquals("QUJD", sc2.audioBase64)
        assertEquals("audio/pcm;rate=24000", sc2.audioMime)
        assertTrue(sc2.turnComplete)
        assertTrue(sc2.hasAudio)

        val sc3 = LiveProtocol.parseServerMessage("{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"text\":\"Hello\"}]}}}")
        assertEquals("Hello", sc3.text)
        assertFalse(sc3.turnComplete)

        val ga = LiveProtocol.parseServerMessage("{\"goAway\":{\"timeLeft\":\"3.5s\"}}")
        assertEquals(3_500L, ga.goAwayTimeLeftMs)
        assertEquals(3_000L, LiveProtocol.parseDurationMs("3s"))
        assertEquals(90_000L, LiveProtocol.parseDurationMs("1.5m"))
        assertEquals(250L, LiveProtocol.parseDurationMs("250ms"))

        val ru = LiveProtocol.parseServerMessage("{\"sessionResumptionUpdate\":{\"newHandle\":\"H-9\",\"resumable\":true}}")
        assertEquals("H-9", ru.resumptionHandle)

        val er = LiveProtocol.parseServerMessage("{\"error\":{\"code\":429,\"message\":\"quota\"}}")
        assertTrue(er.isError)
        assertEquals(429, er.errorCode)

        val us = LiveProtocol.parseServerMessage("{\"usageMetadata\":{\"promptTokenCount\":10,\"responseTokenCount\":20}}")
        assertEquals(10, us.inputTokens)
        assertEquals(20, us.outputTokens)
    }

    @Test fun `v1_8 Live 엔드포인트·업그레이드 - 키는 헤더로만 · WSS 주소 고정`() {
        assertTrue(LiveEndpointPolicy.isSafeEndpoint(LiveEndpointPolicy.WS_ENDPOINT))
        assertFalse("키를 URL 에 넣으면 거부", LiveEndpointPolicy.isSafeEndpoint(LiveEndpointPolicy.WS_ENDPOINT + "?key=abc"))
        assertFalse("다른 호스트 거부", LiveEndpointPolicy.isSafeEndpoint("wss://evil.example.com/ws"))
        assertTrue(LiveEndpointPolicy.WS_ENDPOINT.startsWith("wss://generativelanguage.googleapis.com/"))
        assertTrue(LiveEndpointPolicy.WS_ENDPOINT.contains("BidiGenerateContent"))
        val req = LiveEndpointPolicy.buildUpgradeRequest("test-key-123", "dGhlIHNhbXBsZSBub25jZQ==")
        assertTrue(req.startsWith("GET /ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent HTTP/1.1\r\n"))
        assertTrue(req.contains("x-goog-api-key: test-key-123\r\n"))
        assertTrue(req.contains("Upgrade: websocket\r\n"))
        assertTrue(req.contains("Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n"))
        assertFalse("URL 쿼리에 키 없음", req.lineSequence().first().contains("key="))
    }

    @Test fun `v1_8 Live WebSocket 프레임 - 클라이언트 마스킹 · 7_16_64bit 길이 · continuation 조립 · ping`() {
        // 클라이언트 → 서버: 마스킹 비트 1 + 마스크 적용 확인
        val mask = byteArrayOf(0x11, 0x22, 0x33, 0x44)
        val frame = WebSocketFrameCodec.encodeClientText("hi", mask)
        assertEquals(0x81, frame[0].toInt() and 0xFF)
        assertEquals(0x80 or 2, frame[1].toInt() and 0xFF)
        assertEquals("hi".toByteArray()[0].toInt() xor 0x11, frame[6].toInt() and 0xFF)
        assertEquals("hi".toByteArray()[1].toInt() xor 0x22, frame[7].toInt() and 0xFF)

        // 126바이트 확장 길이
        val big = ByteArray(200) { 0x41 }
        val enc = WebSocketFrameCodec.encodeClientText(String(big), mask)
        assertEquals(126, enc[1].toInt() and 0x7F)
        assertEquals(0, enc[2].toInt() and 0xFF)
        assertEquals(200, enc[3].toInt() and 0xFF)

        // 서버 → 클라이언트 프레임 읽기 (unmasked)
        fun serverFrame(op: Int, payload: ByteArray, fin: Boolean = true): ByteArray {
            val o = ByteArrayOutputStream()
            o.write((if (fin) 0x80 else 0) or op)
            when {
                payload.size < 126 -> o.write(payload.size)
                payload.size <= 0xFFFF -> { o.write(126); o.write(payload.size shr 8); o.write(payload.size and 0xFF) }
                else -> { o.write(127); for (i in 7 downTo 0) o.write(((payload.size.toLong() shr (8 * i)) and 0xFF).toInt()) }
            }
            o.write(payload)
            return o.toByteArray()
        }
        val text = "{\"setupComplete\":{}}".toByteArray()
        val f = WebSocketFrameCodec.readServerFrame(ByteArrayInputStream(serverFrame(WebSocketFrameCodec.OP_TEXT, text)))
        assertNotNull(f)
        assertTrue(f!!.fin)
        assertEquals(WebSocketFrameCodec.OP_TEXT, f.opcode)
        assertEquals("{\"setupComplete\":{}}", String(f.payload))

        // continuation — 두 번째 조각에서 완성
        val asm = WebSocketFrameCodec.MessageAssembler()
        val p1 = serverFrame(WebSocketFrameCodec.OP_TEXT, "{\"a\":".toByteArray(), fin = false)
        val p2 = serverFrame(WebSocketFrameCodec.OP_CONTINUATION, "1}".toByteArray(), fin = true)
        val in1 = ByteArrayInputStream(p1 + p2)
        assertNull(asm.accept(WebSocketFrameCodec.readServerFrame(in1)!!))
        val done = asm.accept(WebSocketFrameCodec.readServerFrame(in1)!!)
        assertNotNull(done)
        assertEquals("{\"a\":1}", String(done!!.second))

        // ping 제어 프레임은 즉시 그대로
        val ping = WebSocketFrameCodec.readServerFrame(ByteArrayInputStream(serverFrame(WebSocketFrameCodec.OP_PING, "p".toByteArray())))
        assertEquals(WebSocketFrameCodec.OP_PING, ping!!.opcode)
        // 126 확장 길이 서버 프레임
        val bigFrame = WebSocketFrameCodec.readServerFrame(ByteArrayInputStream(serverFrame(WebSocketFrameCodec.OP_BINARY, ByteArray(300) { 7 })))
        assertEquals(300, bigFrame!!.payload.size)
        assertNull("스트림 끝 → null", WebSocketFrameCodec.readServerFrame(ByteArrayInputStream(ByteArray(0))))
    }

    @Test fun `v1_8 Live 세션 수명·폴백 - 60분 갱신 · goAway · 120초 무입력 · 429 폴백 · 안내 문구`() {
        assertEquals(3_600_000L, LiveSessionPolicy.MAX_SESSION_MS)
        assertFalse(LiveSessionPolicy.shouldStartNewSession(3_599_999L))
        assertTrue(LiveSessionPolicy.shouldStartNewSession(3_600_000L))
        assertTrue(LiveSessionPolicy.shouldRenewOnGoAway(3_000L))
        assertTrue(LiveSessionPolicy.shouldRenewOnGoAway(5_000L))
        assertFalse(LiveSessionPolicy.shouldRenewOnGoAway(10_000L))
        assertFalse(LiveSessionPolicy.shouldRenewOnGoAway(-1L))
        assertEquals(120_000L, LiveSessionPolicy.IDLE_TIMEOUT_MS)
        assertFalse(LiveSessionPolicy.isIdle(119_999L))
        assertTrue(LiveSessionPolicy.isIdle(120_000L))
        assertTrue(LiveSessionPolicy.shouldFallbackOnError(429))
        assertTrue(LiveSessionPolicy.shouldFallbackOnError(401))
        assertTrue(LiveSessionPolicy.shouldFallbackOnError(403))
        assertTrue(LiveSessionPolicy.shouldFallbackOnError(400))
        assertFalse("5xx 는 재연결 시도", LiveSessionPolicy.shouldFallbackOnError(503))
        assertTrue(LiveSessionPolicy.shouldFallbackOnError(1011))
        assertFalse(LiveSessionPolicy.shouldFallbackOnError(0))
        assertTrue(LiveSessionPolicy.canReconnect(0))
        assertTrue(LiveSessionPolicy.canReconnect(1))
        assertFalse("2회 실패 후 기존 방식 폴백", LiveSessionPolicy.canReconnect(2))
        assertEquals(500L, LiveSessionPolicy.reconnectDelayMs(0))
        assertEquals(1_000L, LiveSessionPolicy.reconnectDelayMs(1))
        assertTrue(LiveSessionPolicy.RATE_LIMIT_FALLBACK_NOTICE.contains("자동 전환"))
        assertTrue(LiveSessionPolicy.PRIVACY_NOTICE.contains("Google 제품 개선"))
        assertTrue(LiveSessionPolicy.PRIVACY_NOTICE.contains("민감한 대화"))
    }
}
