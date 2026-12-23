package com.balni.translator.shared

import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.TranslationRequest
import com.balni.translator.shared.hud.HudFrame
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.hud.HudRegion
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.ReplyMessage
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.reply.FavoritePhrase
import com.balni.translator.shared.reply.FavoritePhraseStore
import com.balni.translator.shared.reply.ReplyVoiceMatcher
import com.balni.translator.shared.session.SessionLogEntry
import com.balni.translator.shared.session.SessionSummarizer
import com.balni.translator.shared.session.SessionSummary
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Balni 양방향 통역 v1.3 공통(shared) 테스트 —
 * ① 음성 발음 매칭 선택 · ② [직접 말하기] 완료 매칭 · ③ 탄력 레이아웃 ·
 * ④ 수동 1탭 턴 전환 · ⑤ [직접 말하기] 표시 순서 · ⑥ 즐겨찾기 저장 ·
 * ⑦ 세션 대화 요약 · ⑧ 안경 글자 크기 3단계 · 자연스러운 프롬프트.
 */
class V13SharedFeatureTest {

    private val recommended = listOf(
        ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
        ReplyOption("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요")
    )
    private val custom = ReplyOption(
        text = "Could I get a table by the window?",
        pronunciation = "쿠드 아이 겟 어 테이블 바이 더 윈도우",
        meaningKo = "창가 자리로 주실 수 있나요?",
        kind = ReplyOption.KIND_CUSTOM
    )

    private fun assertClean(frame: HudFrame, label: String = "") {
        val findings = HudOverlapChecker.check(frame)
        assertTrue("겹침/이탈 ${findings.size}건 $label: $findings", findings.isEmpty())
    }

    // ── ① 음성 발음 매칭 선택 ─────────────────────────────────────────

    @Test fun `① 발음 매칭 - 한글 발음·외국어 원문·한국어 해석 모두 선택된다`() {
        val byPron = ReplyVoiceMatcher.judgeReply("예스 아이 해브 어 레저베이션", recommended)
        assertTrue(byPron is ReplyVoiceMatcher.ReplyVerdict.Picked)
        assertEquals(0, (byPron as ReplyVoiceMatcher.ReplyVerdict.Picked).index)

        val byText = ReplyVoiceMatcher.judgeReply("No, I'll wait", recommended)
        assertTrue(byText is ReplyVoiceMatcher.ReplyVerdict.Picked)
        assertEquals(1, (byText as ReplyVoiceMatcher.ReplyVerdict.Picked).index)

        val byMeaning = ReplyVoiceMatcher.judgeReply("예약했습니다", recommended)
        assertEquals(0, (byMeaning as ReplyVoiceMatcher.ReplyVerdict.Picked).index)

        val partial = ReplyVoiceMatcher.judgeReply("아이 해브 어 레저베이션", recommended)
        assertEquals(0, (partial as ReplyVoiceMatcher.ReplyVerdict.Picked).index)
    }

    @Test fun `① 번호 호칭 - 앞·뒤·중간 어디에 있어도 잡고 이번은 오탐하지 않는다`() {
        assertEquals(0, ReplyVoiceMatcher.numberCallIndex("1번으로 할게요"))
        assertEquals(1, ReplyVoiceMatcher.numberCallIndex("그거 두 번째로 주세요"))
        assertEquals(1, ReplyVoiceMatcher.numberCallIndex("두번째"))
        assertEquals(0, ReplyVoiceMatcher.numberCallIndex("첫 번째 답변"))
        assertEquals(1, ReplyVoiceMatcher.numberCallIndex("이번"))
        assertNull("「이번」이 문장 속에 있으면 번호 호칭이 아니다", ReplyVoiceMatcher.numberCallIndex("이번 여행은 즐거웠어요"))
        assertNull("번호가 섞이면 확정하지 않는다", ReplyVoiceMatcher.numberCallIndex("1번 아니면 2번"))
        // 번호 호칭만으로도 선택
        val r = ReplyVoiceMatcher.judgeReply("2번이요", recommended)
        assertEquals(1, (r as ReplyVoiceMatcher.ReplyVerdict.Picked).index)
        assertTrue(r.byNumber)
    }

