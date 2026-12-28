package com.balni.translator.shared

import com.balni.translator.shared.audio.AdaptiveVadDetector
import com.balni.translator.shared.audio.ListenRangePolicy
import com.balni.translator.shared.audio.UtteranceChunker
import com.balni.translator.shared.emergency.EmergencyCardPolicy
import com.balni.translator.shared.emergency.MedicalCard
import com.balni.translator.shared.engine.AutoLangDetect
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.GeminiStream
import com.balni.translator.shared.engine.TranslationRequest
import com.balni.translator.shared.extract.KeyInfoExtractor
import com.balni.translator.shared.fallback.FallbackPolicy
import com.balni.translator.shared.hud.BubblePagePolicy
import com.balni.translator.shared.hud.HudAlign
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.lang.LangRegistry
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.SppOutboundQueue
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.text.HangulPronunciation
import com.balni.translator.shared.text.PronunciationGuide
import com.balni.translator.shared.text.TextCut
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import com.balni.translator.shared.v172.AmbientTurnPolicy
import com.balni.translator.shared.v172.BlockedNetPolicy
import com.balni.translator.shared.v172.GlassesSeqTracker
import com.balni.translator.shared.v172.LivingConveniencePolicy
import com.balni.translator.shared.v172.MicCapturePolicy
import com.balni.translator.shared.v172.MicMeterPolicy
import com.balni.translator.shared.v172.MicSourceMode
import com.balni.translator.shared.v172.MicSourcePolicy
import com.balni.translator.shared.v172.PretripOfflinePolicy
import com.balni.translator.shared.v172.TurnBootstrap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.7.2 (`versionCode 10`) 신규 계약 — P0 53~56(연속 음성 VAD · 마이크 음량/소스 · 안경 seq 재동기화 · 주변 전체 상대 듣기 유지)과
 * 전 세계 점검 P1/P2/P3 항목 회귀 테스트.
 */
class V172SharedFeatureTest {

    // ── 53 VAD-CONTINUOUS-SPEECH-P0-01 ──────────────────────────────────
    @Test fun `v1_7_2 P0 VAD - 영상 먼저 재생 뒤 번역 시작(연속 음성 주입) 즉시 SPEECH_START · 조용한 배경 소음 오발화 없음`() {
        // 영상/말이 먼저 나오는 상태에서 시작 — 첫 프레임부터 연속 음성(에너지가 출렁인다)
        val speech = AdaptiveVadDetector()
        val frames = listOf(700.0, 1500.0, 600.0, 1800.0, 800.0, 1200.0)
        var startAt = -1
        frames.forEachIndexed { i, rms ->
            if (speech.onFrame(rms, 100) == AdaptiveVadDetector.Event.SPEECH_START && startAt < 0) startAt = i
        }
        assertTrue("연속 음성 시작 직후 즉시 SPEECH_START (frame=$startAt)", startAt in 0..3)
        // 소음 바닥이 음성으로 오염되지 않았다(문턱이 볼륨 위로 치솟지 않는다)
        assertTrue("noiseFloor 상한 이내", speech.noiseFloor <= speech.maxNoiseFloor)
        assertTrue("문턱이 말소리 위로 치솟지 않음", speech.currentThreshold() <= 600.0)

        // v1.7.2 + v1.7.3: 조용한 배경 소음(200)은 소음 바닥으로 학습되어 오발화하지 않는다
        //  (v1.7.3 정책 변경 — 650 같은 중간 볼륨 정지 음성은 이제 소음으로 흡수하지 않고 감지한다)
        val quietBg = AdaptiveVadDetector()
        var falseStart = false
        repeat(26) { if (quietBg.onFrame(200.0, 100) == AdaptiveVadDetector.Event.SPEECH_START) falseStart = true }
        assertFalse("200 조용한 배경 소음 오발화 없음", falseStart)
        // 그 위의 큰 목소리(1800)는 잡는다
        var sawStart = false
        repeat(4) { if (quietBg.onFrame(1800.0, 100) == AdaptiveVadDetector.Event.SPEECH_START) sawStart = true }
        assertTrue(sawStart)
        // noiseFloor 상한
        val loud = AdaptiveVadDetector()
        repeat(40) { loud.onFrame(5000.0, 100) }
        assertTrue("noiseFloor 상한 적용", loud.noiseFloor <= loud.maxNoiseFloor)
        // v1.7.3-VAD-NOISEFLOOR-SPIKE-TABLET-FIX-01: 650 은 이제 '중간 볼륨 음성 대역' — 정지 상태여도 소음으로 흡수하지 않고 감지한다(태블릿 영상 음성)
        val tablet = AdaptiveVadDetector()
        var tabletStart = false
        var tabletLeaked = false
        repeat(26) {
            if (tablet.onFrame(650.0, 100) == AdaptiveVadDetector.Event.SPEECH_START) tabletStart = true
            if (tablet.noiseFloor > tablet.maxNoiseFloor) tabletLeaked = true
        }
        assertTrue("일정 볼륨 650 스피커 음성은 감지된다(v1.7.3)", tabletStart)
        assertFalse("noiseFloor 가 중간 볼륨을 흡수하지 않는다", tabletLeaked)
    }

