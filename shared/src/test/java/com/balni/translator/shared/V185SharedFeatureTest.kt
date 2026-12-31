package com.balni.translator.shared

import com.balni.translator.shared.hud.BrightnessSyncPolicy
import com.balni.translator.shared.v18.LiveEndpointPolicy
import com.balni.translator.shared.v18.LiveProtocol
import com.balni.translator.shared.v181.GlassesNaviParityPolicy
import com.balni.translator.shared.v184.HudPeriodicRedrawPolicy
import com.balni.translator.shared.v185.BoundedSendQueue
import com.balni.translator.shared.v185.GlassesSleepBrightnessPolicy
import com.balni.translator.shared.v185.LiveAudioBacklogPolicy
import com.balni.translator.shared.v185.LiveSendQueuePolicy
import com.balni.translator.shared.v185.LiveTurnPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.8.5 (`versionCode 18`) 공용 정책 —
 *  ① `v1.8.5-LIVE-TARGET-LANG-BY-TURN-01`: 턴별 Live 대상 언어(`other`→ko · `me`→activeTargetLang) · echo=false ·
 *     세대 비교(`needsNewSession`) · 재개 핸들 규칙 · setup 방향 지시문
 *  ② `v1.8.5-FOREIGN-REALTIME-VOICE-AND-KO-TEXT-01` (B3·B5·B6): 오디오 백로그 600ms 상한 · 유한 송신 큐(8프레임) ·
 *     `inputTranscription` → `inputText` · `interrupted` 플래그 파싱
 *  ③ `v1.8.5-GLASSES-GREEN-NOISE-NEXT-CHECK-01`: 수면 밝기 0.02 제거(H1) · 주기 갱신 기본 꺼짐(D5)
 */
class V185SharedFeatureTest {

    private fun setupJson(target: String, source: String = "ko"): Map<String, Any?> {
        val root = MiniJson.parseObject(LiveProtocol.buildSetupMessage(target, source)) ?: error("setup JSON 파싱 실패")
        return root["setup"].asMap() ?: error("setup 없음")
    }

    // ── ① 턴별 대상 언어 ─────────────────────────────────────────

    @Test fun `v1_8_5 ① LiveTurnPolicy - 상대 차례는 ko · 내 차례는 activeTargetLang`() {
        assertEquals("ko", LiveTurnPolicy.targetForTurn("other", "ja"))
        assertEquals("ko", LiveTurnPolicy.targetForTurn("other", "en"))
        assertEquals("ja", LiveTurnPolicy.targetForTurn("me", "ja"))
        assertEquals("zh-tw", LiveTurnPolicy.targetForTurn("me", "zh-TW"))
        assertEquals("en", LiveTurnPolicy.targetForTurn("me", "auto"))
        assertEquals("en", LiveTurnPolicy.targetForTurn("me", ""))
        // 빈 턴·대문자·공백도 안전하게 상대 차례로 본다
        assertEquals("ko", LiveTurnPolicy.targetForTurn("", "ja"))
        assertEquals("ja", LiveTurnPolicy.targetForTurn(" ME ", "ja"))
        assertFalse("echoTargetLanguage 는 항상 false", LiveTurnPolicy.ECHO_TARGET_LANGUAGE)
    }

    @Test fun `v1_8_5 ① buildSetupMessage - other(ko) 는 한국어로 · echo false · 방향 지시문`() {
        val setup = setupJson("ko", "ja")
        val gen = setup["generationConfig"].asMap() ?: error("generationConfig 없음")
        val tc = gen["translationConfig"].asMap() ?: error("translationConfig 없음")
        assertEquals("ko", tc["targetLanguageCode"])
        assertEquals(false, tc["echoTargetLanguage"])
        val si = setup["systemInstruction"].asMap()!!
        val text = ((si["parts"] as List<*>)[0] as Map<*, *>)["text"] as String
        assertTrue("지시문에 Korean 포함: $text", text.contains("Korean"))
        assertTrue("출발 언어(일본어) 언급", text.contains("Japanese"))
        assertTrue("setup JSON 문자열에 echo false", LiveProtocol.buildSetupMessage("ko", "ja").contains("\"echoTargetLanguage\":false"))
        assertFalse("하드코딩 true 없음", LiveProtocol.buildSetupMessage("ko", "ja").contains("\"echoTargetLanguage\":true"))
    }