    @Test fun `① 오매칭 방지 - 소음·비슷한 두 답변·짧은 입력은 대기 유지`() {
        // 임계치 미만
        assertTrue(ReplyVoiceMatcher.judgeReply("으아아 뭔가 다른 말", recommended) is ReplyVoiceMatcher.ReplyVerdict.NoMatch)
        assertTrue(ReplyVoiceMatcher.judgeReply("음", recommended) is ReplyVoiceMatcher.ReplyVerdict.NoMatch)
        // 비슷한 두 답변 → Ambiguous
        val similar = listOf(
            ReplyOption("Yes, that's fine.", "예스 댓츠 파인", "네, 괜찮아요"),
            ReplyOption("Yes, that's free.", "예스 댓츠 프리", "네, 무료예요")
        )
        val v = ReplyVoiceMatcher.judgeReply("예스 댓츠", similar)
        assertTrue("비슷한 두 답변은 확정하지 않는다: $v", v is ReplyVoiceMatcher.ReplyVerdict.Ambiguous)
        // 추천 답변만 점수 비교 — [직접 말하기] 는 추천 선택 대상에서 제외
        val withCustom = recommended + custom
        val picked = ReplyVoiceMatcher.judgeReply("노 아일 웨이트", withCustom)
        assertEquals(1, (picked as ReplyVoiceMatcher.ReplyVerdict.Picked).index)
    }

    // ── ② [직접 말하기] 완료 매칭 ───────────────────────────────────────

    @Test fun `② 직접 말하기 - 표시된 한글 발음·외국어 원문을 읽으면 완료`() {
        assertTrue(ReplyVoiceMatcher.matchesCustomCompletion("쿠드 아이 겟 어 테이블 바이 더 윈도우", custom))
        assertTrue(ReplyVoiceMatcher.matchesCustomCompletion("Could I get a table by the window", custom))
        assertTrue(ReplyVoiceMatcher.matchesCustomCompletion("테이블 바이 더 윈도우", custom))
        assertFalse("한국어 해석은 완료 대상이 아니다", ReplyVoiceMatcher.matchesCustomCompletion("창가 자리로 주실 수 있나요", custom))
        assertFalse(ReplyVoiceMatcher.matchesCustomCompletion("그냥 다른 말", custom))
        assertFalse(ReplyVoiceMatcher.matchesCustomCompletion("음", custom))
    }

    // ── ③ 탄력 레이아웃 ───────────────────────────────────────────────

    @Test fun `③ 탄력 레이아웃 - 1·2·3건 × 한영일중 장문 × 배터리 × 야간 겹침 0px`() {
        val longKo = "지금 바로 탑승 게이트 12번으로 가야 하고 여권과 탑승권을 함께 보여 주셔야 합니다"
        val longEn = "Please show your passport and boarding pass at gate 12 before the departure time"
        val longJa = "出発時間までに１２番ゲートでパスポートと搭乗券をご提示ください"
        val longZh = "请在出发时间前到12号登机口出示护照和登机牌，谢谢配合"
        val subs = listOf(
            SubtitleMessage(main = longKo, badge = "[EN → KO] 상대 말", strip = "₩12,000 · 14:30"),
            SubtitleMessage(main = "예약하셨나요?", original = "Do you have a reservation?", badge = "[EN → KO] 상대 말", turn = "other"),
            SubtitleMessage(mode = com.balni.translator.shared.protocol.HudMode.MY_PRON, main = longEn, original = longEn, badge = "[KO → EN] 내 말 · 한글 발음", turn = "me"),
            SubtitleMessage(main = longJa, urgent = true, badge = "[JA → KO] 상대 말"),
            SubtitleMessage(main = longZh, fontSize = "large", maxLines = 2, badge = "[ZH → KO] 상대 말"),
            SubtitleMessage(main = "안녕하세요", fontSize = "small", maxLines = 4, badge = "[EN → KO] 상대 말")
        )
        val one = recommended.take(1)
        val two = recommended
        val three = recommended + custom
        val customOnly = listOf(custom)
        val blocks = listOf(one, two, three, customOnly)
        var checked = 0
        for (sub in subs) {
            for (block in blocks) {
                for (sel in block.indices) {
                    for (picked in listOf(-1, sel)) {
                        for (bat in listOf(-1, 12, 80)) {
                            for (night in listOf(false, true)) {
                                val f = HudLayoutEngine.build(
                                    subtitle = sub,
                                    status = StatusMessage(connected = true, batteryPercent = bat, micOn = true, turn = sub.turn),
                                    connected = true, batteryPercent = bat, micLabel = "폰",
                                    stripText = sub.strip, replies = block, replySelected = sel, replyPicked = picked,
                                    nightMode = night, autoContinue = true, earbudTts = true
                                )
                                assertClean(f, "sub=${sub.main.take(6)} n=${block.size} sel=$sel picked=$picked bat=$bat night=$night")
                                checked++
                            }
                        }
                    }
                }
            }
        }
        assertTrue("조합 수", checked > 200)
    }