    // ── 54 MIC-LEVEL-METER-AND-SOURCE-P0-01 ─────────────────────────────
    @Test fun `v1_7_2 P0 마이크 소스 - 자동은 음성인식→MIC 폴백 · MIC·VOICE_RECOGNITION 단독 선택`() {
        assertEquals(listOf(MicSourcePolicy.SRC_VOICE_RECOGNITION, MicSourcePolicy.SRC_MIC), MicSourcePolicy.sourcesFor(MicSourceMode.AUTO))
        assertEquals(listOf(MicSourcePolicy.SRC_MIC), MicSourcePolicy.sourcesFor(MicSourceMode.MIC))
        assertEquals(listOf(MicSourcePolicy.SRC_VOICE_RECOGNITION), MicSourcePolicy.sourcesFor(MicSourceMode.VOICE_RECOGNITION))
        assertTrue(MicSourcePolicy.shouldFallbackToMic(MicSourceMode.AUTO, MicSourcePolicy.SRC_VOICE_RECOGNITION, 2600, 2.0))
        assertFalse("아직 시간이 짧다", MicSourcePolicy.shouldFallbackToMic(MicSourceMode.AUTO, MicSourcePolicy.SRC_VOICE_RECOGNITION, 1000, 2.0))
        assertFalse("입력이 정상이면 폴백 안 함", MicSourcePolicy.shouldFallbackToMic(MicSourceMode.AUTO, MicSourcePolicy.SRC_VOICE_RECOGNITION, 3000, 120.0))
        assertFalse("수동 MIC/VR 는 자동 폴백 없음", MicSourcePolicy.shouldFallbackToMic(MicSourceMode.VOICE_RECOGNITION, MicSourcePolicy.SRC_VOICE_RECOGNITION, 9000, 0.0))
        assertFalse("HFP 는 그대로", MicSourcePolicy.shouldFallbackToMic(MicSourceMode.AUTO, MicSourcePolicy.SRC_VOICE_RECOGNITION, 9000, 0.0, hfp = true))
    }

    @Test fun `v1_7_2 P0 음량 막대 - RMS 막대 10칸 · 현재 문턱 · 수집 상태 구분`() {
        val bar = MicMeterPolicy.bar(600.0, 250.0)
        assertEquals(10, bar.length)
        assertTrue(bar.contains('▮'))
        val line = MicMeterPolicy.line(600.0, 250.0, "소리 감지됨", "음성인식")
        assertTrue(line.contains("600") && line.contains("문턱 250") && line.contains("소리 감지됨"))
        assertEquals("듣는 중", MicMeterPolicy.captureState(true, false, false, true, false, false, false, false, false, 80.0, 250.0))
        assertEquals("소리 감지됨", MicMeterPolicy.captureState(true, false, false, true, false, false, false, false, false, 300.0, 250.0))
        assertEquals("일시정지 (무음 대기)", MicMeterPolicy.captureState(true, true, false, true, false, false, false, false, false, 300.0, 250.0))
        assertEquals("일시정지 (음성제보 녹음)", MicMeterPolicy.captureState(true, false, true, true, false, false, false, false, false, 0.0, 250.0))
        assertEquals("일시정지 (통화 중)", MicMeterPolicy.captureState(true, false, false, true, false, false, false, true, false, 0.0, 250.0))
        assertEquals("소리 감지됨 → 번역 중", MicMeterPolicy.captureState(true, false, false, true, true, false, false, false, true, 300.0, 250.0))
        assertEquals("대기", MicMeterPolicy.captureState(false, false, false, false, false, false, false, false, false, 0.0, 0.0))
    }

    // ── 55 GLASSES-SEQ-RESYNC-P0-01 ─────────────────────────────────────
    @Test fun `v1_7_2 P0 안경 seq 재동기화 - 0,1,2,4,5 누락 뒤 4,5 정상 수신`() {
        val t = GlassesSeqTracker()
        assertEquals(GlassesSeqTracker.Decision.WAIT_START, t.accept(3))
        assertEquals(GlassesSeqTracker.Decision.ACCEPT, t.accept(0))
        assertEquals(GlassesSeqTracker.Decision.ACCEPT, t.accept(1))
        assertEquals(GlassesSeqTracker.Decision.ACCEPT, t.accept(2))
        // 3 누락 — 새 seq=0 을 기다리지 않고 즉시 재동기화
        assertEquals(GlassesSeqTracker.Decision.RESYNC, t.accept(4))
        assertEquals(5, t.expectedSeq)
        assertEquals(GlassesSeqTracker.Decision.ACCEPT, t.accept(5))
        assertEquals(GlassesSeqTracker.Decision.ACCEPT, t.accept(6))
        // 이미 지나간 조각은 중복 드롭
        assertEquals(GlassesSeqTracker.Decision.DROP_DUPLICATE, t.accept(5))
        // 새 녹음 시작(0)은 재동기화
        assertEquals(GlassesSeqTracker.Decision.RESYNC, t.accept(0))
        assertEquals(GlassesSeqTracker.Decision.ACCEPT, t.accept(1))
        t.reset()
        assertEquals(GlassesSeqTracker.Decision.WAIT_START, t.accept(2))
    }