    @Test fun `v1_8_5 ① buildSetupMessage - me(ja) 는 한국어 발화를 일본어로 · echo false`() {
        val setup = setupJson("ja", "ko")
        val tc = setup["generationConfig"].asMap()!!["translationConfig"].asMap()!!
        assertEquals("ja", tc["targetLanguageCode"])
        assertEquals(false, tc["echoTargetLanguage"])
        val si = setup["systemInstruction"].asMap()!!
        val text = ((si["parts"] as List<*>)[0] as Map<*, *>)["text"] as String
        assertTrue("한국어 출발 언급: $text", text.contains("Korean"))
        assertTrue("목표 언어(일본어) 언급", text.contains("Japanese"))
        // 재개 setup 도 같은 대상·echo false
        val resume = LiveProtocol.buildResumeSetupMessage("ja", "H-1", "ko")
        assertTrue(resume.contains("\"targetLanguageCode\":\"ja\""))
        assertTrue(resume.contains("\"echoTargetLanguage\":false"))
        // 명시적으로 true 를 넘기면 그대로 반영(문서 기본값 실험용)
        assertTrue(LiveProtocol.buildSetupMessage("ja", "ko", echoTargetLanguage = true).contains("\"echoTargetLanguage\":true"))
    }

    @Test fun `v1_8_5 ① 세션 전환 - needsNewSession · isMineSession · resumptionHandleFor`() {
        assertTrue(LiveTurnPolicy.needsNewSession("ko", "ja"))
        assertTrue(LiveTurnPolicy.needsNewSession("ja", "ko"))
        assertFalse(LiveTurnPolicy.needsNewSession("ja", "ja"))
        assertFalse(LiveTurnPolicy.needsNewSession("ko", "ko"))
        assertFalse(LiveTurnPolicy.isMineSession("ko"))
        assertTrue(LiveTurnPolicy.isMineSession("ja"))
        assertEquals("", LiveTurnPolicy.resumptionHandleFor("ko", "ja", "h"))
        assertEquals("", LiveTurnPolicy.resumptionHandleFor("ja", "ko", "h"))
        assertEquals("h", LiveTurnPolicy.resumptionHandleFor("ja", "ja", "h"))
        assertEquals("h", LiveTurnPolicy.resumptionHandleFor("ko", "ko", "h"))
        assertTrue(LiveTurnPolicy.turnSwitchNotice("ko").contains("상대 말"))
        assertTrue(LiveTurnPolicy.turnSwitchNotice("ja", "일본어").contains("일본어"))
        assertEquals(" · 실시간", LiveTurnPolicy.liveBadgeSuffix())
    }

    // ── ② Live 오디오·입력 이벤트 ─────────────────────────────────

    @Test fun `v1_8_5 ② parseServerMessage - inputTranscription → inputText · interrupted · 한 메시지 동시 파싱`() {
        val ev = LiveProtocol.parseServerMessage(
            "{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"audio/pcm;rate=24000\",\"data\":\"QUJD\"}}]}," +
                "\"outputTranscription\":{\"text\":\"예약하셨나요\"},\"inputTranscription\":{\"text\":\"予約しましたか\"},\"turnComplete\":true}}"
        )
        assertEquals("예약하셨나요", ev.text)
        assertEquals("予約しましたか", ev.inputText)
        assertEquals("QUJD", ev.audioBase64)
        assertTrue(ev.hasAudio)
        assertTrue(ev.turnComplete)
        assertFalse(ev.interrupted)

        val intr = LiveProtocol.parseServerMessage("{\"serverContent\":{\"interrupted\":true}}")
        assertTrue("interrupted 플래그", intr.interrupted)

        val inputOnly = LiveProtocol.parseServerMessage("{\"serverContent\":{\"inputTranscription\":{\"text\":\"안녕하세요\"}}}")
        assertEquals("안녕하세요", inputOnly.inputText)
        assertTrue(inputOnly.text.isBlank())
    }

    @Test fun `v1_8_5 ② LiveAudioBacklogPolicy - 24kHz 16bit 48B per ms · 600ms 상한 · 마지막 조각은 건너뛰지 않는다`() {
        assertEquals(48, LiveAudioBacklogPolicy.OUTPUT_BYTES_PER_MS)
        assertEquals(0L, LiveAudioBacklogPolicy.msForBytes(0))
        assertEquals(600L, LiveAudioBacklogPolicy.msForBytes(48L * 600))
        assertEquals(1000L, LiveAudioBacklogPolicy.msForBytes(48L * 1000))
        assertEquals(600L, LiveAudioBacklogPolicy.MAX_BACKLOG_MS)
        assertEquals(28_800L, LiveAudioBacklogPolicy.MAX_BACKLOG_BYTES)

        assertFalse(LiveAudioBacklogPolicy.shouldDropBacklog(600L))
        assertTrue(LiveAudioBacklogPolicy.shouldDropBacklog(601L))
        assertTrue(LiveAudioBacklogPolicy.shouldDropBacklog(1_500L, hasNewer = true))
        assertFalse("뒤에 새 조각이 없으면 큰 조각도 재생한다", LiveAudioBacklogPolicy.shouldDropBacklog(5_000L, hasNewer = false))

        // base64 길이 → 디코드 바이트 추정 (4글자 = 3바이트)
        assertEquals(3L, LiveAudioBacklogPolicy.base64DecodedSize(4))
        assertEquals(0L, LiveAudioBacklogPolicy.base64DecodedSize(0))
        assertEquals(28800L, LiveAudioBacklogPolicy.base64DecodedSize(38_400))
    }