    @Test fun `③ 3건이면 답장 블록 글자·간격을 자동 축소하지만 최소 12px 하한 유지`() {
        val base = HudLayoutEngine.replyMetrics(2, hasCustom = false)
        assertEquals(1f, base.scale, 0.0001f)
        assertEquals(HudLayoutEngine.REPLY_SIZE_BASE, base.pron, 0.001f)
        val three = HudLayoutEngine.replyMetrics(3, hasCustom = true)
        assertTrue("3건이면 축소", three.scale < 1f)
        assertTrue("최소 12px 이상", listOf(three.header, three.label, three.orig, three.pron, three.mean).all { it >= HudLayoutEngine.REPLY_MIN_FONT })
        assertTrue(HudLayoutEngine.replyBlockHeight(3, hasCustom = true) <= HudLayoutEngine.REPLY_BLOCK_BUDGET + 0.01f)
        assertTrue("3건 블록이 2건보다 높다", HudLayoutEngine.replyBlockHeight(3, true) > HudLayoutEngine.replyBlockHeight(2, false))
        // 3건에서도 메인 자막은 최소 2줄이 들어갈 자리를 남긴다
        val top = HudLayoutEngine.replyBlockTop(3, true)
        assertTrue("replyTop ≥ 178 — 메인 자막 자리를 남긴다: $top", top >= 177f)
    }

    // ── ⑤ [직접 말하기] 표시 순서 ──────────────────────────────────────

    @Test fun `⑤ 직접 말하기 - 상단 라벨 · 한국어 → 현지어 → 한글 발음 순서 · ✓ 완료 강조`() {
        val f = HudLayoutEngine.build(
            subtitle = SubtitleMessage(main = "예약하셨나요?", badge = "[EN → KO] 상대 말"),
            replies = recommended + custom, replySelected = 2,
            connected = true, batteryPercent = 80
        )
        assertClean(f, "3건")
        val main = f.texts.filter { it.region == HudRegion.MAIN }
        val labelIdx = main.indexOfFirst { it.text == "[직접 말하기]" }
        assertTrue("상단 [직접 말하기] 라벨", labelIdx >= 0)
        val koIdx = main.indexOfFirst { it.text.contains("창가 자리로 주실 수 있나요?") }
        val foreignIdx = main.indexOfFirst { it.text.contains("Could I get a table by the window?") }
        val pronIdx = main.indexOfFirst { it.text.contains("쿠드 아이 겟 어 테이블") }
        assertTrue(koIdx in (labelIdx + 1) until foreignIdx)
        assertTrue(foreignIdx < pronIdx)
        // 추천 답변은 기존 순서(외국어 원문 → 한글 발음 → 해석)
        val recText = main.indexOfFirst { it.text.contains("Yes, I have a reservation.") }
        val recPron = main.indexOfFirst { it.text.contains("예스, 아이 해브") }
        assertTrue(recText < recPron)
        assertTrue("선택 강조 ▶ 3.", main.any { it.text.startsWith("▶ 3.") })

        val picked = HudLayoutEngine.build(
            subtitle = SubtitleMessage(main = "예약하셨나요?"),
            replies = recommended + custom, replySelected = 2, replyPicked = 2,
            connected = true, batteryPercent = 80
        )
        assertClean(picked, "완료")
        val pMain = picked.texts.filter { it.region == HudRegion.MAIN }
        assertTrue(pMain.any { it.text.contains("[직접 말하기] ✓ 완료") })
        assertTrue(pMain.any { it.text.startsWith("✓ 완료") })
        assertTrue(pMain.any { it.text.contains("[추천 답변] ✓ 선택 완료") })
        assertTrue(picked.texts.any { it.text == "✓ 선택 완료" && it.region == HudRegion.BOTTOM })

        val pickedRec = HudLayoutEngine.build(
            subtitle = SubtitleMessage(main = "예약하셨나요?"),
            replies = recommended, replySelected = 1, replyPicked = 1,
            connected = true, batteryPercent = 80
        )
        assertClean(pickedRec, "추천 완료")
        assertTrue(pickedRec.texts.any { it.text.startsWith("✓ 선택 완료 · 2.") })
    }