    // ── 56 AMBIENT-KEEP-LISTEN-OTHER-P0-01 ──────────────────────────────
    @Test fun `v1_7_2 P0 주변 전체(WIDE) - RESULT_OTHER 뒤 DISPLAY_DONE 이 와도 LISTEN_OTHER 유지 · 1대1 은 LISTEN_ME`() {
        val wide = TurnStateMachine()
        wide.handle(TurnEvent.START)
        assertEquals(TurnState.LISTEN_OTHER, wide.state)
        wide.handle(TurnEvent.VAD_END)
        wide.handle(TurnEvent.RESULT_OTHER)
        assertEquals(TurnState.SHOW_OTHER, wide.state)
        val ev = AmbientTurnPolicy.displayDoneEvent(ListenRangePolicy.WIDE, wide.state)
        assertEquals(TurnEvent.LONG_PRESS_OTHER, ev)
        wide.handle(ev)
        assertEquals(TurnState.LISTEN_OTHER, wide.state)
        assertEquals("other", wide.turn)
        // 1:1 은 기존 동작(내 차례)
        val one = TurnStateMachine()
        one.handle(TurnEvent.START); one.handle(TurnEvent.VAD_END); one.handle(TurnEvent.RESULT_OTHER)
        one.handle(AmbientTurnPolicy.displayDoneEvent(ListenRangePolicy.ONE, one.state))
        assertEquals(TurnState.LISTEN_ME, one.state)
        assertTrue(AmbientTurnPolicy.keepListeningOther(ListenRangePolicy.WIDE))
        assertFalse(AmbientTurnPolicy.autoContinueToMe(ListenRangePolicy.WIDE))
        assertTrue(AmbientTurnPolicy.autoContinueToMe(ListenRangePolicy.ONE))
    }

    // ── 1 BLANK-MAIN-PAGE-DROP-FIX-01 ───────────────────────────────────
    @Test fun `v1_7_2 빈 main 페이지 - encodeSubtitle → decodeSubtitle → HudLayoutEngine 왕복 · koSource original 로 통과`() {
        val blankMain = SubtitleMessage(
            id = "r1-p2", mode = HudMode.MY_PRON, main = "", original = "Hello, nice to meet you",
            pronunciation = "", badge = "[KO → EN] 내 말 · 한글 발음", koSource = "안녕하세요, 만나서 반가워요"
        )
        val wire = TranslatorCodec.encodeSubtitle(blankMain)
        val decoded = TranslatorCodec.decodeSubtitle(wire)
        assertNotNull("main 이 비어도 koSource/original 이 있으면 통과", decoded)
        assertEquals("", decoded!!.main)
        assertEquals("Hello, nice to meet you", decoded.original)
        assertEquals("안녕하세요, 만나서 반가워요", decoded.koSource)
        val frame = HudLayoutEngine.build(decoded, avatarBubble = true)
        assertTrue("HUD 에 내용이 그려진다", frame.texts.any { it.text.contains("안녕하세요") })
        assertTrue("겹침 0", HudOverlapChecker.check(frame).isEmpty())
        // 모두 비면 여전히 버린다
        assertNull(TranslatorCodec.decodeSubtitle(TranslatorCodec.encodeSubtitle(SubtitleMessage(main = ""))))
        // 발음 없는 2페이지 폴백용: original 만 있는 페이지도 통과
        val origOnly = SubtitleMessage(id = "r1-p2", mode = HudMode.MY_PRON, main = "", original = "page two foreign", koSource = "")
        assertNotNull(TranslatorCodec.decodeSubtitle(TranslatorCodec.encodeSubtitle(origOnly)))
    }

    // ── 2 BLOCKED-NET-FAST-FALLBACK-01 ──────────────────────────────────
    @Test fun `v1_7_2 차단망 학습 - 1회 타임아웃 뒤 5분간 시도 1회 · 자동감지 오프라인 순차 폴백`() {
        val now = 1_000_000L
        assertEquals(0L, BlockedNetPolicy.recordFailure(0L, now, FallbackPolicy.KIND_TIMEOUT, notValidated = false))
        val until = BlockedNetPolicy.recordFailure(0L, now, FallbackPolicy.KIND_TIMEOUT, notValidated = true)
        assertEquals(now + BlockedNetPolicy.WINDOW_MS, until)
        assertTrue(BlockedNetPolicy.isBlocked(until, now + 1000))
        assertFalse(BlockedNetPolicy.isBlocked(until, until + 1))
        assertEquals(1, BlockedNetPolicy.attemptsFor(3, blocked = true, hasAudio = true, dataSaver = false))
        assertEquals(2, BlockedNetPolicy.attemptsFor(3, blocked = false, hasAudio = true, dataSaver = false))
        assertEquals(1, BlockedNetPolicy.attemptsFor(3, blocked = false, hasAudio = true, dataSaver = true))
        assertEquals(3, BlockedNetPolicy.attemptsFor(3, blocked = false, hasAudio = false, dataSaver = false))
        assertTrue(BlockedNetPolicy.autoLangFirstOfflineTurn(true, "", offline = true))
        assertFalse(BlockedNetPolicy.autoLangFirstOfflineTurn(true, "ja", offline = true))
        assertFalse(BlockedNetPolicy.autoLangFirstOfflineTurn(false, "", offline = true))
        val picked = BlockedNetPolicy.pickOfflineAutoLang(
            "Comment allez-vous?",
            listOf("en" to "Comment allez-vous?", "ja" to null, "zh" to "你好吗？")
        )
        assertEquals("zh" to "你好吗？", picked)
        assertEquals(listOf("en", "ja", "zh"), BlockedNetPolicy.AUTO_LANG_OFFLINE_CANDIDATES)
        assertTrue(BlockedNetPolicy.autoLangOfflineNotice().contains("언어를 직접"))
    }

