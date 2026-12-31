package com.balni.translator.shared

import com.balni.translator.shared.asMap
import com.balni.translator.shared.hud.BrightnessSyncPolicy
import com.balni.translator.shared.v18.LiveEndpointPolicy
import com.balni.translator.shared.v18.LiveProtocol
import com.balni.translator.shared.v18.LiveSessionPolicy
import com.balni.translator.shared.v18.TtsSentenceQueue
import com.balni.translator.shared.v181.GlassesNaviParityPolicy
import com.balni.translator.shared.v181.LiveSetupSchemaPolicy
import com.balni.translator.shared.v181.TtsQueueTtlPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.8.1 (`versionCode 14`) 신규 계약 회귀 테스트.
 *  ① `v1.8.1-GEMINI-LIVE-SETUP-FIX-01` — 공식 `gemini-4-live-translate` setup 스키마 · 실패 코드 표시
 *  ② `v1.8.1-GLASSES-SIGNAL-NOISE-PARITY-01` — 내비 1:1 기본 밝기 패스스루 · super.onDraw 순서 · minSdk 28 · 비축소 빌드
 *  ③ `v1.8.1-STOP-FLUSH-TTS-QUEUE-01` — 정지·세대 변경 에포크 폐기 · TTL 초과 대기 문장 폐기
 */
class V181SharedFeatureTest {

    // ── ① Gemini Live setup 공식 스키마 ─────────────────────────────

    @Test fun `v1_8_1 Live setup 스키마 - 전사 설정은 setup 최상위 · translationConfig 는 generationConfig 안 · realtimeInputConfig 없음`() {
        val json = LiveProtocol.buildSetupMessage("en", "ko")
        val root = MiniJson.parseObject(json) ?: error("setup JSON 파싱 실패")
        val setup = root["setup"].asMap() ?: error("setup 없음")

        // 최상위 키
        assertTrue(setup.containsKey("model"))
        assertEquals("models/gemini-4-live-translate", setup["model"])
        assertTrue("setup 최상위 systemInstruction", setup.containsKey("systemInstruction"))
        assertTrue("setup 최상위 inputAudioTranscription", setup.containsKey("inputAudioTranscription"))
        assertTrue("setup 최상위 outputAudioTranscription", setup.containsKey("outputAudioTranscription"))
        assertTrue(LiveSetupSchemaPolicy.hasAllRequiredSetupKeys(setup.keys))
        assertFalse("에이전트용 realtimeInputConfig 는 넣지 않는다", setup.containsKey(LiveSetupSchemaPolicy.FORBIDDEN_KEY))
        assertFalse("automaticActivityDetection 문자열 자체가 없어야 한다", json.contains("automaticActivityDetection"))

        // generationConfig
        val gen = setup["generationConfig"].asMap() ?: error("generationConfig 없음")
        assertEquals(listOf("AUDIO"), gen["responseModalities"])
        assertFalse("전사 설정이 generationConfig 안에 있으면 안 된다", gen.containsKey("inputAudioTranscription"))
        assertFalse("전사 설정이 generationConfig 안에 있으면 안 된다", gen.containsKey("outputAudioTranscription"))
        val tc = gen["translationConfig"].asMap() ?: error("translationConfig 없음")
        assertEquals("en", tc["targetLanguageCode"])
        assertEquals(false, tc["echoTargetLanguage"])
        assertTrue(LiveSetupSchemaPolicy.GENERATION_CONFIG_KEYS.all { gen.containsKey(it) })

        // systemInstruction 은 parts[0].text 구조
        val si = setup["systemInstruction"].asMap() ?: error("systemInstruction 없음")
        val parts = si["parts"] as? List<*>
        assertNotNull(parts)
        val text = (parts!![0] as Map<*, *>)["text"] as? String
        assertTrue("시스템 지시 문장", !text.isNullOrBlank())

        // 재개 setup 도 같은 스키마 + sessionResumption
        val resume = LiveProtocol.buildResumeSetupMessage("ja", "H-9", "ko")
        val rsetup = (MiniJson.parseObject(resume) ?: error("resume 파싱 실패"))["setup"].asMap()!!
        assertEquals("H-9", rsetup["sessionResumption"].asMap()!!["handle"])
        val rgen = rsetup["generationConfig"].asMap()!!
        assertEquals("ja", rgen["translationConfig"].asMap()!!["targetLanguageCode"])
        assertEquals(false, rgen["translationConfig"].asMap()!!["echoTargetLanguage"])
        assertTrue(rsetup.containsKey("inputAudioTranscription"))
        assertFalse(resume.contains("realtimeInputConfig"))

        // BCP-47 코드 정규화
        assertEquals("en", LiveProtocol.targetLanguageCode(""))
        assertEquals("en", LiveProtocol.targetLanguageCode("auto"))
        assertEquals("zh-tw", LiveProtocol.targetLanguageCode(" ZH_TW "))
        assertEquals("yue", LiveProtocol.targetLanguageCode("yue"))
    }

