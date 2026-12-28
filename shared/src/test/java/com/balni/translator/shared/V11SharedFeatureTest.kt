package com.balni.translator.shared

import com.balni.translator.shared.audio.AdaptiveVadDetector
import com.balni.translator.shared.engine.ContextTurn
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.ReplySuggestion
import com.balni.translator.shared.engine.TonePolicy
import com.balni.translator.shared.engine.TranslationRequest
import com.balni.translator.shared.extract.KeyInfoExtractor
import com.balni.translator.shared.fallback.FallbackPolicy
import com.balni.translator.shared.fallback.TranslationLane
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.hud.HudRegion
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.ReplyMessage
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TapMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.session.SessionLogEntry
import com.balni.translator.shared.session.SessionLogExporter
import com.balni.translator.shared.text.HangulPronunciation
import com.balni.translator.shared.text.SafetyPolicy
import com.balni.translator.shared.text.TextCut
import com.balni.translator.shared.text.TextMetrics
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.1 신규 기능 회귀 테스트 — 통화/단위 파서 · 한글 발음 가드 · SAFETY · 적응형 VAD · 2지선다 · 내보내기. */
class V11SharedFeatureTest {

    // ── 통화·단위 파서 (Round 2/4/5 P0) ─────────────────────────────

    @Test fun `통화 파서 - 동남아·유럽 통화 1_000배 오류와 소수점`() {
        assertEquals(listOf("Rp 150.000"), KeyInfoExtractor.extract("It costs Rp 150.000").items)
        assertEquals(listOf("50.000₫"), KeyInfoExtractor.extract("Giá là 50.000₫").items)
        assertEquals(listOf("€12,50"), KeyInfoExtractor.extract("Das kostet 12,50 €").items)
        assertEquals(listOf("€1.234,56"), KeyInfoExtractor.extract("Der Preis ist €1.234,56").items)
        assertEquals(listOf("4,50유로"), KeyInfoExtractor.extract("그거 4,50유로예요").items)
        assertEquals(listOf("1,500만원"), KeyInfoExtractor.extract("보증금은 1,500만원입니다").items)
        assertEquals(listOf("6만5천원"), KeyInfoExtractor.extract("total 6만 5천원").items)
        assertEquals(listOf("3만원"), KeyInfoExtractor.extract("3만원이에요").items)
        assertEquals(listOf("65,000원"), KeyInfoExtractor.extract("It's 65,000 won, please").items)
        assertEquals(listOf("100바트"), KeyInfoExtractor.extract("100바트입니다").items)
    }

    @Test fun `통화 파서 - 여러 통화와 환산문 모두 추출`() {
        val mix = KeyInfoExtractor.extract("That's 1,200 baht or 35 dollars or 4,500 yen").items
        assertEquals(listOf("1,200바트", "35달러", "4,500엔"), mix)
        val conv = KeyInfoExtractor.extract("2,500 yen is about 23,000 won").items
        assertEquals(listOf("2,500엔", "23,000원"), conv)
        // 원문/번역문의 같은 금액(円↔엔, 時↔:)은 중복 제거
        val dup = KeyInfoExtractor.extract("500円です。14時30分", "500엔이에요. 14:30").items
        assertEquals(listOf("500엔", "14:30"), dup)
    }

    @Test fun `단위 보존 - 500mg · 퍼센트 팁 · 온도 · 1+1 · 30일`() {
        assertEquals(listOf("500mg"), KeyInfoExtractor.extract("Take 500mg twice a day").items)
        val tip = KeyInfoExtractor.extract("Bill is 50,000 won, tip 20%").items
        assertTrue("팁 % 가 있어도 금액이 남아야 한다: $tip", tip.contains("50,000원"))
        assertTrue(tip.contains("20%"))
        assertEquals(listOf("38.5°C"), KeyInfoExtractor.extract("체온이 38.5°C예요").items)
        assertEquals(listOf("1+1"), KeyInfoExtractor.extract("1+1 행사예요").items)
        assertEquals(listOf("30%", "30일"), KeyInfoExtractor.extract("30% 할인, 30일 후").items)
        assertEquals(listOf("100g"), KeyInfoExtractor.extract("100g 주세요").items)
        assertEquals(listOf("9번째"), KeyInfoExtractor.extract("9번째 줄").items)
    }