    // ── 5·35·36·51 KEYINFO 글로벌 ───────────────────────────────────────
    @Test fun `v1_7_2 키정보 - 일본 万億円 · NT$ HK$ S$ RM · 통화코드 · 루블 reais soles TL · 유럽식 · Uhr · 年月日`() {
        assertEquals(listOf("8만5000엔"), KeyInfoExtractor.extract("8万5000円").items)
        assertEquals(listOf("1억2000만엔"), KeyInfoExtractor.extract("1億2000万円").items)
        assertEquals(listOf("NT$ 100"), KeyInfoExtractor.extract("NT$100").items)
        assertEquals(listOf("HK$ 50"), KeyInfoExtractor.extract("HK$ 50").items)
        assertEquals(listOf("S$ 20"), KeyInfoExtractor.extract("S$20").items)
        assertEquals(listOf("RM 25"), KeyInfoExtractor.extract("RM 25").items)
        assertEquals(listOf("1.250,00 EUR"), KeyInfoExtractor.extract("Total 1.250,00 EUR").items)
        assertEquals(listOf("5000 JPY"), KeyInfoExtractor.extract("5000 JPY").items)
        assertEquals(listOf("1000루블"), KeyInfoExtractor.extract("1000 руб").items)
        assertEquals(listOf("500루블"), KeyInfoExtractor.extract("500 рублей").items)
        assertEquals(listOf("500리라"), KeyInfoExtractor.extract("500 lira").items)
        assertEquals(listOf("50헤알"), KeyInfoExtractor.extract("50 reais").items)
        assertEquals(listOf("20솔"), KeyInfoExtractor.extract("20 soles").items)
        assertEquals(listOf("500TL"), KeyInfoExtractor.extract("500 TL").items)
        assertEquals(listOf("¥1,500"), KeyInfoExtractor.extract("￥１，５００").items)
        assertEquals(listOf("14:30"), KeyInfoExtractor.extract("Treffen um 14.30 Uhr").items)
        assertEquals(listOf("2027-02-28"), KeyInfoExtractor.extract("2027年2月28日").items)
    }

    @Test fun `v1_7_2 키정보 - 인도 lakh crore ₹1,00,000 · 아랍 12시간제 · 통화 · 게이트 · 전각·지역 숫자`() {
        assertEquals(listOf("₹1,00,000"), KeyInfoExtractor.extract("₹1,00,000").items)
        assertEquals(listOf("20만"), KeyInfoExtractor.extract("2 lakh").items)
        assertEquals(listOf("1,500만"), KeyInfoExtractor.extract("1.5 crore").items)
        assertEquals(listOf("18:30"), KeyInfoExtractor.extract("الموعد ٦:٣٠ مساءً").items)
        assertEquals(listOf("09:15"), KeyInfoExtractor.extract("٩:١٥ صباحاً").items)
        assertEquals(listOf("Gate 12"), KeyInfoExtractor.extract("بوابة 12").items)
        assertEquals(listOf("500리얄"), KeyInfoExtractor.extract("500 ريال").items)
        // 벵골·크메르·미얀마·구자라트·타밀 숫자 정규화
        assertEquals(listOf("500%"), KeyInfoExtractor.extract("৫০০%").items)
        assertEquals(listOf("500%"), KeyInfoExtractor.extract("៥០០%").items)
        assertEquals(listOf("500%"), KeyInfoExtractor.extract("၅၀၀%").items)
        assertEquals(listOf("500%"), KeyInfoExtractor.extract("૫૦૦%").items)
        assertEquals(listOf("500%"), KeyInfoExtractor.extract("௫௦௦%").items)
        // 중·힌디 오전·오후 표지
        assertEquals(listOf("15:30"), KeyInfoExtractor.extract("下午3点30分").items)
        assertEquals(listOf("09:00"), KeyInfoExtractor.extract("सुबह 9 बजे").items)
    }

    // ── 37 EMERGENCY-NUM-FALSEPOS-01 / 52 ───────────────────────────────
    @Test fun `v1_7_2 응급번호 독립 토큰 - Room 112 Flight 119 버스 119번 010-9112-3456 오탐 제거`() {
        assertFalse(HangulPronunciation.isEmergency("Room 112"))
        assertFalse(HangulPronunciation.isEmergency("Flight 119"))
        assertFalse(HangulPronunciation.isEmergency("버스 119번"))
        assertFalse(HangulPronunciation.isEmergency("010-9112-3456"))
        assertTrue(HangulPronunciation.isEmergency("119 불러주세요"))
        assertTrue(HangulPronunciation.isEmergency("Please call 911"))
        assertTrue(HangulPronunciation.isEmergency("112"))
        // 인도네시아어 응급 키워드
        for (k in listOf("rumah sakit", "tolong", "apotek", "pingsan")) assertTrue(k, HangulPronunciation.isEmergency(k))
    }