    @Test fun `v1_8_1 Live 실패 코드 표시 - HTTP 400_401_403 는 Live 코드 · 429 한도 문구 · 종료 1008 · close 사유`() {
        assertTrue(LiveSessionPolicy.fallbackNotice(400).contains("Live 400"))
        assertTrue(LiveSessionPolicy.fallbackNotice(401).contains("Live 401"))
        assertTrue(LiveSessionPolicy.fallbackNotice(403).contains("Live 403"))
        assertTrue(LiveSessionPolicy.fallbackNotice(400).contains("자동 전환"))
        assertEquals(LiveSessionPolicy.RATE_LIMIT_FALLBACK_NOTICE, LiveSessionPolicy.fallbackNotice(429))
        assertTrue(LiveSessionPolicy.fallbackNotice(1008).contains("종료 1008"))
        assertTrue(LiveSessionPolicy.fallbackNotice(1011).contains("종료 1011"))
        assertEquals(LiveSessionPolicy.FALLBACK_NOTICE, LiveSessionPolicy.fallbackNotice(0))
        assertEquals("Live 400", LiveSessionPolicy.failureCodeTag(400))
        assertEquals("종료 1008", LiveSessionPolicy.failureCodeTag(1008))
        assertEquals("", LiveSessionPolicy.failureCodeTag(0))
        assertTrue(LiveSessionPolicy.fallbackNoticeForReason("close:1008").contains("close:1008"))
        assertTrue(LiveSessionPolicy.fallbackNoticeForReason("upgrade_failed").contains("upgrade_failed"))
        assertEquals(LiveSessionPolicy.FALLBACK_NOTICE, LiveSessionPolicy.fallbackNoticeForReason("  "))

        // x-goog-api-key 업그레이드 인증 헤더 고정
        val headers = LiveEndpointPolicy.upgradeHeaders("secret-key")
        assertTrue(headers.any { it.first == "x-goog-api-key" && it.second == "secret-key" })
        assertEquals("BalniTranslator/1.8.7", headers.first { it.first == "User-Agent" }.second)
        val req = LiveEndpointPolicy.buildUpgradeRequest("secret-key", "dGhlIHNhbXBsZSBub25jZQ==")
        assertTrue(req.contains("x-goog-api-key: secret-key\r\n"))
        assertFalse("URL 에 키 없음", req.lineSequence().first().contains("secret-key"))
    }

    // ── ② 안경 내비 1:1 ───────────────────────────────────────────

    @Test fun `v1_8_1 안경 밝기 - 기본(옵션 OFF)은 시스템 밝기 그대로 · 프리셋은 야외_절전_저전력일 때만`() {
        assertEquals(28, GlassesNaviParityPolicy.NAVI_MIN_SDK)
        assertFalse(GlassesNaviParityPolicy.NAVI_GLASSES_MINIFY)
        assertFalse(GlassesNaviParityPolicy.shouldApplyPresets(sleeping = false, lowBattery = false, outdoor = false))
        // v1.8.5 H1 계약 변경(의도적): 수면(잠듦)은 더 이상 밝기 프리셋을 얹지 않는다(0.02 암흑 밝기 제거)
        assertFalse(GlassesNaviParityPolicy.shouldApplyPresets(sleeping = true, lowBattery = false, outdoor = false))
        assertTrue(GlassesNaviParityPolicy.shouldApplyPresets(sleeping = false, lowBattery = true, outdoor = false))
        assertTrue(GlassesNaviParityPolicy.shouldApplyPresets(sleeping = false, lowBattery = false, outdoor = true))

        // 기본 모드(eco 만 켜짐·깨어 있음) → 시스템 기본 밝기 그대로(내비 resolve 와 동일)
        assertEquals(200f / 255f, BrightnessSyncPolicy.target(200, -1f, ecoOn = true, sleeping = false, lowBattery = false, outdoor = false), 0.0001f)
        // v1.8.5 H1 계약 변경(의도적): v1.8.4 까지는 잠들면 0.02 였다 → 이제는 잠들어도 시스템 밝기 그대로
        assertEquals(200f / 255f, BrightnessSyncPolicy.target(200, -1f, ecoOn = true, sleeping = true, lowBattery = false, outdoor = false), 0.0001f)
        // 저전력 → 0.2 상한
        assertEquals(0.2f, BrightnessSyncPolicy.target(200, -1f, ecoOn = false, sleeping = false, lowBattery = true, outdoor = false), 0.0001f)
        // 야외 → 1.0
        assertEquals(1.0f, BrightnessSyncPolicy.target(100, -1f, ecoOn = false, sleeping = false, lowBattery = false, outdoor = true), 0.0001f)
        // super.onDraw 먼저 → drawRect
        assertTrue(GlassesNaviParityPolicy.isSuperOnDrawFirst(0, 10))
        assertFalse(GlassesNaviParityPolicy.isSuperOnDrawFirst(10, 0))
        assertFalse(GlassesNaviParityPolicy.isSuperOnDrawFirst(-1, 0))
    }