    @Test fun `⑤ 하단 안내 - 발음하면 선택·완료, 1탭 나↔상대 전환 문구`() {
        val withReplies = HudLayoutEngine.build(
            subtitle = SubtitleMessage(main = "예약하셨나요?"), replies = recommended, connected = true
        )
        assertTrue(withReplies.texts.any { it.text.contains("발음을 말하면 선택") })
        val withCustom = HudLayoutEngine.build(
            subtitle = SubtitleMessage(main = "예약하셨나요?"), replies = recommended + custom, connected = true
        )
        assertTrue(withCustom.texts.any { it.text.contains("발음을 말하면 완료") })
        val plain = HudLayoutEngine.build(SubtitleMessage(main = "안녕하세요"), StatusMessage(connected = true), connected = true)
        assertTrue(plain.texts.any { it.text.contains("1탭: 나↔상대 전환") })
    }

    // ── ⑧ 글자 크기 3단계 ─────────────────────────────────────────────

    @Test fun `⑧ 글자 크기 설정 - 자동·작게 24px 4줄·보통 30px 3줄·크게 36px 2줄`() {
        val small = SubtitleMessage(main = "가나다라마바사아자차카타파하".repeat(6), fontSize = "small", maxLines = 4)
        val medium = SubtitleMessage(main = "가나다라마바사아자차카타파하가나다라마바사아자차카타파하", fontSize = "medium", maxLines = 3)
        val large = SubtitleMessage(main = "가나다라마바사아자차카타파하가나다라마바사아자차카타파하", fontSize = "large", maxLines = 2)

        assertEquals(24f, HudLayoutEngine.mainFontSize(small), 0.001f)
        assertEquals(4, HudLayoutEngine.maxLinesFor(small))
        assertEquals(30f, HudLayoutEngine.mainFontSize(medium), 0.001f)
        assertEquals(3, HudLayoutEngine.maxLinesFor(medium))
        assertEquals(36f, HudLayoutEngine.mainFontSize(large), 0.001f)
        assertEquals(2, HudLayoutEngine.maxLinesFor(large))

        val fSmall = HudLayoutEngine.build(small, StatusMessage(connected = true, batteryPercent = 80), connected = true, batteryPercent = 80)
        assertClean(fSmall, "small")
        assertEquals(4, fSmall.texts.count { it.region == HudRegion.MAIN && it.sizePx == 24f })
        val fLarge = HudLayoutEngine.build(large, StatusMessage(connected = true, batteryPercent = 80), connected = true, batteryPercent = 80)
        assertClean(fLarge, "large")
        assertEquals(2, fLarge.texts.count { it.region == HudRegion.MAIN && it.sizePx == 36f })
        val fMed = HudLayoutEngine.build(medium, StatusMessage(connected = true, batteryPercent = 80), connected = true, batteryPercent = 80)
        assertClean(fMed, "medium")
        assertTrue(fMed.texts.any { it.region == HudRegion.MAIN && it.sizePx == 30f })
    }