    // ── 6·39·40 응급 카드 ───────────────────────────────────────────────
    @Test fun `v1_7_2 응급 카드 - 국가 선택 · 벨기에 112 · en-GB 999 vs US 911 · 신규 국가 · 의료 카드 병기`() {
        assertEquals("BE", EmergencyCardPolicy.resolve("nl", "BE").code)
        assertEquals("112", EmergencyCardPolicy.resolve("fr-BE", null).general)
        assertEquals("BE", EmergencyCardPolicy.forLang("fr-BE").code)
        assertEquals("GB", EmergencyCardPolicy.forLang("en-GB").code)
        assertEquals("999", EmergencyCardPolicy.forLang("en-GB").general)
        assertEquals("US", EmergencyCardPolicy.forLang("en").code)
        assertEquals("911", EmergencyCardPolicy.forLang("en").general)
        assertEquals("NO", EmergencyCardPolicy.forLang("no").code)
        assertEquals("DK", EmergencyCardPolicy.forLang("da").code)
        assertEquals("FI", EmergencyCardPolicy.forLang("fi").code)
        for (cc in listOf("CL", "CO", "PE", "CU", "UA", "IL", "EG", "MA", "KE", "NG", "BD", "PK", "IE", "IS", "LU", "CZ", "HU", "RO", "BG", "HR", "SI", "SK", "EE", "LV", "LT", "RS", "GR")) {
            assertNotNull("국가 $cc", EmergencyCardPolicy.forCountry(cc))
        }
        assertFalse(EmergencyCardPolicy.forCountry("US")!!.dials().any { it.first.contains("예시") })
        val card = MedicalCard("A+", "페니실린", "혈압약", "천식", "삼성화재", "010-0000-0000")
        assertTrue(EmergencyCardPolicy.medicalCardText(card).contains("혈액형 / Blood type: A+"))
        assertTrue(EmergencyCardPolicy.medicalCardText(card, "th").contains("กรุ๊ปเลือด"))
    }

    // ── 7 GERMAN-LONG-SPLIT-FIX-01 ──────────────────────────────────────
    @Test fun `v1_7_2 독일어 일본어 - 종료 무음 1_1초 · 분할 8_5초 · 문장 끝 우선 절단`() {
        assertEquals(1_100, ListenRangePolicy.vadParams("one", "de").endSilenceMs)
        assertEquals(1_100, ListenRangePolicy.vadParams("one", "ja").endSilenceMs)
        assertEquals(700, ListenRangePolicy.vadParams("one", "en").endSilenceMs)
        assertEquals(8_500 to 12_000, ListenRangePolicy.chunkParams("de"))
        assertEquals(4_500 to 12_000, ListenRangePolicy.chunkParams("en"))
        // 최대 분할 직전에는 짧은(80ms) 은 텀에서도 자른다
        val chunker = UtteranceChunker(minChunkMs = 8_500, maxChunkMs = 12_000)
        var cut = false
        repeat(106) { if (chunker.onFrame(800.0, 100, 250.0)) cut = true } // 10.6초 — 12초 전(문장 끝 은 텀 대기)
        assertFalse(cut)
        if (chunker.onFrame(60.0, 100, 250.0)) cut = true
        assertTrue("문장 끝 우선 은 텀(80ms)에서 절단", cut)
    }

    // ── 8·11·15·45·46·48·50 HUD ─────────────────────────────────────────
    @Test fun `v1_7_2 말풍선 글자 크기 키 · 발음 가이드 말풍선 렌더 · 태국어 줄간격 · 상태줄 ASCII · 겹침 0`() {
        val base = SubtitleMessage(main = "웨어 이즈 더 게이트?", original = "Where is the gate?", koSource = "게이트가 어디예요?",
            pronunciation = "웨어 이즈 더 게이트?", badge = "[KO → EN] 내 말 · 한글 발음", mode = HudMode.MY_PRON, fontSize = "auto")
        fun biggest(sub: SubtitleMessage): Float = HudLayoutEngine.build(sub, avatarBubble = true).texts.maxOf { it.sizePx }
        val small = HudLayoutEngine.build(base.copy(fontSize = "small"), avatarBubble = true)
        val large = HudLayoutEngine.build(base.copy(fontSize = "large"), avatarBubble = true)
        assertTrue("작게 < 크게 글자", small.texts.map { it.sizePx }.max() < large.texts.map { it.sizePx }.max())
        assertTrue("겹침 0(small)", HudOverlapChecker.check(small).isEmpty())
        assertTrue("겹침 0(large)", HudOverlapChecker.check(large).isEmpty())
        // 말풍선 모드에서도 발음 강약·억양 카드가 렌더된다
        val guide = PronunciationGuide.fromPronunciation("웨어 이즈", listOf(PronunciationGuide.Companion.Marker("웨", "▲", 0, 0)), "en")
        val withGuide = base.copy(pronGuide = guide!!.encode())
        val gf = HudLayoutEngine.build(withGuide, avatarBubble = true)
        assertTrue("가이드 헤더 렌더", gf.texts.any { it.text.contains("한글 발음 ·") })
        assertTrue("가이드 겹침 0", HudOverlapChecker.check(gf).isEmpty())
        // 태국어 줄간격 1.35
        assertEquals(1.35f, HudLayoutEngine.lineFactor("สวัสดีครับ"), 0.0001f)
        assertEquals(1.22f, HudLayoutEngine.lineFactor("hello"), 0.0001f)
        // 상태줄 ASCII 대체
        val status = HudLayoutEngine.bottomStatusLine(com.balni.translator.shared.protocol.StatusMessage(micOn = true, locked = true, batteryPercent = 10), connected = true, micLabel = "폰")
        assertTrue(status.contains("MIC 폰") && status.contains("LOCK 잠금") && status.contains("! 저전력"))
        assertFalse(status.any { it.code > 0x1F000 || it == '⚠' || it.toString().contains("🔒") || it.toString().contains("🔓") })
        // 광둥어 6성 성조
        val yue = PronunciationGuide.fromGemini(listOf("토|▲|0|1"), "토", "yue")
        assertNotNull(yue)
        assertTrue(yue!!.isChinese && yue.header().contains("광둥어") && yue.legend().contains("6성"))
    }