    // ── ③ 정지·세대 변경 TTS 큐 폐기 · TTL ──────────────────────────

    @Test fun `v1_8_1 TTS TTL - 오래 밀린 대기 문장 폐기 · 에포크 불일치 콜백 무시 · 정지 직후 재생 0건`() {
        assertEquals(10_000L, TtsQueueTtlPolicy.TTL_MS)
        assertFalse(TtsQueueTtlPolicy.isStale(1_000L, 11_000L))
        assertTrue(TtsQueueTtlPolicy.isStale(1_000L, 11_001L))
        assertFalse("생성 시각 없음(0)은 TTL 판정하지 않는다", TtsQueueTtlPolicy.isStale(0L, 999_999L))

        // 큐: 생성 시각 기준 TTL 을 넘긴 문장은 drainAll(now) 에서 빠진다
        val q = TtsSentenceQueue()
        q.addAll(listOf("안녕하세요.", "오늘 날씨가 좋네요."), nowMs = 1_000L)
        assertEquals(2, q.size)
        assertTrue("TTL 초과 → 뒤늦은 버스트 재생 방지", q.drainAll(nowMs = 1_000L + TtsQueueTtlPolicy.TTL_MS + 1).isEmpty())
        assertTrue(q.isEmpty)

        q.addAll(listOf("지금 읽을 문장."), nowMs = 20_000L)
        assertEquals(listOf("지금 읽을 문장."), q.drainAll(nowMs = 20_000L + TtsQueueTtlPolicy.TTL_MS))

        // 일부만 오래된 경우 — discardStale 은 오래된 것만 지운다
        val q2 = TtsSentenceQueue()
        q2.addAll(listOf("옛 문장."), nowMs = 1_000L)
        q2.addAll(listOf("새 문장."), nowMs = 6_000L)
        assertEquals(1, q2.discardStale(nowMs = 5_000L + TtsQueueTtlPolicy.TTL_MS + 1))
        assertEquals(1, q2.size)

        // 에포크가 붙은 발화 ID — 정지 뒤(에포크 증가) 늦게 온 onDone 은 현재 세대가 아니다
        assertEquals("utt-3-17", TtsQueueTtlPolicy.utteranceId(3, 17))
        assertEquals(3, TtsQueueTtlPolicy.epochOf("utt-3-17"))
        assertEquals(-1, TtsQueueTtlPolicy.epochOf("utt-17"))
        assertEquals(-1, TtsQueueTtlPolicy.epochOf(null))
        assertTrue(TtsQueueTtlPolicy.isCurrentEpoch("utt-3-17", 3))
        assertFalse("정지로 에포크가 4가 된 뒤 옛 콜백(3)은 무시", TtsQueueTtlPolicy.isCurrentEpoch("utt-3-17", 4))

        // shouldPlay — 세션 살아 있음 · 세대 일치 · TTL 미초과 모두 필요
        assertTrue(TtsQueueTtlPolicy.shouldPlay(1_000L, 2_000L, sessionActive = true, epochMatches = true))
        assertFalse("정지(세션 꺼짐) 직후 도착 → 재생 안 함", TtsQueueTtlPolicy.shouldPlay(1_000L, 2_000L, sessionActive = false, epochMatches = true))
        assertFalse("세대 불일치 → 재생 안 함", TtsQueueTtlPolicy.shouldPlay(1_000L, 2_000L, sessionActive = true, epochMatches = false))
        assertFalse("TTL 초과 → 재생 안 함", TtsQueueTtlPolicy.shouldPlay(1_000L, 12_000L, sessionActive = true, epochMatches = true))
    }
}