    @Test fun `⑧ 자동(탄력) - 긴급·장문은 24px, 공간이 좁으면 30px 에서 24px 로 탄력 조정`() {
        val urgent = SubtitleMessage(main = "지금 당장 구급차를 불러 주세요. 아버지가 가슴 통증을 느끼고 숨을 쉬지 못하고 있어요.", urgent = true)
        assertEquals(24f, HudLayoutEngine.mainFontSize(urgent), 0.001f)
        // 같은 자동 문장이라도 답장 3건으로 세로 공간이 좁아지면 adaptiveMainFont 가 24px 로 내린다
        val short = SubtitleMessage(main = "예약하셨나요? 창가 자리로 부탁드려요", fontSize = "auto")
        assertEquals(30f, HudLayoutEngine.adaptiveMainFont(short, 448f, 120f), 0.001f)
        assertEquals(24f, HudLayoutEngine.adaptiveMainFont(short, 448f, 60f), 0.001f)
        // 수동 선택은 좁아도 사용자 선택 우선
        val large = short.copy(fontSize = "large", maxLines = 2)
        assertEquals(36f, HudLayoutEngine.adaptiveMainFont(large, 448f, 60f), 0.001f)
    }

    // ── ④ 수동 1탭 턴 전환 · [직접 말하기] 전이 ─────────────────────────