    @Test fun `v1_7_2 HUD - 상대 원문 페이지 분배 · 답장 3칸+안내 생략 · RTL 답장 정렬`() {
        val longOrig = "This is a very long foreign sentence that used to be cut at one hundred twenty characters and two lines. ".repeat(4)
        val pages = BubblePagePolicy.paginateOtherOriginal(longOrig, "EN")
        assertTrue("원문 페이지 2개 이상", pages.size >= 2)
        assertTrue("페이지 글자 손실 없음", pages.flatten().joinToString(" ").replace(" ", "").length >= longOrig.replace(" ", "").length - 4)
        val replyOpts = listOf(
            ReplyOption("Yes, please", "예스 플리즈", "네"),
            ReplyOption("No, thank you", "노 땡큐", "아니요"),
            ReplyOption("Could you repeat that?", "쿠쥬 리피트 댓", "다시 말해 주세요", kind = ReplyOption.KIND_CUSTOM)
        )
        val sub = SubtitleMessage(main = "질문이 있어요", original = longOrig, badge = "[EN → KO] 상대 말", mode = HudMode.OTHER_KO)
        val frame = HudLayoutEngine.build(sub, replies = replyOpts, notice = "데이터 절약 — 글자 우선 전송 · 발화 15초 상한", avatarBubble = true)
        assertFalse("3칸 답장 + 안내 줄 생략", frame.texts.any { it.text.contains("데이터 절약") })
        assertTrue("겹침 0", HudOverlapChecker.check(frame).isEmpty())
        val rtlOpts = listOf(ReplyOption("نعم من فضلك", "남 민 파들리크", "예"))
        val rtlFrame = HudLayoutEngine.build(SubtitleMessage(main = "سؤال", badge = "[AR → KO] 상대 말", mode = HudMode.OTHER_KO), replies = rtlOpts, avatarBubble = true)
        assertTrue("RTL 답장 오른쪽 정렬", rtlFrame.texts.any { it.align == HudAlign.RIGHT && it.text.contains("نعم") })
        assertTrue(HudOverlapChecker.check(rtlFrame).isEmpty())
        // 레거시 비말풍선도 pageWrap · RTL 적용
        val legacy = HudLayoutEngine.build(SubtitleMessage(main = "مرحبا بكم في المطار", badge = "[AR → KO] 상대 말", mode = HudMode.OTHER_KO), avatarBubble = false)
        assertTrue(legacy.texts.any { it.align == HudAlign.RIGHT && it.text.contains("مرحبا") })
        assertTrue(HudOverlapChecker.check(legacy).isEmpty())
    }

    // ── 34·42·43·44 TEXTCUT ─────────────────────────────────────────────
    @Test fun `v1_7_2 줄바꿈 - 키릴 힌디 베트남 프랑스 스웨덴 튀르키예 폴란드 그리스 벵골 타밀 낱말 중간 절단 없음`() {
        val texts = listOf(
            "Спасибо большое за помощь сегодня вечером",
            "कृपया मुझे मदद करें",
            "Xin chào bạn khỏe không",
            "Bonjour comment allez-vous aujourd'hui",
            "Tack så mycket för hjälpen idag",
            "Merhaba nasılsınız bugün",
            "Dziękuję bardzo za pomoc dzisiaj",
            "Καλημέρα τι κάνετε σήμερα",
            "আপনি কেমন আছেন আজ",
            "நீங்கள் எப்படி இருக்கிறீர்கள்"
        )
        for (t in texts) {
            val w = TextCut.wrap(t, 220f, 24f, 10)
            val origWords = t.split(" ").toSet()
            for (line in w.lines) for (word in line.split(" ").filter { it.isNotBlank() }) {
                assertTrue("낱말 중간 절단: '$word' in '$t' lines=${w.lines}", word in origWords)
            }
            assertTrue("글자 손실 없음: $t", w.lines.joinToString(" ").replace(Regex("\\s+"), "").length >= t.replace(Regex("\\s+"), "").length - 1)
        }
    }

    @Test fun `v1_7_2 줄바꿈 - 아랍어 유니코드 시각 보호 · 금칙 토큰 경계 · 한일 숫자 단위 보호 · 독일어 하이픈 분절`() {
        val ar = TextCut.wrap("الموعد ١٠:٤٥ اليوم في المطار", 448f, 30f, 10)
        assertTrue("١٠:٤٥ 한 토큰", ar.lines.any { it.contains("١٠:٤٥") })
        assertTrue("splitTokens 없음", ar.splitTokens.isEmpty())

        // 물음표가 줄 첫머리에 오지 않는다(토큰 경계 금칙)
        val q = "This is a question that wraps right before the mark?"
        val qw = TextCut.wrap(q, 300f, 24f, 10)
        assertFalse("줄 첫머리 ? 금지", qw.lines.any { it.trimStart().startsWith("?") })
        val dot = "First sentence ends here. Second sentence follows."
        val dw = TextCut.wrap(dot, 280f, 24f, 10)
        assertFalse("줄 첫머리 . 금지", dw.lines.any { it.trimStart().startsWith(".") })

        // 한·일 숫자+단위
        val ko = TextCut.wrap("오후 3시 30분에 2층 105호로 오세요", 448f, 24f, 10)
        val joined = ko.lines.joinToString(" ")
        for (u in listOf("3시", "2층", "105호")) assertTrue("$u 보호: $joined", joined.contains(u))
        val ja = TextCut.wrap("3時15分に2番の窓口で500円です", 448f, 24f, 10)
        val jJoined = ja.lines.joinToString(" ")
        for (u in listOf("3時", "2番", "500円")) assertTrue("$u 보호: $jJoined", jJoined.contains(u))

        // 독일어 긴 복합어 하이픈 분절
        val word = "Reisekrankenversicherungsnachweis"
        val gw = TextCut.wrap(word, 180f, 24f, 10, "de")
        assertTrue("여러 줄로 분절", gw.lines.size >= 2)
        assertTrue("첫 줄이 하이픈으로 끝", gw.lines.first().endsWith("-"))
        assertEquals(word, gw.lines.joinToString("").replace("-", ""))
    }

