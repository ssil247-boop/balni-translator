package com.balni.translator.shared

import com.balni.translator.shared.audio.LongUtterancePolicy
import com.balni.translator.shared.audio.UtteranceChunker
import com.balni.translator.shared.audio.UtteranceQueue
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.GeminiSecurity
import com.balni.translator.shared.engine.GeminiStream
import com.balni.translator.shared.engine.TranslationRequest
import com.balni.translator.shared.extract.KeyInfoExtractor
import com.balni.translator.shared.hud.BatteryDisplayPolicy
import com.balni.translator.shared.hud.HudAlign
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.hud.HudRegion
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.7 (`versionCode 8`) 신규 기능 계약 — HUD 배경 제거 · 배터리 표시 · 빠른 발화(스트리밍/분할/큐) · 장문 토큰 · 키스트립 · 턴 오류 유지 */
class V17SharedFeatureTest {

    private fun assertClean(frame: com.balni.translator.shared.hud.HudFrame, label: String) {
        val f = HudOverlapChecker.check(frame)
        assertTrue("$label 겹침 ${f.size}건: $f", f.isEmpty())
    }

    // ── ① HUD-BG-BLACK-CLEAR-01 ─────────────────────────────────────────
    @Test fun `v1_7 HUD 배경 - 완전 투명(0) · 모든 모드에서 채움 박스 0 · 겹침 0`() {
        val replies = listOf(
            ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
            ReplyOption("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요"),
            ReplyOption("직접 말하기", "지크프 말하기", "직접 말해요", com.balni.translator.shared.protocol.ReplyOption.KIND_CUSTOM)
        )
        val subs = listOf(
            SubtitleMessage(main = "예약하셨나요? 창가 자리로 부탁드려요", original = "Do you have a reservation?", badge = "[EN → KO] 상대 말", strip = "19:00 · 2명", turn = "other"),
            SubtitleMessage(mode = HudMode.MY_PRON, main = "웨어 이즈 더 게이트?", original = "Where is the gate?", pronunciation = "웨어 이즈 더 게이트?", koSource = "게이트가 어디예요?", badge = "[KO → EN] 내 말", turn = "me"),
            SubtitleMessage(mode = HudMode.MY_PRON, main = "토이레와 도코데스카?", original = "トイレはどこですか？", pronunciation = "토이레와 도코데스카?", koSource = "화장실이 어디예요?", badge = "[KO → JA] 내 말", turn = "me")
        )
        for (sub in subs) for (bubble in listOf(true, false)) for (eco in listOf(false, true)) for (bat in listOf(-1, 15, 80)) {
            // 답장 제안은 상대 말(OTHER_KO) 뒤에만 붙는다 — 내 말(MY_PRON) 카드에는 붙이지 않는다
            val useReplies = if (sub.mode == HudMode.OTHER_KO) replies else emptyList()
            val frame = HudLayoutEngine.build(
                subtitle = sub, status = StatusMessage(connected = true, batteryPercent = bat, eco = eco),
                connected = true, batteryPercent = bat, replies = useReplies, ecoMode = eco, avatarBubble = bubble
            )
            assertClean(frame, "bubble=$bubble eco=$eco bat=$bat")
            assertEquals("v1.7.3: HUD 바탕은 불투명 순수 검정(0xFF000000)", 0xFF000000.toInt(), frame.background)
            assertTrue("v1.7: 채움 박스 0 — 글자·아이콘·테두리만", frame.boxes.none { it.filled })
            assertTrue("v1.7: 박스는 모두 얇은 테두리(1px)", frame.boxes.all { it.strokeWidth <= 1f })
        }
        // 대기 화면도 순수 검정
        val idle = HudLayoutEngine.build(subtitle = null, connected = false, batteryPercent = -1)
        assertEquals(0xFF000000.toInt(), idle.background)
        assertClean(idle, "idle")
    }

    // ── ② PHONE-BATTERY-DISPLAY-01 ─────────────────────────────────────
    @Test fun `v1_7 배터리 표시 - 폰·안경 % 상시 · 미연결·미수신은 --%`() {
        assertEquals(87, BatteryDisplayPolicy.percentFrom(87, 100))
        assertEquals(50, BatteryDisplayPolicy.percentFrom(50, 100))
        assertEquals(-1, BatteryDisplayPolicy.percentFrom(-1, 100))
        assertEquals(-1, BatteryDisplayPolicy.percentFrom(10, 0))
        assertEquals("🔋 폰 87% · 안경 64%", BatteryDisplayPolicy.line(87, 64, glassesConnected = true))
        assertEquals("🔋 폰 87% · 안경 --%", BatteryDisplayPolicy.line(87, 64, glassesConnected = false))
        assertEquals("🔋 폰 87% · 안경 --%", BatteryDisplayPolicy.line(87, -1, glassesConnected = true))
        assertEquals("🔋 폰 --% · 안경 --%", BatteryDisplayPolicy.line(-1, -1, glassesConnected = false))
        assertTrue(BatteryDisplayPolicy.isLow(20))
        assertFalse(BatteryDisplayPolicy.isLow(21))
        assertFalse(BatteryDisplayPolicy.isLow(-1))
    }