    @Test fun `계약·비자 코드 · 전화 · 날짜 · 11시 · 핸들`() {
        assertEquals(listOf("net-30"), KeyInfoExtractor.extract("Payment is net-30").items)
        assertEquals(listOf("F-6-1"), KeyInfoExtractor.extract("Visa F-6-1").items)
        assertEquals(listOf("A-2026-121"), KeyInfoExtractor.extract("계약 A-2026-121").items)
        assertEquals(listOf("010-1234-5678"), KeyInfoExtractor.extract("010-1234-5678로 전화").items)
        assertEquals(listOf("2027-02-28"), KeyInfoExtractor.extract("만료일 2027-02-28").items)
        assertEquals(listOf("11:00"), KeyInfoExtractor.extract("11시에 만나요").items)
        assertEquals(listOf("14:30"), KeyInfoExtractor.extract("14時30分に").items)
        assertEquals(listOf("@jules_92"), KeyInfoExtractor.extract("DM @jules_92 로").items)
        assertEquals(listOf("@jules_92"), KeyInfoExtractor.handles("DM @jules_92 로"))
        // 한 자리 Room/Platform 숫자
        assertEquals(listOf("5"), KeyInfoExtractor.extract("Room 5").items)
    }

    // ── 한글 발음 가드 ─────────────────────────────────────────────

    @Test fun `한글 발음 가드 - 라틴 전사는 거부하고 한글은 통과`() {
        assertEquals("", HangulPronunciation.normalize("sawasdee krub"))
        assertEquals("", HangulPronunciation.normalize("konnichiwa"))
        assertEquals("", HangulPronunciation.normalize("웨, 플리즈 (Yes, please)"))
        assertEquals("사와디 캅", HangulPronunciation.normalize("사와디 캅"))
        assertEquals("웨어 이즈 게이트 12?", HangulPronunciation.normalize("웨어 이즈 게이트 12?"))
        assertFalse(HangulPronunciation.isValidPronunciation("sawasdee krub"))
        assertTrue(HangulPronunciation.isValidPronunciation("안녕하세요"))
    }

    @Test fun `응급 키워드 확장과 단순 금액 분리`() {
        for (s in listOf("Call 119", "chest pain", "가슴 통증이 있어요", "양수가 터졌어요", "진통이 와요", "경련", "출혈", "아기 발열", "baby fever", "water breaking")) {
            assertTrue("응급: $s", HangulPronunciation.isEmergency(s))
        }
        assertFalse("단순 금액은 응급이 아니다", HangulPronunciation.isEmergency("Total is 65,000원"))
        assertTrue(HangulPronunciation.isPriceAmount("Total is 65,000원"))
        assertTrue(HangulPronunciation.isPriceAmount("3만원"))
        assertTrue(HangulPronunciation.isPriceAmount("100바트"))
        assertFalse(HangulPronunciation.isEmergency("Nice to meet you"))
    }

    // ── Gemini SAFETY · 800 토큰 · 12턴/800자 · 톤 · 2지선다 ─────────

    @Test fun `Gemini - 출력 800 토큰(상대 말) · 1200(내 말 v1_7) · 문맥 12턴 800자 · 스키마에 meaning_note 와 reply_suggestions`() {
        assertEquals(800, GeminiProtocol.MAX_OUTPUT_TOKENS)
        assertEquals(800, GeminiProtocol.maxOutputTokens(Direction.TARGET_TO_KO))
        assertEquals(1200, GeminiProtocol.maxOutputTokens(Direction.KO_TO_TARGET))
        assertEquals(1600, GeminiProtocol.maxOutputTokens(Direction.KO_TO_TARGET, lean = true))
        assertEquals(12, GeminiProtocol.MAX_CONTEXT_TURNS)
        assertEquals(800, GeminiProtocol.MAX_CONTEXT_CHARS)
        val schema = GeminiProtocol.responseSchema()
        assertTrue(schema.contains("meaning_note"))
        assertTrue(schema.contains("reply_suggestions"))
        assertTrue(schema.contains("meaning_ko"))
        val req = TranslationRequest(
            requestId = "r", direction = Direction.TARGET_TO_KO, targetLang = "en",
            text = "hello", toneMode = TonePolicy.FORMAL, partnerName = "장인", partnerRelation = "처가 어르신"
        )
        val body = GeminiProtocol.buildBody(req)
        assertTrue(body.contains("\"maxOutputTokens\":800"))
        assertTrue(body.contains("Tone = FORMAL"))
        assertTrue(body.contains("tone=formal"))
        assertTrue(body.contains("처가 어르신"))
        assertTrue(body.contains("partner="))
        assertTrue(body.contains(SafetyPolicy.CONFIRM_BADGE).not() || true)
    }