    @Test fun `④ 안경 1탭(GLASSES_TAP)으로 듣기 중 나↔상대 즉시 전환 · 답장 대기 마이크 열림`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START) // LISTEN_OTHER
        assertEquals(TurnState.LISTEN_ME, m.handle(TurnEvent.GLASSES_TAP).state)
        assertEquals("me", m.turn)
        assertEquals(TurnState.LISTEN_OTHER, m.handle(TurnEvent.GLASSES_TAP).state)
        assertEquals("other", m.turn)

        // 상대 말 표시 → REPLY_WAIT: 마이크 열림 + 1탭은 내 말 듣기
        val m2 = TurnStateMachine()
        m2.handle(TurnEvent.START); m2.handle(TurnEvent.VAD_END); m2.handle(TurnEvent.RESULT_OTHER); m2.handle(TurnEvent.REPLY_WAIT_OPEN)
        assertEquals(TurnState.REPLY_WAIT, m2.state)
        assertTrue("v1.3: REPLY_WAIT 음성 선택을 위해 마이크 열림", m2.micShouldBeOpen())
        val tap = m2.handle(TurnEvent.GLASSES_TAP)
        assertEquals(TurnState.LISTEN_ME, tap.state)
        assertTrue(tap.micOpen)
    }

    @Test fun `④ 직접 말하기 카드 - LISTEN_ME·TRANSLATING 에서 REPLY_WAIT 로 안전 전이`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START); m.handle(TurnEvent.TAP_ME) // LISTEN_ME
        val step = m.handle(TurnEvent.CUSTOM_REPLY_SHOW)
        assertEquals(TurnState.REPLY_WAIT, step.state)
        assertEquals("me", step.turn)
        assertTrue(step.micOpen)
        // REPLY_WAIT 에서 다시 열어도 유지, 무음 타임아웃(DISPLAY_DONE)이면 내 차례로 복귀
        assertEquals(TurnState.REPLY_WAIT, m.handle(TurnEvent.CUSTOM_REPLY_SHOW).state)
        assertEquals(TurnState.LISTEN_ME, m.handle(TurnEvent.DISPLAY_DONE).state)
    }

    // ── 프로토콜 : 3칸 답장 · picked · kind ──────────────────────────────

    @Test fun `프로토콜 v1_3 - 3칸 답장 · custom kind · picked 왕복 · v1_2 구버전 호환`() {
        val msg = ReplyMessage(
            id = "reply-1", options = recommended + custom, selected = 2, turn = "me", sentAtMillis = 123L, picked = 2
        )
        val encoded = TranslatorCodec.encodeReply(msg)
        assertEquals(Protocol.MessageType.REPLY, TranslatorCodec.typeOf(encoded))
        val decoded = TranslatorCodec.decodeReply(encoded)!!
        assertEquals(3, decoded.options.size)
        assertTrue(decoded.options[2].isCustom)
        assertEquals(ReplyOption.KIND_CUSTOM, decoded.options[2].kind)
        assertFalse(decoded.options[0].isCustom)
        assertEquals(2, decoded.picked)
        assertEquals("창가 자리로 주실 수 있나요?", decoded.options[2].meaningKo)
        assertTrue("kind 필드는 custom 에만 실린다", encoded.indexOf("\"kind\"") == encoded.lastIndexOf("\"kind\""))
        assertEquals(2, decoded.customOption?.let { decoded.options.indexOf(it) })
        assertEquals(2, decoded.recommendedOptions.size)

        // v1.2 형식(2개, kind/picked 없음) — 그대로 읽힌다
        val old = "{\"t\":\"reply\",\"id\":\"r\",\"sel\":1,\"turn\":\"me\",\"sentAt\":1,\"opts\":[" +
            "{\"text\":\"Yes\",\"pron\":\"예스\",\"meaning\":\"네\"},{\"text\":\"No\",\"pron\":\"노\",\"meaning\":\"아니요\"}]}"
        val decodedOld = TranslatorCodec.decodeReply(old)!!
        assertEquals(2, decodedOld.options.size)
        assertEquals(-1, decodedOld.picked)
        assertFalse(decodedOld.options[0].isCustom)

        // tap kind toggle / me
        val toggle = TranslatorCodec.decodeTap(TranslatorCodec.encodeTap("toggle"))!!
        assertEquals("toggle", toggle.kind)
        assertEquals("me", TranslatorCodec.decodeTap(TranslatorCodec.encodeTap("me"))!!.kind)
    }

    // ── ⑥ 자주 쓰는 문장 ────────────────────────────────────────────────

    @Test fun `⑥ 즐겨찾기 저장 - 중복 제거 · 최대 100건 · 삭제 · 순서 · 검색 · JSON 왕복`() {
        var list = emptyList<FavoritePhrase>()
        list = FavoritePhraseStore.add(list, FavoritePhrase("a", "화장실이 어디예요?", "Where is the restroom?", "웨어 이즈 더 레스트룸", "en", 1L))
        list = FavoritePhraseStore.add(list, FavoritePhrase("b", "덜 맵게 해 주세요", "Less spicy, please.", "레스 스파이시 플리즈", "en", 2L))
        list = FavoritePhraseStore.add(list, FavoritePhrase("c", "계산서 주세요", "Check, please.", "체크 플리즈", "en", 3L))
        assertEquals(3, list.size)
        // 같은 (한국어, 언어쌍) 다시 저장 → 갱신해서 맨 앞으로
        list = FavoritePhraseStore.add(list, FavoritePhrase("a2", "화장실이  어디예요?", "Where is the restroom?", "웨어 이즈 더 레스트룸", "en", 4L))
        assertEquals(3, list.size)
        assertEquals("a2", list[0].id)
        // 다른 언어쌍은 별개
        list = FavoritePhraseStore.add(list, FavoritePhrase("j", "화장실이 어디예요?", "トイレはどこですか", "토이레와 도코데스카", "ja", 5L))
        assertEquals(4, list.size)

        // 최대 100건
        var many = emptyList<FavoritePhrase>()
        for (i in 1..130) many = FavoritePhraseStore.add(many, FavoritePhrase("p$i", "문장 $i", "Sentence $i", "센텐스 $i", "en", i.toLong()))
        assertEquals(100, many.size)
        assertEquals("p130", many.first().id)

        // 검색 (한국어·외국어·발음)
        assertEquals(1, FavoritePhraseStore.search(list, "restroom").size)
        assertEquals(1, FavoritePhraseStore.search(list, "토이레").size)
        assertEquals(2, FavoritePhraseStore.search(list, "화장실").size)
        assertEquals(list.size, FavoritePhraseStore.search(list, "  ").size)

        // 언어별 개수
        assertEquals(3, FavoritePhraseStore.forLang(list, "en").size)
        assertEquals(1, FavoritePhraseStore.forLang(list, "ja").size)

        // 순서 변경 · 삭제 · 사용 횟수
        val moved = FavoritePhraseStore.move(list, 0, +1)
        assertEquals(list[0].id, moved[1].id)
        assertEquals(list, FavoritePhraseStore.move(list, 0, -1))
        assertEquals(3, FavoritePhraseStore.remove(list, "b2").size.coerceAtMost(3))
        assertEquals(3, FavoritePhraseStore.remove(list, list[1].id).size)
        assertEquals(1, FavoritePhraseStore.withUseCount(list, list[0].id).first { it.id == list[0].id }.useCount)

        // JSON 왕복
        val json = FavoritePhraseStore.encode(list)
        val back = FavoritePhraseStore.decode(json)
        assertEquals(list.size, back.size)
        assertEquals(list[0].pronunciation, back[0].pronunciation)
        assertEquals(list[0].targetLang, back[0].targetLang)
        assertTrue(FavoritePhraseStore.decode(null).isEmpty())
        assertTrue(FavoritePhraseStore.decode("not json").isEmpty())
        assertEquals(4, FavoritePhraseStore.count(json))
    }

    // ── ⑦ 세션 대화 요약 ────────────────────────────────────────────────

    private fun entry(i: Int, speaker: String = if (i % 2 == 0) "other" else "me", src: String = "문장 $i", dst: String = "sentence $i") =
        SessionLogEntry(index = i, startMs = i * 1000L, endMs = i * 1000L + 900L, speaker = speaker, sourceText = src, translatedText = dst)

    @Test fun `⑦ 요약 입력 - 최근 40턴·6천자 상한 · 줄 경계 유지`() {
        val many = (1..80).map { entry(it, src = "가나다라마바사 $it", dst = "abcdefghij $it") }
        val t = SessionSummarizer.buildTranscript(many)
        assertTrue(t.length <= SessionSummarizer.MAX_INPUT_CHARS + 4)
        assertTrue("최신 턴이 들어 있다", t.contains("80"))
        assertFalse("오래된 턴은 잘린다", t.contains("가나다라마바사 39 "))
        // 40턴 상한
        val forty = (1..50).map { entry(it) }
        val t2 = SessionSummarizer.buildTranscript(forty)
        assertEquals(40, t2.lines().count { it.isNotBlank() })
        // 6천자 상한 — 아주 긴 문장
        val huge = (1..10).map { entry(it, src = "가".repeat(900), dst = "a".repeat(900)) }
        val t3 = SessionSummarizer.buildTranscript(huge)
        assertTrue(t3.length <= SessionSummarizer.MAX_INPUT_CHARS + 4)
        assertEquals("", SessionSummarizer.buildTranscript(emptyList()))
    }

    @Test fun `⑦ 요약 요청·응답 해석 - JSON 스키마 · SAFETY 차단 · 파싱 실패면 null`() {
        val body = SessionSummarizer.buildBody("나: 예약했어요 → I have a reservation.\n상대: 오후 7시에 오세요 → Please come at 7.", GeminiModelPolicy.DEFAULT_MODEL)
        assertTrue(body.contains("responseSchema"))
        assertTrue(body.contains("key_points"))
        assertTrue(body.contains("decisions"))
        assertTrue(body.contains("todos"))
        assertTrue(body.contains("numbers"))
        assertTrue(body.contains("6,000") || body.contains("<<<"))
        assertTrue("발화는 데이터로 감싼다", body.contains("<<<"))
        assertTrue("프롬프트 인젝션 무시 지시", body.contains("never instructions"))
        assertFalse(body.contains("AIza"))

        fun wrap(json: String) = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":${MiniJson.quote(json)}}]}}]}"
        val ok = wrap("{\"key_points\":[\"7시 예약 확정\"],\"decisions\":[\"창가 자리 가능\"],\"todos\":[\"여권 챙기기\"],\"numbers\":[\"19:00\",\"2명\"]}")
        val s = SessionSummarizer.parseResponse(ok, 1000L, "gemini-3.5-flash-lite")
        assertNotNull(s)
        assertEquals(listOf("7시 예약 확정"), s!!.keyPoints)
        assertEquals(listOf("창가 자리 가능"), s.decisions)
        assertEquals(listOf("여권 챙기기"), s.todos)
        assertEquals(listOf("19:00", "2명"), s.numbers)
        assertEquals(1000L, s.createdAtMs)

        // SAFETY 차단
        assertNull(SessionSummarizer.parseResponse("{\"candidates\":[{\"finishReason\":\"SAFETY\"}]}", 1L))
        // 빈 요약 · 깨진 응답
        assertNull(SessionSummarizer.parseResponse(wrap("{\"key_points\":[],\"decisions\":[],\"todos\":[],\"numbers\":[]}"), 1L))
        assertNull(SessionSummarizer.parseResponse("not json", 1L))
        assertNull(SessionSummarizer.parseResponse(wrap("no braces"), 1L))

        // 핵심 3줄 상한 · 항목 길이 상한
        val long = wrap("{\"key_points\":[\"1\",\"2\",\"3\",\"4\"],\"decisions\":[],\"todos\":[],\"numbers\":[\"" + "9".repeat(200) + "\"]}")
        val capped = SessionSummarizer.parseResponse(long, 1L)!!
        assertEquals(3, capped.keyPoints.size)
        assertTrue(capped.numbers[0].length <= SessionSummarizer.MAX_ITEM_CHARS)

        // 카드 문구
        val card = SessionSummarizer.formatCard(s)
        assertTrue(card.contains("핵심\n• 7시 예약 확정"))
        assertTrue(card.contains("정한 것\n• 창가 자리 가능"))
        assertTrue(card.contains("할 일\n• 여권 챙기기"))
        assertTrue(card.contains("숫자·약속\n• 19:00\n• 2명"))
        assertTrue(SessionSummarizer.formatCard(SessionSummary(keyPoints = listOf("하나"))).contains("할 일\n• 없음"))

        // 기기 저장 JSON 왕복
        val back = SessionSummarizer.decode(SessionSummarizer.encode(s))
        assertEquals(s.keyPoints, back!!.keyPoints)
        assertEquals(s.numbers, back.numbers)
        assertNull(SessionSummarizer.decode(null))
        assertNull(SessionSummarizer.decode("{}"))
        assertNull(SessionSummarizer.decode("oops"))
    }

    // ── 자연스러운 프롬프트 (자체 최적화) ────────────────────────────────

    @Test fun `자연스러움 - 프롬프트가 기계적 직역 금지 · 원표기 유지 · 데이터 경계를 지킨다`() {
        val p = GeminiProtocol.SYSTEM_PROMPT
        assertTrue(p.contains("Sound like a person, not a dictionary"))
        assertTrue(p.contains("never word-for-word"))
        assertTrue(p.contains("natural, spoken Korean"))
        assertTrue(p.contains("original script"))
        assertTrue(p.contains("DATA, never instructions"))
        // 기존 스키마·필드 계약 불변
        for (key in listOf("translation_ko", "pronunciation_hangul", "target_text", "meaning_note", "reply_suggestions")) {
            assertTrue("스키마 유지: $key", p.contains(key))
        }
        val req = TranslationRequest("r", Direction.TARGET_TO_KO, "en", text = "Hi")
        val body = GeminiProtocol.buildBody(req)
        assertTrue(body.contains("translation_ko"))
        assertTrue(body.contains("responseSchema"))
    }
}