    @Test fun `v1_8_5 ② BoundedSendQueue - 8프레임 상한 · 가득 차면 가장 오래된 것부터 버린다 · poll 대기`() {
        assertEquals(8, LiveSendQueuePolicy.CAPACITY_FRAMES)
        assertEquals(800L, LiveSendQueuePolicy.CAPACITY_MS)
        assertFalse(LiveSendQueuePolicy.shouldDrop(8))
        assertTrue(LiveSendQueuePolicy.shouldDrop(9))
        assertEquals(0, LiveSendQueuePolicy.overflowCount(8))
        assertEquals(3, LiveSendQueuePolicy.overflowCount(11))

        val q = BoundedSendQueue<String>()
        for (i in 1..8) assertEquals(0, q.offer("f$i"))
        assertEquals(8, q.size())
        assertEquals("가장 오래된 f1 폐기", 1, q.offer("f9"))
        assertEquals(1, q.droppedTotal)
        assertEquals(8, q.size())
        // 남아 있는 것은 f2..f9 (최신 우선)
        assertEquals("f2", q.poll(10L))
        repeat(6) { q.poll(10L) }
        assertEquals("f9", q.poll(10L))
        assertEquals(0, q.size())
        assertNull("비어 있으면 null", q.poll(5L))
        q.clear()
        assertEquals(0, q.size())
    }

    @Test fun `v1_8_5 User-Agent 1_8_5`() {
        assertEquals("BalniTranslator/1.8.7", LiveEndpointPolicy.USER_AGENT)
        val req = LiveEndpointPolicy.buildUpgradeRequest("dummy-key", "dGhlIHNhbXBsZSBub25jZQ==")
        assertTrue(req.contains("User-Agent: BalniTranslator/1.8.7\r\n"))
    }

    // ── ③ 안경 밝기(수면 0.02 제거) · 주기 갱신 끔 ──────────────────

    @Test fun `v1_8_5 ③ H1 수면 밝기 - 잠들어도 시스템 밝기 그대로(0_02 아님) · 프리셋은 저전력_야외만`() {
        assertEquals(128f / 255f, BrightnessSyncPolicy.target(128, 0.5f, ecoOn = true, sleeping = true, lowBattery = false, outdoor = false), 0.0001f)
        assertEquals("시스템 밝기 없음 → 폴백 그대로", 0.5f, BrightnessSyncPolicy.target(-1, 0.5f, ecoOn = true, sleeping = true, lowBattery = false, outdoor = false), 0.0001f)
        assertEquals(200f / 255f, BrightnessSyncPolicy.target(200, -1f, ecoOn = true, sleeping = true, lowBattery = false, outdoor = false), 0.0001f)
        // 수면이어도 저전력·야외 프리셋은 보존
        assertEquals(0.2f, BrightnessSyncPolicy.target(200, -1f, ecoOn = false, sleeping = true, lowBattery = true, outdoor = false), 0.0001f)
        assertEquals(1.0f, BrightnessSyncPolicy.target(100, -1f, ecoOn = false, sleeping = true, lowBattery = false, outdoor = true), 0.0001f)
        // applyPresets 자체도 수면으로 낮추지 않는다
        assertEquals(0.8f, BrightnessSyncPolicy.applyPresets(0.8f, ecoOn = true, sleeping = true, lowBattery = false, outdoor = false), 0.0001f)
        assertFalse("수면 프리셋 없음", GlassesNaviParityPolicy.shouldApplyPresets(sleeping = true, lowBattery = false, outdoor = false))
        assertTrue(GlassesNaviParityPolicy.shouldApplyPresets(sleeping = false, lowBattery = true, outdoor = false))
        assertTrue(GlassesNaviParityPolicy.shouldApplyPresets(sleeping = false, lowBattery = false, outdoor = true))

        assertFalse(GlassesSleepBrightnessPolicy.SLEEP_LOWERS_BRIGHTNESS)
        assertFalse(GlassesSleepBrightnessPolicy.appliesSleepPreset(true))
        assertEquals(0.5f, GlassesSleepBrightnessPolicy.brightnessWhileSleeping(0.5f), 0.0001f)
        assertTrue("하한 0.40 이상", GlassesSleepBrightnessPolicy.MIN_AWAKE_BRIGHTNESS >= 0.40f)
        assertEquals(0.40f, GlassesSleepBrightnessPolicy.withFloor(0.02f), 0.0001f)
        assertEquals(1.0f, GlassesSleepBrightnessPolicy.withFloor(1.0f, outdoor = true), 0.0001f)
    }

    @Test fun `v1_8_5 ③ D5 주기 갱신 - 내비와 1대1 로 기본 꺼짐`() {
        assertFalse(HudPeriodicRedrawPolicy.ENABLED)
        assertFalse(HudPeriodicRedrawPolicy.shouldRedraw(attached = true, allowed = true))
        assertEquals(700L, HudPeriodicRedrawPolicy.INTERVAL_MS)
    }
}