    // ── ③ FAST-SPEECH-STREAM-CHUNK-01 ──────────────────────────────────
    @Test fun `v1_7 스트리밍 - SSE 조각 파싱 · 부분 결과 · 엔드포인트(키는 헤더만)`() {
        val streamUrl = GeminiModelPolicy.streamEndpoint("gemini-3.5-flash-lite")
        assertTrue(streamUrl.endsWith(":streamGenerateContent?alt=sse"))
        GeminiSecurity.assertSafeUrl(streamUrl, "key-12345678")

        val ev = GeminiStream.parseLine("data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"{\\\"translation_ko\\\":\\\"예약하셨나요\\\"\"}]}}]}")
        assertTrue(ev != null && ev.text.contains("translation_ko"))
        assertTrue(GeminiStream.parseLine("data: [DONE]")!!.done)
        assertTrue(GeminiStream.parseLine("event: message") == null)
        val blocked = GeminiStream.parseLine("data: {\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}")
        assertTrue(blocked != null && blocked.blocked)

        // 아직 안 닫힌 JSON 조각에서도 필드를 꺼낸다
        val partialJson = "{\"translation_ko\":\"예약하셨나요? 창가\",\"pronunciation_hangul\":\"예\\\"약\""
        assertEquals("예약하셨나요? 창가", GeminiStream.partialStringField(partialJson, "translation_ko"))
        assertEquals("예\"약", GeminiStream.partialStringField(partialJson, "pronunciation_hangul"))
        val req = TranslationRequest("r1", Direction.TARGET_TO_KO, "en")
        val partial = GeminiStream.partialResult(partialJson, req)
        assertTrue(partial != null && partial.translationKo == "예약하셨나요? 창가")

        // 완성된 조각이면 전체 결과
        val full = "{\"translation_ko\":\"예약하셨나요?\",\"pronunciation_hangul\":\"\",\"target_text\":\"Do you have a reservation?\",\"detected_lang\":\"EN\",\"confidence\":0.9,\"safety_flag\":\"\",\"meaning_note\":\"\",\"reply_suggestions\":[]}"
        val done = GeminiStream.partialResult(full, req)!!
        assertEquals("예약하셨나요?", done.translationKo)
        assertEquals("Do you have a reservation?", done.targetText)
        assertTrue(GeminiStream.partialResult("", req) == null)
    }

    @Test fun `v1_7 중간 분할 - 4_5초 뒤 호흡 틈에서 자른다 · 틈 없으면 12초 강제 · 큐는 최신 위주`() {
        val chunker = UtteranceChunker()
        val th = 250.0
        var cuts = 0
        // 4.4초까지는 아무리 조용해도 자르지 않는다
        repeat(44) { if (chunker.onFrame(600.0, 100, th)) cuts++ }
        assertEquals(0, cuts)
        repeat(5) { if (chunker.onFrame(600.0, 100, th)) cuts++ }   // 4.9초 — 아직 틈 없음
        assertEquals(0, cuts)
        // 짧은 호흡 틈(문턱의 55% 아래) 180ms → 자른다
        repeat(2) { if (chunker.onFrame(100.0, 100, th)) cuts++ }
        assertEquals(1, cuts)
        assertEquals(0, chunker.chunkMs)
        // 아무 틈도 없이 계속 말하면 12초에서 강제 분할
        cuts = 0
        repeat(125) { if (chunker.onFrame(800.0, 100, th)) cuts++ }
        assertEquals("12초 강제 분할 1회", 1, cuts)
        assertTrue(LongUtterancePolicy.isLong(12_001L))
        assertFalse(LongUtterancePolicy.isLong(12_000L))

        val q = UtteranceQueue<String>(2)
        q.enqueue("a"); q.enqueue("b"); q.enqueue("c")
        assertEquals(2, q.size)
        assertEquals("b", q.poll())
        assertEquals("c", q.poll())
        assertTrue(q.isEmpty)
    }

    // ── ⑦ LONG-UTTERANCE-BUDGET-01 ─────────────────────────────────────
    @Test fun `v1_7 장문 토큰 - 방향별 상향 · lean 재요청 · MAX_TOKENS 감지`() {
        assertEquals(800, GeminiProtocol.maxOutputTokens(Direction.TARGET_TO_KO))
        assertEquals(1200, GeminiProtocol.maxOutputTokens(Direction.KO_TO_TARGET))
        assertEquals(1600, GeminiProtocol.maxOutputTokens(Direction.KO_TO_TARGET, lean = true))
        val ko = TranslationRequest("r", Direction.KO_TO_TARGET, "ja", text = "오늘 오후에 만날 수 있을까요?")
        val body = GeminiProtocol.buildBody(ko)
        assertTrue(body.contains("\"maxOutputTokens\":1200"))
        val leanSchema = GeminiProtocol.responseSchema(lean = true)
        assertTrue(leanSchema.contains("reply_suggestions"))
        assertFalse("lean 스키마는 follow_ups 생략", leanSchema.contains("follow_ups"))
        assertFalse("lean 스키마는 pronunciation_guide 생략", leanSchema.contains("pronunciation_guide"))
        assertTrue("일반 스키마에는 follow_ups 유지", GeminiProtocol.responseSchema().contains("follow_ups"))
        assertTrue("일반 스키마에는 pronunciation_guide 유지", GeminiProtocol.responseSchema().contains("pronunciation_guide"))
        val lean = GeminiProtocol.buildBody(ko, lean = true)
        assertTrue(lean.contains("\"maxOutputTokens\":1600"))
        assertFalse("lean 본문(스키마)에 follow_ups 없음", lean.contains("\"follow_ups\":{\"type\""))
        assertTrue("일반 본문에는 follow_ups 스키마 유지", body.contains("\"follow_ups\":{\"type\""))

        val truncatedJson = "{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\",\"content\":{\"parts\":[{\"text\":\"{\\\"translation_ko\\\":\\\"오늘 오후에 만날 수 있을까요\\\"}\"}]}}]}"
        val ins = GeminiProtocol.inspectResponse(truncatedJson, ko)
        assertTrue("MAX_TOKENS 감지", ins.truncated)
    }

    // ── ⑧ KEYINFO-CJK-VN-TH-01 ─────────────────────────────────────────
    @Test fun `v1_7 키스트립 - 중국어·베트남어·태국어·프랑스어 숫자·금액·시간`() {
        // 중국어
        assertTrue(KeyInfoExtractor.extract("这个3万元").text.contains("3万元"))
        assertTrue(KeyInfoExtractor.extract("一共500元").text.contains("500元"))
        assertTrue(KeyInfoExtractor.extract("太贵了，100块吧").text.contains("100块"))
        assertTrue(KeyInfoExtractor.extract("大概3万左右").text.contains("3만"))
        assertTrue(KeyInfoExtractor.extract("三個500塊").text.contains("500塊"))
        // 베트남어
        assertTrue(KeyInfoExtractor.extract("50k đồng").text.contains("50k동"))
        assertTrue(KeyInfoExtractor.extract("150.000đ").text.contains("150.000₫"))
        assertTrue(KeyInfoExtractor.extract("giá 50k").text.contains("50k"))
        // 태국어
        assertTrue(KeyInfoExtractor.extract("500บาท").text.contains("500바트"))
        assertTrue(KeyInfoExtractor.extract("ราคา 500฿").text.contains("500฿"))
        assertTrue(KeyInfoExtractor.extract("฿500").text.contains("฿500"))
        // 프랑스어 시각
        assertTrue(KeyInfoExtractor.extract("à 14h30").text.contains("14:30"))
        assertTrue(KeyInfoExtractor.extract("vers 9h").text.contains("09:00"))
    }

    // ── ⑩ TURN-ERROR-KEEP-01 ───────────────────────────────────────────
    @Test fun `v1_7 번역 실패해도 말한 사람 턴 유지 - 내 말 실패는 LISTEN_ME · 상대 실패는 LISTEN_OTHER`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START)
        m.handle(TurnEvent.TAP_ME)
        assertEquals("me", m.turn)
        m.handle(TurnEvent.VAD_END)
        assertEquals(TurnState.TRANSLATING, m.state)
        val afterMine = m.handle(TurnEvent.ERROR)
        assertEquals(TurnState.LISTEN_ME, afterMine.state)
        assertEquals("me", m.turn)
        // 상대 말 실패는 그대로 상대 차례
        val m2 = TurnStateMachine()
        m2.handle(TurnEvent.START); m2.handle(TurnEvent.VAD_END)
        assertEquals(TurnState.LISTEN_OTHER, m2.handle(TurnEvent.ERROR).state)
        assertEquals("other", m2.turn)
    }

    // ── ⑪ DATE-AMBIG-NOTE-01 ───────────────────────────────────────────
    @Test fun `v1_7 meaning_note - 날짜·숫자 오해 위험 힌트 프롬프트 1줄(추가 호출 0)`() {
        val p = GeminiProtocol.SYSTEM_PROMPT
        assertTrue(p.contains("MM/DD vs DD/MM"))
        assertTrue(p.contains("14h30"))
        assertTrue(p.contains("fifteen/fifty"))
        assertTrue(p.contains("meaning_note (ambiguous numbers/dates"))
        // 스키마에 새 필드를 추가하지 않는다 — meaning_note 만 쓴다
        val schema = GeminiProtocol.responseSchema()
        assertFalse(schema.contains("date_note"))
        assertFalse(schema.contains("ambiguity"))
    }

    // ── ⑤ HUD-MINE-CARD-FIT-01 ─────────────────────────────────────────
    @Test fun `v1_7 내 말 3단 말풍선 - 잘린 줄은 … 표시 · 레거시 분기 발음 중복 없음`() {
        val longKo = "오늘 오후 세 시쯤에 호텔 근처 카페에서 만나는 게 어떨까요? 그때까지 여유가 있으시면 좋겠습니다"
        val sub = SubtitleMessage(
            mode = HudMode.MY_PRON, main = "우에 갓 이즈 더 게이트?", original = "Where is the gate over there?",
            pronunciation = "우에 갓 이즈 더 게이트?", koSource = longKo,
            badge = "[KO → EN] 내 말", turn = "me", langName = "영어"
        )
        val bubble = HudLayoutEngine.build(subtitle = sub, status = StatusMessage(connected = true, turn = "me"), connected = true, avatarBubble = true)
        assertClean(bubble, "long mine bubble")
        val koLines = bubble.texts.filter { it.region == HudRegion.MAIN && it.bold && it.sizePx >= 22f }.map { it.text }
        assertTrue("긴 한국어 원문이 잘리면 `…` 가 보인다: $koLines", koLines.any { it.endsWith("…") })

        // 레거시(비-말풍선) 분기 — 발음이 큰 줄과 같으면 중간 줄에 다시 그리지 않는다
        val legacySub = SubtitleMessage(
            mode = HudMode.MY_PRON, main = "웨어 이즈 더 게이트?", original = "", pronunciation = "웨어 이즈 더 게이트?",
            koSource = "게이트가 어디예요?", badge = "[KO → EN] 내 말", turn = "me"
        )
        val legacy = HudLayoutEngine.build(subtitle = legacySub, status = StatusMessage(connected = true, turn = "me"), connected = true, avatarBubble = false)
        assertClean(legacy, "legacy mine")
        val pronCount = legacy.texts.count { it.text == "웨어 이즈 더 게이트?" }
        assertEquals("발음은 한 번만 — 중복 없음", 1, pronCount)
        val bubbleLegacy = HudLayoutEngine.build(subtitle = legacySub.copy(koSource = ""), status = StatusMessage(connected = true, turn = "me"), connected = true, avatarBubble = true)
        val pronCount2 = bubbleLegacy.texts.count { it.text.contains("웨어 이즈 더 게이트?") }
        assertEquals("말풍선 레거시 분기도 발음 중복 없음", 1, pronCount2)
    }

    @Test fun `v1_7 페이지 분배 - 긴 내 말은 페이지마다 한국어·외국어 조각이 나뉜다`() {
        val koPieces = com.balni.translator.shared.text.TextCut.paginate(
            "오늘 오후 세 시쯤에 호텔 근처 카페에서 만나는 게 어떨까요? 그때까지 여유가 있으시면 좋겠습니다. 아니면 조금 늦게 저녁에 봐도 괜찮아요",
            300f, 26f, 3, "th"
        )
        val foreignPieces = com.balni.translator.shared.text.TextCut.paginate(
            "How about meeting at a cafe near the hotel around three this afternoon? I hope you have time until then. Or we could meet a little later in the evening.",
            448f, 24f, 3, "th"
        )
        assertTrue("한국어 원문이 여러 페이지로 나뉜다", koPieces.size >= 2)
        assertTrue("외국어 원문이 여러 페이지로 나뉜다", foreignPieces.size >= 2)
        assertTrue(koPieces[0].joinToString(" ") != koPieces[1].joinToString(" "))
    }
}