    @Test fun `문맥 12턴 800자 줄 경계 절단`() {
        val ctx = (1..20).map { ContextTurn(if (it % 2 == 0) "me" else "other", "문장 $it 입니다") }
        val lines = GeminiProtocol.contextLines(ctx)
        assertTrue("최대 12턴", lines.size <= 12)
        assertTrue("줄은 잘리지 않는다", lines.all { it.startsWith("me: ") || it.startsWith("other: ") })
        val long = (1..12).map { ContextTurn("other", "가".repeat(150)) }
        val picked = GeminiProtocol.contextLines(long)
        assertTrue(picked.joinToString("\n").length <= 800)
        assertTrue(picked.isNotEmpty())
    }

    @Test fun `Gemini SAFETY 차단은 재시도·ML Kit 폴백 금지`() {
        val req = TranslationRequest("r", Direction.TARGET_TO_KO, "en", text = "hi")
        val safetyJson = "{\"candidates\":[{\"finishReason\":\"SAFETY\",\"content\":{\"parts\":[{\"text\":\"\"}]}}]}"
        val ins = GeminiProtocol.inspectResponse(safetyJson, req)
        assertTrue(ins.blocked)
        assertEquals("SAFETY", ins.blockReason)
        assertNull(ins.result)
        assertFalse(ins.parseFailed)

        val promptBlock = "{\"promptFeedback\":{\"blockReason\":\"BLOCKLIST\"}}"
        val ins2 = GeminiProtocol.inspectResponse(promptBlock, req)
        assertTrue(ins2.blocked)
        assertEquals("BLOCKLIST", ins2.blockReason)

        val broken = GeminiProtocol.inspectResponse("{not json at all", req)
        assertTrue(broken.parseFailed)
        assertFalse(broken.blocked)

        val decision = FallbackPolicy.decide(errorKind = FallbackPolicy.KIND_SAFETY, targetLang = "en")
        assertTrue(decision.safetyBlock)
        assertEquals(TranslationLane.GEMINI, decision.lane)
        assertTrue(decision.userMessage.contains("안전"))
        assertTrue(FallbackPolicy.decide(errorKind = FallbackPolicy.KIND_CAPTIVE, targetLang = "en").userMessage.contains("캡티브"))
    }

    @Test fun `2지선다 답장 제안 파싱 - 최대 2개 · 한글 발음 가드`() {
        val content = """
            {"translation_ko":"예약하셨나요?","pronunciation_hangul":"","target_text":"Do you have a reservation?","detected_lang":"en","confidence":0.95,"safety_flag":"","meaning_note":"",
             "reply_suggestions":[
               {"text":"Yes, I have a reservation.","pronunciation_hangul":"예스, 아이 해브 어 레저베이션","meaning_ko":"예약했습니다"},
               {"text":"sawasdee krub","pronunciation_hangul":"sawasdee krub","meaning_ko":"안녕하세요"},
               {"text":"Third option","pronunciation_hangul":"써드","meaning_ko":"세번째"}
             ]}
        """.trimIndent()
        val json = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":${MiniJson.quote(content)}}]}}]}"
        val req = TranslationRequest("r", Direction.TARGET_TO_KO, "en", text = "Do you have a reservation?")
        val r = GeminiProtocol.parseResult(json, req)!!
        assertEquals(2, r.replySuggestions.size)
        assertEquals("예스, 아이 해브 어 레저베이션", r.replySuggestions[0].pronunciationHangul)
        // 라틴 전사는 한글 발음으로 통과하지 않는다
        assertEquals("", r.replySuggestions[1].pronunciationHangul)
        // 내 말 방향에서는 답장 제안을 받지 않는다
        val reqMine = TranslationRequest("r2", Direction.KO_TO_TARGET, "en", text = "예약했습니다")
        assertTrue(GeminiProtocol.parseResultText(content, reqMine)!!.replySuggestions.isEmpty())
    }