    // ── 10·49 LANG ──────────────────────────────────────────────────────
    @Test fun `v1_7_2 언어 - 감지 변이 보존(en-GB zh-Hant-TW) · 중남미 es-419 · en-AU · zh-yue · 미지원 보존`() {
        assertEquals("en-GB", LangRegistry.normalizeDetected("en-GB"))
        assertEquals("en-GB", LangRegistry.normalizeDetected("en-gb"))
        assertEquals("zh-tw", LangRegistry.normalizeDetected("zh-Hant-TW"))
        assertEquals("yue", LangRegistry.normalizeDetected("zh-HK"))
        assertEquals("es-419", LangRegistry.normalize("es-AR"))
        assertEquals("es-419", LangRegistry.normalize("es-CO"))
        assertEquals("es-419", LangRegistry.normalize("es-CL"))
        assertEquals("es-419", LangRegistry.normalize("es-PE"))
        assertEquals("en-AU", LangRegistry.normalize("en-au"))
        assertEquals("yue", LangRegistry.normalize("zh-yue"))
        assertEquals("en-AU", LangRegistry.normalizeDetected("en-AU"))
        // 지원 밖 언어 감지 — Unsupported 로 남지만 정규화 코드는 보존된다
        val d = AutoLangDetect.decide("TR", 0.9, 1200)
        assertTrue(d is AutoLangDetect.Decision.Unsupported)
        assertEquals("TR", AutoLangDetect.normalizeDetected("TR"))
        // 지원 밖이라도 감지어가 있으면 effectiveTargetLang 이 그 언어를 쓴다
        assertEquals("tr", AutoLangDetect.effectiveTargetLang(autoLangMode = true, detected = "tr", manualTargetLang = "en"))
    }

    // ── 9·47 GEMINI ─────────────────────────────────────────────────────
    @Test fun `v1_7_2 프롬프트 - 화자 성별(태국어 ครับ ผม) · 지역 표현(vosotros 망글리시) · 스트림 유니코드 이스케이프`() {
        val male = GeminiProtocol.systemPrompt("auto", "th", speakerGender = "male")
        assertTrue(male.contains("MALE") && male.contains("ครับ/ผม"))
        val female = GeminiProtocol.systemPrompt("auto", "th", speakerGender = "female")
        assertTrue(female.contains("FEMALE") && female.contains("ค่ะ/ฉัน"))
        val es = GeminiProtocol.systemPrompt("auto", "es-ES", speakerGender = "auto")
        assertTrue(es.contains("vosotros"))
        val ms = GeminiProtocol.systemPrompt("auto", "ms", speakerGender = "auto")
        assertTrue(ms.contains("Manglish"))
        val req = TranslationRequest("r", Direction.KO_TO_TARGET, "th", text = "안녕하세요", speakerGender = "male")
        val body = GeminiProtocol.buildBody(req)
        assertTrue(body.contains("MALE"))
        assertEquals("안녕", GeminiStream.partialStringField("{\"translation_ko\":\"\\uc548\\ub155\"}", "translation_ko"))
        assertEquals("가나", GeminiStream.partialStringField("{\"x\":\"\\uAC00\\uB098\"}", "x"))
    }

    // ── 23·24 SPP 큐 ────────────────────────────────────────────────────
    @Test fun `v1_7_2 SPP 큐 - CLEAR 뒤 새 자막 순서 역전 없음 · APK 가득 차도 제어 메시지 예약 칸`() {
        val q = SppOutboundQueue(capacity = 4)
        assertTrue(q.offer(SppOutboundQueue.Item("old-sub", SppOutboundQueue.Kind.SUBTITLE)))
        assertTrue(q.offer(SppOutboundQueue.Item("clear", SppOutboundQueue.Kind.CLEAR)))
        assertTrue(q.offer(SppOutboundQueue.Item("new-sub", SppOutboundQueue.Kind.SUBTITLE)))
        assertEquals("clear", q.take()?.json)
        assertEquals("new-sub", q.take()?.json)
        assertTrue(q.isEmpty())

        val full = SppOutboundQueue(capacity = 2, controlReserve = 2)
        assertTrue(full.offerBlocking(SppOutboundQueue.Item("apk1", SppOutboundQueue.Kind.APK_CHUNK)))
        assertTrue(full.offerBlocking(SppOutboundQueue.Item("apk2", SppOutboundQueue.Kind.APK_CHUNK)))
        assertFalse(full.offerBlocking(SppOutboundQueue.Item("apk3", SppOutboundQueue.Kind.APK_CHUNK), maxWaitMs = 20))
        assertTrue("APK 로 가득 차도 clear 예약 칸 허용", full.offer(SppOutboundQueue.Item("clear", SppOutboundQueue.Kind.CLEAR)))
        assertTrue("APK 로 가득 차도 mic_req 예약 칸 허용", full.offer(SppOutboundQueue.Item("mic", SppOutboundQueue.Kind.MIC_REQ)))
        val first = full.take()?.json
        assertTrue("제어 메시지가 먼저 나간다: $first", first == "mic" || first == "clear")
        // seq 부여 — offer 순서대로 단조 증가
        val q2 = SppOutboundQueue(capacity = 4)
        q2.offer(SppOutboundQueue.Item("a", SppOutboundQueue.Kind.OTHER))
        q2.offer(SppOutboundQueue.Item("b", SppOutboundQueue.Kind.OTHER))
        val a = q2.take()!!; val b = q2.take()!!
        assertTrue(a.seq in 1 until b.seq)
        // v1.7.2: 3칸 답장과 안내 — 페이지 카운터 유지
        val sub = SubtitleMessage(main = "질문", mode = HudMode.OTHER_KO, page = 2, pages = 3)
        assertEquals(3, sub.pages)
    }