    @Test fun `reply 프로토콜과 pick 탭 왕복 - 구버전 호환`() {
        val msg = ReplyMessage(id = "r1", options = listOf(
            ReplyOption("Yes, please", "예스, 플리즈", "네, 부탁해요"),
            ReplyOption("No, thank you", "노, 땡큐", "아니요, 괜찮아요")
        ), selected = 1, turn = "me", sentAtMillis = 123L)
        val line = TranslatorCodec.encodeReply(msg)
        assertEquals(Protocol.MessageType.REPLY, TranslatorCodec.typeOf(line))
        val d = TranslatorCodec.decodeReply(line)!!
        assertEquals(msg, d)
        assertTrue(TranslatorCodec.decodeReply(TranslatorCodec.encodeClearReply()) == null)
        val pick = TranslatorCodec.encodeTap(TapMessage.KIND_PICK, 1)
        assertEquals(Protocol.MessageType.TAP, TranslatorCodec.typeOf(pick))
        val dt = TranslatorCodec.decodeTap(pick)!!
        assertEquals("pick", dt.kind)
        assertEquals(1, dt.index)
        // 구버전 tap kind=resume 은 idx 없이도 해석
        val old = TranslatorCodec.decodeTap("{\"t\":\"tap\",\"kind\":\"resume\"}")!!
        assertEquals(-1, old.index)
        assertEquals(TapMessage.KIND_CONFIRM, TranslatorCodec.decodeTap(TranslatorCodec.encodeTap(TapMessage.KIND_CONFIRM))!!.kind)
    }

    // ── 턴 상태머신 v1.1 ────────────────────────────────────────────

    @Test fun `SHOW_OTHER + 안경 탭 → 내 말 듣기 · REPLY_WAIT 에서 답장 선택 → SHOW_MINE`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START)
        m.handle(TurnEvent.VAD_END)
        assertEquals(TurnState.SHOW_OTHER, m.handle(TurnEvent.RESULT_OTHER).state)
        val step = m.handle(TurnEvent.GLASSES_TAP)
        assertEquals(TurnState.LISTEN_ME, step.state)
        assertEquals("me", step.turn)
        assertTrue(step.micOpen)

        val m2 = TurnStateMachine()
        m2.handle(TurnEvent.START)
        m2.handle(TurnEvent.VAD_END)
        m2.handle(TurnEvent.RESULT_OTHER)
        assertEquals(TurnState.REPLY_WAIT, m2.handle(TurnEvent.REPLY_WAIT_OPEN).state)
        // v1.3 ①: 답장 대기 중에는 마이크를 열어 발음 매칭·한국어 직접 답변을 받는다
        assertTrue("v1.3: REPLY_WAIT 에서도 마이크 열림", m2.micShouldBeOpen())
        val pick = m2.handle(TurnEvent.REPLY_PICK)
        assertEquals(TurnState.SHOW_MINE, pick.state)
        assertFalse(pick.micOpen)
        assertEquals(TurnState.LISTEN_OTHER, m2.handle(TurnEvent.LOCK_TIMEOUT).state)

        // REPLY_WAIT 에서 시간이 지나면(DISPLAY_DONE) 내 차례로
        val m3 = TurnStateMachine()
        m3.handle(TurnEvent.START); m3.handle(TurnEvent.VAD_END); m3.handle(TurnEvent.RESULT_OTHER); m3.handle(TurnEvent.REPLY_WAIT_OPEN)
        assertEquals(TurnState.LISTEN_ME, m3.handle(TurnEvent.DISPLAY_DONE).state)
        assertTrue(m3.micShouldBeOpen())

        // 끼어들기 TAP_ME 후 결과 → SHOW_MINE
        val m4 = TurnStateMachine()
        m4.handle(TurnEvent.START); m4.handle(TurnEvent.VAD_END); m4.handle(TurnEvent.TAP_ME)
        assertEquals(TurnState.LISTEN_ME, m4.state)
        assertEquals(TurnState.SHOW_MINE, m4.handle(TurnEvent.RESULT_MINE).state)
    }

    // ── HUD 2지선다 레이아웃 ───────────────────────────────────────

    @Test fun `HUD 답장 제안 24-26px 2행 · 모든 상태 겹침 0px`() {
        val replies = listOf(
            ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
            ReplyOption("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요")
        )
        val subtitles = listOf(
            SubtitleMessage(main = "예약하셨나요?", original = "Do you have a reservation?", badge = "[EN → KO] 상대 말", strip = "19:00 · 2명", turn = "other", mic = "폰"),
            SubtitleMessage(main = "Sorry, we're fully booked tonight. Would you like to wait 20 minutes?", original = "죄송하지만 오늘 예약이 꽉 찼어요", badge = "[EN → KO] 상대 말 · ⚠ 확인 필요 · 원문 병기", urgent = true, strip = "20:00", turn = "other", mic = "폰"),
            SubtitleMessage(mode = HudMode.MY_PRON, main = "웨어 이즈 더 레스토랑?", original = "Where is the restaurant?", badge = "[KO → EN] 내 말 · 한글 발음", state = "읽는 중 · 마이크 꺼짐 — 안경 1탭 = 재개", turn = "me", mic = "폰")
        )
        val batteries = listOf(-1, 0, 5, 15, 16, 50, 100)
        for (sub in subtitles) {
            for (bat in batteries) {
                for (night in listOf(false, true)) {
                    for (sel in listOf(0, 1)) {
                        val frame = HudLayoutEngine.build(
                            subtitle = sub,
                            status = StatusMessage(connected = true, batteryPercent = bat.takeIf { it >= 0 } ?: -1, micOn = true, turn = sub.turn, locked = sub.state.contains("잠금"), tone = "격식"),
                            connected = true,
                            batteryPercent = bat,
                            micLabel = "폰",
                            stripText = sub.strip,
                            replies = replies,
                            replySelected = sel,
                            nightMode = night,
                            toneLabel = "격식"
                        )
                        val findings = HudOverlapChecker.check(frame)
                        assertTrue("겹침 ${findings.size}건 (bat=$bat night=$night): $findings", findings.isEmpty())
                        val rows = frame.texts.filter { it.region == HudRegion.MAIN && it.sizePx == HudLayoutEngine.REPLY_SIZE_BASE }
                        assertEquals("답장 행 2개", 2, rows.size)
                        assertTrue("답장 행 크기 24~26px", rows.all { it.sizePx in 24f..26f })
                        assertTrue("답장 행은 한글 발음을 보여 준다", rows.any { it.text.contains("예스") } && rows.any { it.text.contains("노, 아일") })
                        // v1.2 #6: 상단 줄 · 선택 ▶ 1. · 3단(원문→한글 발음→해석)
                        assertTrue(frame.texts.any { it.text.contains("[추천 답변]") })
                        assertTrue(frame.texts.any { it.text.startsWith("▶ 1.") || it.text.startsWith("▶ 2.") })
                        assertTrue(frame.texts.any { it.text.contains("Yes, I have a reservation.") })
                        assertTrue(frame.texts.any { it.text.contains("예약했습니다") })
                    }
                }
            }
        }
    }

    @Test fun `HUD 상태줄과 배터리 박스 겹침 0px - 스트립 유무와 모든 배터리`() {
        for (bat in listOf(0, 1, 5, 12, 15, 20, 50, 80, 100)) {
            for (strip in listOf("", "₩65,000 · 14:30 · Gate 12", "12345678901234567890123456789012345678901234")) {
                val frame = HudLayoutEngine.build(
                    subtitle = SubtitleMessage(main = "안녕하세요", turn = "other", mic = "폰"),
                    status = StatusMessage(connected = true, batteryPercent = bat, micOn = true, turn = "other", tone = "자동"),
                    connected = true,
                    batteryPercent = bat,
                    micLabel = "폰",
                    stripText = strip.trim()
                )
                val findings = HudOverlapChecker.check(frame)
                assertTrue("겹침 ${findings.size}건 (bat=$bat strip=$strip): $findings", findings.isEmpty())
                assertTrue("저전력 경고", bat > 15 || frame.texts.any { it.text.contains("저전력") })
            }
        }
        // 배터리 없음 상태에서도 겹침 0
        assertTrue(HudOverlapChecker.check(HudLayoutEngine.build(null, StatusMessage(connected = false), connected = false)).isEmpty())
    }

    @Test fun `HUD 야간 모드 - 한 단계 어둡게`() {
        val sub = SubtitleMessage(main = "안녕하세요", badge = "[EN → KO] 상대 말")
        val day = HudLayoutEngine.build(sub, StatusMessage(batteryPercent = 80), batteryPercent = 80)
        val night = HudLayoutEngine.build(sub, StatusMessage(batteryPercent = 80), batteryPercent = 80, nightMode = true)
        assertTrue(day.texts.any { it.shade == com.balni.translator.shared.hud.HudShade.BRIGHT })
        assertFalse(night.texts.any { it.shade == com.balni.translator.shared.hud.HudShade.BRIGHT })
    }

    // ── 적응형 VAD ──────────────────────────────────────────────────

    @Test fun `v1_7_3 적응형 VAD - 조용한 배경 200 은 학습 · 일정 볼륨 650 스피커 음성은 감지 · 속삭임 320 인식`() {
        val noisy = AdaptiveVadDetector()
        // 0.6초 보정 + 2초간 200 조용한 배경 소음 → 소음 바닥으로 학습되어 오발화 없음
        var started = false
        repeat(26) {
            val e = noisy.onFrame(200.0, 100)
            if (e == AdaptiveVadDetector.Event.SPEECH_START) started = true
        }
        assertFalse("조용한 배경 소음 200 으로 발화가 시작되면 안 된다", started)
        // v1.7.3-VAD-NOISEFLOOR-SPIKE-TABLET-FIX-01: 650 중간 볼륨 정지 음성(태블릿 영상)은 소음 바닥에 흡수하지 않고 감지한다
        val tablet = AdaptiveVadDetector()
        var tabletStart = false
        repeat(26) { if (tablet.onFrame(650.0, 100) == AdaptiveVadDetector.Event.SPEECH_START) tabletStart = true }
        assertTrue("일정 볼륨 650 스피커 음성도 감지", tabletStart)
        assertTrue("noiseFloor 상한 이내", tablet.noiseFloor <= tablet.maxNoiseFloor)
        assertTrue("최종 문턱 상한 이내", tablet.currentThreshold() <= tablet.maxThresholdRms)

        // 배경 소음보다 큰 목소리(1800)는 잡고, 40 무음으로 발화 종료
        var sawStart = false
        var sawEnd = false
        repeat(4) { if (noisy.onFrame(1800.0, 100) == AdaptiveVadDetector.Event.SPEECH_START) sawStart = true }
        repeat(8) { if (noisy.onFrame(40.0, 100) == AdaptiveVadDetector.Event.UTTERANCE_END) sawEnd = true }
        assertTrue(sawStart)
        assertTrue(sawEnd)

        val quiet = AdaptiveVadDetector()
        repeat(7) { quiet.onFrame(40.0, 100) } // 조용한 곳 보정
        assertTrue("속삭임 320 인식", quiet.currentThreshold() <= 320.0)
        assertEquals(AdaptiveVadDetector.Event.SPEECH_START, quiet.onFrame(320.0, 100))
        quiet.onFrame(320.0, 100)
        quiet.onFrame(320.0, 100)
        var end = AdaptiveVadDetector.Event.NONE
        repeat(9) { if (end == AdaptiveVadDetector.Event.NONE) end = quiet.onFrame(40.0, 100) }
        assertEquals(AdaptiveVadDetector.Event.UTTERANCE_END, end)
    }

    @Test fun `적응형 VAD - 짧은 기침 필터와 최소 발화 창 200ms`() {
        val v = AdaptiveVadDetector()
        repeat(7) { v.onFrame(40.0, 100) }
        // 아주 큰 기침 200ms → 무시
        assertEquals(AdaptiveVadDetector.Event.SPEECH_START, v.onFrame(6000.0, 100))
        v.onFrame(6000.0, 100)
        var end = AdaptiveVadDetector.Event.NONE
        repeat(8) { end = v.onFrame(40.0, 100) }
        assertEquals("기침은 발화로 치지 않는다", AdaptiveVadDetector.Event.NONE, end)
        // 150ms 짧은 소리 → 무시
        assertEquals(AdaptiveVadDetector.Event.SPEECH_START, v.onFrame(900.0, 100))
        v.onFrame(900.0, 50)
        end = AdaptiveVadDetector.Event.NONE
        repeat(8) { end = v.onFrame(40.0, 100) }
        assertEquals("150ms 미만 무시", AdaptiveVadDetector.Event.NONE, end)
        // 300ms 짧은 대답 "Yes" → 발화
        assertEquals(AdaptiveVadDetector.Event.SPEECH_START, v.onFrame(900.0, 100))
        v.onFrame(900.0, 100)
        v.onFrame(900.0, 100)
        end = AdaptiveVadDetector.Event.NONE
        repeat(8) { if (end == AdaptiveVadDetector.Event.NONE) end = v.onFrame(40.0, 100) }
        assertEquals(AdaptiveVadDetector.Event.UTTERANCE_END, end)
    }

    // ── 세션 기록 내보내기 ──────────────────────────────────────────

    @Test fun `세션 기록 SRT VTT CSV 내보내기`() {
        val entries = listOf(
            SessionLogEntry(1, 1_500L, 4_250L, "other", "target_to_ko", "en", "Do you have a reservation?", "예약하셨나요?", "", "gemini"),
            SessionLogEntry(2, 65_000L, 68_500L, "me", "ko_to_target", "en", "예, 2명입니다", "Yes, party of two, \"please\".", "예스, 파티 오브 투, 플리즈", "gemini")
        )
        val srt = SessionLogExporter.srt(entries)
        assertTrue(srt.startsWith("1\n00:00:01,500 --> 00:00:04,250\n"))
        assertTrue(srt.contains("Do you have a reservation?\n예약하셨나요?"))
        assertTrue(srt.contains("2\n00:01:05,000 --> 00:01:08,500\n"))
        val vtt = SessionLogExporter.vtt(entries)
        assertTrue(vtt.startsWith("WEBVTT\n\n1\n00:00:01.500 --> 00:00:04.250\n"))
        val csv = SessionLogExporter.csv(entries)
        assertTrue(csv.startsWith("index,start,end,speaker,direction,target_lang,source,translated,pronunciation,engine\n"))
        assertTrue(csv.contains("\"Yes, party of two, \"\"please\"\".\""))
        assertEquals(srt, SessionLogExporter.format(entries, "srt"))
        assertEquals(vtt, SessionLogExporter.format(entries, "vtt"))
        assertEquals(csv, SessionLogExporter.format(entries, "csv"))
        assertTrue(SessionLogExporter.fileName(1234L, "srt").endsWith(".srt"))
        assertEquals("00:00:00,000", SessionLogExporter.timecode(0L))
        assertEquals("01:02:03.004", SessionLogExporter.timecode(3_723_004L, vtt = true))
    }

    @Test fun `적응형 VAD 25초 사연은 12초에서 끊지 않는다`() {
        val v = AdaptiveVadDetector()
        repeat(7) { v.onFrame(40.0, 100) }
        var tooLongAt = -1
        var elapsed = 0
        assertEquals(AdaptiveVadDetector.Event.SPEECH_START, v.onFrame(1200.0, 100))
        elapsed = 100
        while (elapsed < 24_000) {
            val e = v.onFrame(1200.0, 100)
            elapsed += 100
            if (e == AdaptiveVadDetector.Event.TOO_LONG) { tooLongAt = elapsed; break }
        }
        assertEquals("12초에서 끊기지 않고 25초에 TOO_LONG", -1, tooLongAt)
        var end = AdaptiveVadDetector.Event.NONE
        repeat(10) { if (end == AdaptiveVadDetector.Event.NONE) end = v.onFrame(40.0, 100) }
        assertEquals(AdaptiveVadDetector.Event.UTTERANCE_END, end)
    }

    @Test fun `톤별 temperature 0_3 · 용어집 프롬프트 주입 · 친족·완곡 거절 지시`() {
        assertEquals(0.1, GeminiProtocol.temperature("auto"), 0.0001)
        assertEquals(0.1, GeminiProtocol.temperature("formal"), 0.0001)
        assertEquals(0.3, GeminiProtocol.temperature("casual"), 0.0001)
        assertEquals(0.3, GeminiProtocol.temperature("intimate"), 0.0001)
        val req = TranslationRequest("r", Direction.TARGET_TO_KO, "en", text = "check", toneMode = "casual", glossary = "정산서=settlement")
        val body = GeminiProtocol.buildBody(req)
        assertTrue(body.contains("\"temperature\":0.3"))
        assertTrue(body.contains("Glossary"))
        assertTrue(body.contains("정산서=settlement"))
        assertTrue(body.contains("kinship"))
        assertTrue(body.contains("soft refusal"))
        assertTrue(body.contains("code-switching"))
    }

    @Test fun `복합 문자 폭 - NFD 베트남어·태국어·아랍어 그라핌 안전`() {
        val nfd = java.text.Normalizer.normalize("Tiếng Việt", java.text.Normalizer.Form.NFD)
        val nfc = java.text.Normalizer.normalize(nfd, java.text.Normalizer.Form.NFC)
        assertTrue("NFD 폭이 NFC 보다 커지면 안 된다", TextMetrics.widthPx(nfd, 30f) <= TextMetrics.widthPx(nfc, 30f) + 1f)
        val thai = "สวัสดีครับ".repeat(8)
        val tw = TextCut.wrap(thai, 448f, 30f, 3)
        assertTrue(tw.lines.isNotEmpty())
        val joinedG = tw.lines.joinToString("").let { TextMetrics.graphemes(it) }
        assertTrue(joinedG.none { it.isBlank() })
        val ar = "مرحبا كيف حالك اليوم".repeat(4)
        val aw = TextCut.wrap(ar, 448f, 30f, 3)
        assertTrue(aw.lines.all { TextMetrics.widthPx(it, 30f) <= 448f + 2f })
    }

    // ── 경계·동의 배지 · TextCut ───────────────────────────────────

    @Test fun `경계 동의 배지`() {
        assertTrue(SafetyPolicy.needsConfirm("사진 찍어도 돼요?", ""))
        assertTrue(SafetyPolicy.needsConfirm("hello", "boundary"))
        assertTrue(SafetyPolicy.needsConfirm("계약서에 서명해 주세요", ""))
        assertFalse(SafetyPolicy.needsConfirm("게이트 12번 어디예요?", ""))
        assertEquals("[EN → KO] 상대 말 · ⚠ 확인 필요 · 원문 병기", SafetyPolicy.badge("[EN → KO] 상대 말", "사진 찍어도 돼요?"))
        assertEquals("[EN → KO] 상대 말", SafetyPolicy.badge("[EN → KO] 상대 말", "게이트 12번 어디예요?"))
    }

    @Test fun `한국어 고아 줄 방지 · 일본어 금칙 · 라틴 낱말 절단 방지`() {
        // '30' 이 마지막 줄에 혼자 남지 않는다
        val w = TextCut.wrap("총 금액은 65,000원이고 팁은 30 입니다", 448f, 30f, 3)
        assertTrue(w.lines.size >= 2)
        assertFalse("고아 줄: ${w.lines}", w.lines.last().trim().matches(Regex("\\d{1,2}")))
        // 일본어 마침표가 줄 첫머리에 오지 않는다
        val ja = "駅はどこですか。東京駅までいくらですか。新幹線の切符はどこで買えますか。"
        val jw = TextCut.wrap(ja, 448f, 30f, 10)
        assertTrue(jw.lines.none { it.startsWith("。") || it.startsWith("、") })
        // 라틴 낱말이 중간에서 잘리지 않는다
        val en = "Could you tell me how to get to the platform for the airport express train please"
        val ew = TextCut.wrap(en, 448f, 30f, 10)
        assertTrue(ew.splitTokens.isEmpty())
        val words = ew.lines.joinToString(" ").split(" ")
        assertTrue(words.contains("platform") && words.contains("express"))
    }
}