    // ── 17·18 턴 보정 · 번역 중 캡처 유지 ────────────────────────────────
    @Test fun `v1_7_2 턴 보정 - SHOW_OTHER REPLY_WAIT 에서 직접 입력·발화 상태 고착 방지`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START)
        m.handle(TurnEvent.VAD_END)
        m.handle(TurnEvent.RESULT_OTHER)
        assertEquals(TurnState.SHOW_OTHER, m.state)
        assertTrue("other 턴으로 보정", TurnBootstrap.ensureState(m, "other"))
        assertEquals(TurnState.LISTEN_OTHER, m.state)
        assertEquals(TurnState.TRANSLATING, m.handle(TurnEvent.VAD_END).state)
        assertEquals(TurnState.SHOW_OTHER, m.handle(TurnEvent.RESULT_OTHER).state)
        assertEquals(TurnState.REPLY_WAIT, m.handle(TurnEvent.REPLY_WAIT_OPEN).state)
        assertTrue("me 턴으로 보정", TurnBootstrap.ensureState(m, "me"))
        assertEquals(TurnState.LISTEN_ME, m.state)
        assertFalse("이미 맞으면 false", TurnBootstrap.ensureState(m, "me"))
    }

    @Test fun `v1_7_2 번역 중 캡처 - 결과가 먼저 와도 시작한 다음 발화를 끝까지 받는다`() {
        assertTrue(MicCapturePolicy.shouldArm(translatingMic = true, vadSpeaking = true, outPresent = true))
        assertTrue(MicCapturePolicy.shouldKeep(captureArmedWhileTranslating = true, vadSpeaking = true, outPresent = true))
        assertFalse(MicCapturePolicy.shouldKeep(true, vadSpeaking = false, outPresent = true))
        assertTrue(
            MicCapturePolicy.allowed(
                normalMic = false, translatingMic = false, continuingMic = false,
                captureArmedWhileTranslating = true, vadSpeaking = true, bufferPresent = true
            )
        )
        assertFalse(
            MicCapturePolicy.allowed(false, false, false, true, vadSpeaking = true, bufferPresent = false)
        )
    }

    // ── 3·16 편의 정책 ──────────────────────────────────────────────────
    @Test fun `v1_7_2 출국 전 오프라인 준비 - 국가별 계획 · 응급번호 · ML Kit 지원 판단`() {
        val th = PretripOfflinePolicy.plan("th")
        assertEquals("th", th.lang)
        assertFalse("태국어는 ML Kit 미지원", th.mlKitSupported)
        assertEquals("TH", th.emergency.code)
        assertEquals(5, th.steps.size)
        assertTrue(th.steps.any { it.contains("응급번호") })
        val ja = PretripOfflinePolicy.plan("ja")
        assertTrue(ja.mlKitSupported)
        assertEquals("JP", ja.emergency.code)
        assertEquals("BE", EmergencyCardPolicy.resolve("fr-BE").code)
    }

    @Test fun `v1_7_2 생활 편의 - 팁 15 18 20 · 날짜 DD·MM 병기 · 벨기에 3개 공용어`() {
        val tips = LivingConveniencePolicy.tipLines(100.0)
        assertEquals(3, tips.size)
        assertTrue(tips[0].contains("15% = 15.00 (합계 115.00)"))
        assertTrue(tips[1].contains("18% = 18.00"))
        assertTrue(tips[2].contains("20% = 20.00"))
        assertEquals("DD/MM = 4월 3일 · MM/DD = 3월 4일", LivingConveniencePolicy.ambiguousDateHint("약속은 03/04 입니다"))
        assertNull(LivingConveniencePolicy.ambiguousDateHint("15/30"))
        assertEquals(listOf("nl", "fr", "de"), LivingConveniencePolicy.belgiumPreset().languages)
        assertEquals("112", LivingConveniencePolicy.belgiumPreset().emergency)
        assertTrue(LivingConveniencePolicy.japaneseFuriganaLine("아리가토").contains("후리가나"))
    }

    @Test fun `v1_7_2 허용 상수 - HudGlyphPolicy 상태줄 ASCII 및 키 하드코딩 없음(공용)`() {
        val req = TranslationRequest("r", Direction.TARGET_TO_KO, "en", text = "hi")
        val body = GeminiProtocol.buildBody(req)
        assertTrue(body.contains("\"maxOutputTokens\":800"))
        assertFalse(body.contains("AIza"))
    }
}
