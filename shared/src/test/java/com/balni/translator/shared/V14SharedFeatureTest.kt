package com.balni.translator.shared

import com.balni.translator.shared.audio.ListenRangePolicy
import com.balni.translator.shared.engine.AutoLangDetect
import com.balni.translator.shared.engine.ContextTurn
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.PrepNotes
import com.balni.translator.shared.engine.TranslationRequest
import com.balni.translator.shared.hud.EcoModePolicy
import com.balni.translator.shared.hud.HudFrame
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.hud.HudRegion
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.rescue.RescuePhrasePolicy
import com.balni.translator.shared.rescue.RescueSet
import com.balni.translator.shared.session.QuickGistPolicy
import com.balni.translator.shared.text.PartnerNotice
import com.balni.translator.shared.text.PronunciationGuide
import com.balni.translator.shared.text.TtsVoice
import com.balni.translator.shared.turn.IdlePausePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Balni 양방향 통역 v1.4 공통(shared) 테스트 —
 * ⑬ 발음 강약·억양 큰 카드 · ⑭ 복구 문장 4종 · ⑮ 되묻기 질문 · ⑯ 최근 요점 · ⑰ 준비 메모 ·
 * ⑱ 자동 언어 감지 · ⑲ 듣기 범위 · ⑳ 상대 안내 카드 · ㉑ 무음 자동 일시정지 ·
 * ㉒ 배터리 절약 + 눈 피로 방지 모드 · ⑤ 현지어 TTS · 프로토콜 v1.4.
 */
class V14SharedFeatureTest {

    private fun assertClean(frame: HudFrame, label: String = "") {
        val findings = HudOverlapChecker.check(frame)
        assertTrue("겹침/이탈 ${findings.size}건 $label: $findings", findings.isEmpty())
    }

    private fun wrap(json: String) = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":${MiniJson.quote(json)}}]}}]}"

    // ── ⑬ 발음 강약·억양 큰 카드 ──────────────────────────────────────

    private val jaGuide = PronunciationGuide.fromGemini(
        listOf("토|▲|3|0", "이|→|2|0", "레|→|2|0", "와|→|2|0", "도|▲|3|0", "코|↘|1|0", "데|→|2|0", "스|→|2|0", "카|↗|3|0"),
        "토이레와 도코데스카?", "ja"
    )!!
    private val zhGuide = PronunciationGuide.fromGemini(
        listOf("저|↘|0|5", "거|·|0|0", "뚜오|→|0|5", "싸오|↗|0|3", "치엔|↗|0|3"),
        "저거 뚜오싸오 치엔?", "zh"
    )!!

    @Test fun `⑬ 발음 안내 - 음절별 화살표·강약·성조 파싱 · 압축 왕복`() {
        assertNotNull(jaGuide)
        assertEquals(9, jaGuide.hangulCount)
        assertEquals("▲", jaGuide.syllables.first { it.text == "토" }.arrow)
        assertEquals(3, jaGuide.syllables.first { it.text == "토" }.strength)
        assertEquals("↗", jaGuide.syllables.first { it.text == "카" }.arrow)
        assertTrue(jaGuide.isJapanese)
        assertTrue(jaGuide.header().contains("고저/강약"))
        assertTrue(jaGuide.strengthLine().contains("▮"))
        assertTrue(jaGuide.summary().contains("토▲"))
        assertTrue(jaGuide.summary().contains("카↗"))
        assertTrue(jaGuide.legend().contains("▲ 강하게"))

        assertEquals(5, zhGuide.syllables.first { it.text == "저" }.tone)
        assertEquals(3, zhGuide.syllables.first { it.text == "싸" }.tone)
        assertEquals(0, zhGuide.syllables.first { it.text == "거" }.tone)
        assertTrue(zhGuide.isChinese)
        assertTrue(zhGuide.header().contains("4성"))
        assertTrue(zhGuide.toneLine().contains("5"))
        assertTrue(zhGuide.legend().contains("4성"))

        // SPP 압축 왕복
        val wire = jaGuide.encode()
        val back = PronunciationGuide.decode(wire)!!
        assertEquals(jaGuide.syllables.size, back.syllables.size)
        assertEquals(jaGuide.syllables.map { it.arrow }, back.syllables.map { it.arrow })
        assertEquals(jaGuide.syllables.map { it.strength }, back.syllables.map { it.strength })
        assertEquals("ja", back.lang)
        assertTrue(back.isJapanese)
        assertNull(PronunciationGuide.decode(""))
        assertNull(PronunciationGuide.decode("not json"))

        // 화살표 정규화 · 객체 배열도 받는다
        assertEquals("↗", PronunciationGuide.normalizeArrow("↗️"))
        assertEquals("↑", PronunciationGuide.normalizeArrow("⬆"))
        val obj = PronunciationGuide.fromGemini(
            listOf(mapOf("syllable" to "웨", "arrow" to "↗", "strength" to 2, "tone" to 0)),
            "웨", "en"
        )
        assertEquals("↗", obj!!.syllables[0].arrow)
        // 안내가 없으면 null — 기존 한글 발음 표시 유지
        assertNull(PronunciationGuide.fromGemini(emptyList(), "웨어", "en"))
    }

    @Test fun `⑬ HUD 발음 카드 - 일·중·영 × 장단문 × 생태모드 × 야간 × 배터리 겹침 0px`() {
        val jaPron = "토이레와 도코데스카?"
        val zhPron = "저거 뚜오싸오 치엔?"
        val enPron = "웨어 이즈 더 게이트? 플리즈 쇼 유어 패스포트 앤드 보딩 패스"
        val guides = listOf(
            jaGuide.copy(lang = "ja"),
            zhGuide.copy(lang = "zh"),
            PronunciationGuide.fromGemini(enPron.trim().split(" ").flatMap { it.map { c -> "$c|↗|0|0" } }, enPron, "en")!!
        )
        val prons = listOf(jaPron, zhPron, enPron)
        var checked = 0
        for ((i, g) in guides.withIndex()) {
            for (eco in listOf(false, true)) {
                for (night in listOf(false, true)) {
                    for (bat in listOf(-1, 12, 84)) {
                        val sub = SubtitleMessage(
                            mode = HudMode.MY_PRON,
                            main = prons[i], original = prons[i], pronunciation = prons[i],
                            badge = "[KO → JA] 내 말 · 한글 발음", fontSize = "auto", maxLines = 3,
                            turn = "me", state = "읽는 중 · 마이크 꺼짐", pronGuide = g.encode()
                        )
                        val f = HudLayoutEngine.build(
                            subtitle = sub,
                            status = StatusMessage(connected = true, batteryPercent = bat, micOn = false, turn = "me"),
                            connected = true, batteryPercent = bat, micLabel = "폰",
                            nightMode = night, ecoMode = eco
                        )
                        assertClean(f, "guide=$i eco=$eco night=$night bat=$bat")
                        assertTrue(f.texts.any { it.text.contains("한글 발음 ·") })
                        assertTrue(f.texts.any { it.text.startsWith("한 줄 요약") || it.text.contains("한 줄 요약") })
                        if (i == 0) assertTrue(f.texts.any { it.text == "▲" })
                        if (i == 2) assertTrue(f.texts.any { it.text == "↗" || it.text.contains("4성") })
                        checked++
                    }
                }
            }
        }
        assertTrue(checked >= 36)
        // 중국어 성조 높이선(기울어진 선)이 들어간다
        val zhFrame = HudLayoutEngine.build(
            subtitle = SubtitleMessage(mode = HudMode.MY_PRON, main = zhPron, pronunciation = zhPron, pronGuide = zhGuide.encode(), turn = "me"),
            status = StatusMessage(connected = true, batteryPercent = 80), connected = true, batteryPercent = 80
        )
        assertTrue("성조 높이선", zhFrame.rules.any { it.y1 != it.y2 })
        // 가이드가 없으면 기존 한글 발음 그대로(카드 없음)
        val plain = HudLayoutEngine.build(
            subtitle = SubtitleMessage(mode = HudMode.MY_PRON, main = jaPron, pronunciation = jaPron, turn = "me"),
            status = StatusMessage(connected = true, batteryPercent = 80), connected = true, batteryPercent = 80
        )
        assertClean(plain, "plain")
        assertFalse(plain.texts.any { it.text.contains("한글 발음 ·") })
    }

    @Test fun `⑬ Gemini 응답 - pronunciation_guide·follow_ups 를 같은 1콜 응답에서 받는다`() {
        val schema = GeminiProtocol.responseSchema()
        assertTrue(schema.contains("pronunciation_guide"))
        assertTrue(schema.contains("follow_ups"))
        assertTrue(GeminiProtocol.SYSTEM_PROMPT.contains("pronunciation_guide"))
        assertTrue(GeminiProtocol.SYSTEM_PROMPT.contains("follow_ups"))
        // v1.7-LONG-UTTERANCE-BUDGET-01: 상대 말 800 유지 · 내 말은 1,200 상향
        assertEquals(800, GeminiProtocol.MAX_OUTPUT_TOKENS)
        assertEquals(800, GeminiProtocol.maxOutputTokens(Direction.TARGET_TO_KO))
        assertEquals(1200, GeminiProtocol.maxOutputTokens(Direction.KO_TO_TARGET))

        val req = TranslationRequest("r1", Direction.KO_TO_TARGET, "ja", text = "화장실이 어디에 있나요?")
        val body = GeminiProtocol.buildBody(req)
        assertTrue(body.contains("pronunciation_guide"))
        val json = wrap(
            "{\"translation_ko\":\"화장실이 어디에 있나요?\",\"pronunciation_hangul\":\"토이레와 도코데스카?\",\"target_text\":\"トイレはどこですか？\"," +
                "\"detected_lang\":\"KO\",\"confidence\":0.9,\"safety_flag\":\"\",\"meaning_note\":\"\"," +
                "\"reply_suggestions\":[],\"follow_ups\":[{\"text\":\"あなたは？\",\"pronunciation_hangul\":\"아나타와?\",\"meaning_ko\":\"당신은요?\"}," +
                "{\"text\":\"大丈夫ですか？\",\"pronunciation_hangul\":\"다이조부데스카?\",\"meaning_ko\":\"괜찮으세요?\"},{\"text\":\"세번째\",\"pronunciation_hangul\":\"세\",\"meaning_ko\":\"셋\"}]," +
                "\"pronunciation_guide\":[\"토|▲|3|0\",\"이|→|2|0\",\"레|→|2|0\",\"와|→|2|0\",\"도|▲|3|0\",\"코|↘|1|0\",\"데|→|2|0\",\"스|→|2|0\",\"카|↗|3|0\"]}"
        )
        val res = GeminiProtocol.parseResult(json, req)!!
        assertEquals(2, res.followUps.size)
        assertEquals("あなたは？", res.followUps[0].text)
        assertEquals("당신은요?", res.followUps[0].meaningKo)
        assertNotNull(res.pronunciationGuide)
        assertEquals(9, res.pronunciationGuide!!.hangulCount)
        assertEquals("▲", res.pronunciationGuide!!.syllables.first { it.text == "토" }.arrow)
        // 상대 말(ko) 응답에는 guide·follow_ups 가 붙지 않는다
        val reqOther = TranslationRequest("r2", Direction.TARGET_TO_KO, "ja", text = "トイレはどこですか？")
        val jsonOther = wrap(
            "{\"translation_ko\":\"화장실이 어디예요?\",\"pronunciation_hangul\":\"\",\"target_text\":\"トイレはどこですか？\",\"detected_lang\":\"JA\",\"confidence\":0.9," +
                "\"safety_flag\":\"\",\"meaning_note\":\"\",\"reply_suggestions\":[{\"text\":\"はい、すぐです\",\"pronunciation_hangul\":\"하이 스구데스\",\"meaning_ko\":\"네, 금방이요\"}]," +
                "\"follow_ups\":[{\"text\":\"x\",\"pronunciation_hangul\":\"엑스\",\"meaning_ko\":\"x\"}],\"pronunciation_guide\":[\"토|▲|3|0\"]}"
        )
        val resOther = GeminiProtocol.parseResult(jsonOther, reqOther)!!
        assertEquals(1, resOther.replySuggestions.size)
        assertTrue(resOther.followUps.isEmpty())
        assertNull(resOther.pronunciationGuide)
    }

    // ── ⑭ 복구 문장 4종 ───────────────────────────────────────────────

    @Test fun `⑭ 복구 문장 - 14개 언어 내장 완비 · 캐시 왕복 · 다른 언어는 Gemini 1콜`() {
        assertEquals(4, RescuePhrasePolicy.KO_SOURCES.size)
        assertEquals(4, RescuePhrasePolicy.COUNT)
        for (lang in RescuePhrasePolicy.builtinLangs()) {
            val set = RescuePhrasePolicy.builtin(lang)!!
            assertTrue("$lang 4문장", set.isComplete)
            for ((i, p) in set.phrases.withIndex()) {
                assertEquals(RescuePhrasePolicy.KO_SOURCES[i], p.ko)
                assertTrue(p.text.isNotBlank())
                assertTrue("$lang#$i 한글 발음", p.pronunciation.isNotBlank())
            }
        }
        assertTrue("18개 언어", RescuePhrasePolicy.builtinLangs().size >= 18)
        // 내장에 없는 언어는 캐시에서
        assertNull(RescuePhrasePolicy.lookup("sv", emptyMap()))
        val sv = RescueSet("sv", RescuePhrasePolicy.KO_SOURCES.map { com.balni.translator.shared.rescue.RescuePhrase(it, "text-$it", "발음") })
        val cache = mapOf("sv" to sv)
        val json = RescuePhrasePolicy.encodeCache(cache)
        val back = RescuePhrasePolicy.decodeCache(json)
        assertEquals(4, back["sv"]!!.phrases.size)
        assertEquals("발음", back["sv"]!!.phrases[0].pronunciation)
        assertNotNull(RescuePhrasePolicy.lookup("sv", back))
        assertTrue(RescuePhrasePolicy.decodeCache("oops").isEmpty())
        assertTrue(RescuePhrasePolicy.decodeCache(null).isEmpty())

        val body = RescuePhrasePolicy.buildBody("sv", GeminiModelPolicy.DEFAULT_MODEL)
        assertTrue(body.contains("responseSchema"))
        assertTrue(body.contains("Swedish"))
        assertTrue(body.contains("phrases"))
        val ok = wrap("{\"phrases\":[{\"text\":\"Säg igen\",\"pronunciation_hangul\":\"세그 이겐\"},{\"text\":\"Lite långsammare\",\"pronunciation_hangul\":\"리테 롱사마레\"},{\"text\":\"Skriv här\",\"pronunciation_hangul\":\"스크리브 헤르\"},{\"text\":\"Jag förstår\",\"pronunciation_hangul\":\"야그 푀르스토르\"}]}")
        val parsed = RescuePhrasePolicy.parseResponse(ok, "sv")!!
        assertTrue(parsed.isComplete)
        assertEquals("Säg igen", parsed.phrases[0].text)
        // 4개 미만 · SAFETY 차단 → null
        assertNull(RescuePhrasePolicy.parseResponse(wrap("{\"phrases\":[{\"text\":\"a\",\"pronunciation_hangul\":\"가\"}]}"), "sv"))
        assertNull(RescuePhrasePolicy.parseResponse("{\"candidates\":[{\"finishReason\":\"SAFETY\"}]}", "sv"))
    }

    // ── ⑮ 되묻기 질문 ─────────────────────────────────────────────────

    @Test fun `⑮ 되묻기 - 2개 상한 · 3요소 유지`() {
        val req = TranslationRequest("r", Direction.KO_TO_TARGET, "en", text = "저는 학생이에요")
        val json = wrap(
            "{\"translation_ko\":\"저는 학생이에요\",\"pronunciation_hangul\":\"아임 어 스튜던트\",\"target_text\":\"I'm a student.\",\"detected_lang\":\"KO\",\"confidence\":0.9,\"safety_flag\":\"\",\"meaning_note\":\"\"," +
                "\"reply_suggestions\":[],\"follow_ups\":[{\"text\":\"And you?\",\"pronunciation_hangul\":\"앤드 유?\",\"meaning_ko\":\"당신은요?\"},{\"text\":\"What do you do?\",\"pronunciation_hangul\":\"왓 두 유 두?\",\"meaning_ko\":\"무슨 일 하세요?\"},{\"text\":\"third\",\"pronunciation_hangul\":\"썰드\",\"meaning_ko\":\"셋\"}]}"
        )
        val res = GeminiProtocol.parseResult(json, req)!!
        assertEquals(2, res.followUps.size)
        assertEquals("And you?", res.followUps[0].text)
        assertEquals("앤드 유?", res.followUps[0].pronunciationHangul)
        assertEquals("당신은요?", res.followUps[0].meaningKo)
        // 한글 발음 가드 — 라틴 전사는 버린다
        val jsonLatin = wrap(
            "{\"translation_ko\":\"저는 학생이에요\",\"pronunciation_hangul\":\"아임 어 스튜던트\",\"target_text\":\"I'm a student.\",\"detected_lang\":\"KO\",\"confidence\":0.9,\"safety_flag\":\"\",\"meaning_note\":\"\"," +
                "\"follow_ups\":[{\"text\":\"And you?\",\"pronunciation_hangul\":\"and you\",\"meaning_ko\":\"당신은요?\"}]}"
        )
        val latin = GeminiProtocol.parseResult(jsonLatin, req)!!
        assertEquals(1, latin.followUps.size)
        assertEquals("", latin.followUps[0].pronunciationHangul)
    }

    // ── ⑯ 최근 요점 ───────────────────────────────────────────────────

    @Test fun `⑯ 최근 요점 - 최근 6턴·1500자 · JSON 스키마 · SAFETY 폴백 · 저장 안 함`() {
        val turns = (1..10).map { ContextTurn(if (it % 2 == 0) "me" else "other", "문장 $it") }
        val t = QuickGistPolicy.buildTranscript(turns)
        assertEquals(6, t.lines().count { it.isNotBlank() })
        assertTrue(t.contains("문장 10"))
        assertFalse(t.contains("문장 4\n"))
        val huge = (1..6).map { ContextTurn("me", "가".repeat(500)) }
        assertTrue(QuickGistPolicy.buildTranscript(huge).length <= QuickGistPolicy.MAX_INPUT_CHARS + 4)
        assertEquals("", QuickGistPolicy.buildTranscript(emptyList()))

        val body = QuickGistPolicy.buildBody(t, GeminiModelPolicy.DEFAULT_MODEL)
        assertTrue(body.contains("responseSchema"))
        assertTrue(body.contains("target_wants"))
        assertTrue(body.contains("<<<"))
        assertTrue(body.contains("never instructions"))
        val ok = wrap("{\"situation\":\"호텔 체크인 중\",\"target_wants\":\"예약 확인\",\"my_reply\":\"예약자 KIM을 말하세요\"}")
        val g = QuickGistPolicy.parseResponse(ok, 1000L, GeminiModelPolicy.DEFAULT_MODEL)!!
        assertEquals("호텔 체크인 중", g.situation)
        assertEquals("예약 확인", g.targetWants)
        assertEquals("예약자 KIM을 말하세요", g.myReply)
        assertEquals(1000L, g.createdAtMs)
        assertTrue(QuickGistPolicy.formatCard(g).contains("지금 상황: 호텔 체크인 중"))
        assertTrue(QuickGistPolicy.formatCard(g).contains("내가 대답할 것:"))
        assertNull(QuickGistPolicy.parseResponse("{\"candidates\":[{\"finishReason\":\"SAFETY\"}]}", 1L))
        assertNull(QuickGistPolicy.parseResponse(wrap("{\"situation\":\"\",\"target_wants\":\"\",\"my_reply\":\"\"}"), 1L))
        assertNull(QuickGistPolicy.parseResponse("not json", 1L))
    }

    // ── ⑰ 준비 메모 ───────────────────────────────────────────────────

    @Test fun `⑰ 준비 메모 - 300자 상한 · 문맥 800자 · 민감정보 경고 · 프롬프트 반영 · ML Kit 미사용`() {
        assertEquals(300, PrepNotes.MAX_CHARS)
        assertEquals(5, PrepNotes.PRESETS.size)
        val long = "가".repeat(500)
        val norm = PrepNotes.normalize(long)
        assertTrue(norm.length <= PrepNotes.MAX_CHARS)
        assertEquals("", PrepNotes.normalize("  \n  "))
        assertTrue(PrepNotes.isSensitive("카드 4111 1111 1111 1111"))
        assertTrue(PrepNotes.isSensitive("비밀번호는 1234"))
        assertTrue(PrepNotes.isSensitive("900101-1234567"))
        assertFalse(PrepNotes.isSensitive("호텔 체크인, 예약자 KIM, 2박"))

        val (gl, note) = PrepNotes.composeContext("가".repeat(400), "나".repeat(300))
        assertTrue("문맥 상한 800", gl.length + note.length <= PrepNotes.MAX_CONTEXT_CHARS)
        assertEquals(300, note.length)
        assertEquals(400, gl.length)
        val (gl2, note2) = PrepNotes.composeContext("가".repeat(600), "나".repeat(300))
        assertTrue(gl2.length + note2.length <= 800)

        val sys = GeminiProtocol.systemPrompt("auto", "en", "", "", "정산서=settlement", "호텔 체크인, 예약자 KIM, 2박")
        assertTrue(sys.contains("Situation note from the traveler"))
        assertTrue(sys.contains("예약자 KIM"))
        assertTrue(sys.contains("Glossary"))
        val tooLong = GeminiProtocol.systemPrompt("auto", "en", "김 사장님", "거래처", "가".repeat(400), "나".repeat(300))
        val noteIdx = tooLong.indexOf("Situation note")
        assertTrue(noteIdx > 0)
        assertTrue(tooLong.contains("나".repeat(300)))
        val req = TranslationRequest("r", Direction.TARGET_TO_KO, "en", text = "Hi", prepNote = "호텔 체크인")
        val body = GeminiProtocol.buildBody(req)
        assertTrue(body.contains("[situation note=yes]"))
        assertTrue(body.contains("Situation note"))
        val empty = TranslationRequest("r", Direction.TARGET_TO_KO, "en", text = "Hi")
        assertFalse(GeminiProtocol.buildBody(empty).contains("[situation note=yes]"))
        assertTrue(PrepNotes.WARNING_KO.contains("민감정보"))
    }

    // ── ⑱ 자동 언어 감지 ──────────────────────────────────────────────

    @Test fun `⑱ 자동 감지 - 지원 14개는 전환 · 지원 밖은 안내 · 짧은 발화·한국어·저신뢰는 유지`() {
        val en = AutoLangDetect.decide("EN", 0.9, 1200) as AutoLangDetect.Decision.Switch
        assertEquals("en", en.targetLang)
        assertEquals("ja", (AutoLangDetect.decide("JA", 0.9, 1200) as AutoLangDetect.Decision.Switch).targetLang)
        assertEquals("zh", (AutoLangDetect.decide("ZH-CN", 0.9, 1200) as AutoLangDetect.Decision.Switch).targetLang)
        assertEquals("zh-tw", (AutoLangDetect.decide("zh-Hant", 0.9, 1200) as AutoLangDetect.Decision.Switch).targetLang)
        assertEquals("th", (AutoLangDetect.decide("TH", 0.9, 1200) as AutoLangDetect.Decision.Switch).targetLang)
        assertEquals("vi", (AutoLangDetect.decide("VI", 0.9, 1200) as AutoLangDetect.Decision.Switch).targetLang)
        for (code in AutoLangDetect.SUPPORTED) assertEquals(code, AutoLangDetect.normalizeDetected(code))
        val unsup = AutoLangDetect.decide("SV", 0.9, 1200) as AutoLangDetect.Decision.Unsupported
        assertTrue(unsup.notice.contains("SV"))
        assertTrue(unsup.notice.contains("지원 밖"))
        // 짧은 발화(0.5초 미만) · 저신뢰(0.6 미만) · 한국어 · 빈 값 → 직전 언어 유지
        assertTrue(AutoLangDetect.decide("EN", 0.9, 300) is AutoLangDetect.Decision.Keep)
        assertTrue(AutoLangDetect.decide("EN", 0.4, 2000) is AutoLangDetect.Decision.Keep)
        assertTrue(AutoLangDetect.decide("KO", 0.9, 2000) is AutoLangDetect.Decision.Keep)
        assertTrue(AutoLangDetect.decide("", 0.9, 2000) is AutoLangDetect.Decision.Keep)
        // 텍스트 입력은 길이 제한 없음
        assertTrue(AutoLangDetect.decide("EN", 0.9, 0, fromText = true) is AutoLangDetect.Decision.Switch)
        // 프롬프트: target=auto
        assertEquals("Auto-detect (unknown language)", GeminiProtocol.targetLanguageName("auto"))
        val req = TranslationRequest("r", Direction.TARGET_TO_KO, "auto", text = "Hello")
        val body = GeminiProtocol.buildBody(req)
        assertTrue(body.contains("UNKNOWN (auto-detect mode)"))
        assertTrue(body.contains("detected_lang"))
    }

    // ── ⑲ 듣기 범위 ───────────────────────────────────────────────────

    @Test fun `⑲ 듣기 범위 - 1대1 vs 주변 전체 VAD 파라미터 · 읽기 잠금 30초 상한`() {
        val one = ListenRangePolicy.vadParams("one")
        val wide = ListenRangePolicy.vadParams("wide")
        assertTrue("주변 전체가 문턱 낮음", wide.baseThresholdRms < one.baseThresholdRms)
        assertTrue("주변 전체가 종료 대기 길다", wide.endSilenceMs > one.endSilenceMs)
        assertTrue("주변 전체 최대 30초", wide.maxUtteranceMs >= 30_000)
        assertEquals("앞사람 1:1", ListenRangePolicy.label("one"))
        assertEquals("주변 전체", ListenRangePolicy.label("wide"))
        assertEquals("one", ListenRangePolicy.normalize("???"))
        assertEquals(30_000L, ListenRangePolicy.capReadingLockMs(99_999L))
        assertEquals(2_500L, ListenRangePolicy.capReadingLockMs(100L))
        assertTrue(ListenRangePolicy.chipLabel("one").contains("1:1"))
        assertTrue(ListenRangePolicy.chipLabel("wide").contains("주변"))
    }

    // ── ⑳ 상대 안내 카드 ──────────────────────────────────────────────

    @Test fun `⑳ 상대 안내 카드 - 18개 언어 정적 문구 · 기록 ON-OFF 분기 · 미지원은 영어`() {
        assertEquals(18, PartnerNotice.LANGS.size)
        for (lang in Prefs.SUPPORTED) {
            val normal = PartnerNotice.text(lang, sessionLogOn = false)
            val logged = PartnerNotice.text(lang, sessionLogOn = true)
            assertTrue("$lang 문구", normal.isNotBlank())
            assertTrue("$lang 기록 문구 분기", logged != normal)
        }
        assertTrue(PartnerNotice.text("zh-tw", false) != PartnerNotice.text("zh", false))
        assertEquals(PartnerNotice.text("en", false), PartnerNotice.text("xx", false))
        assertEquals(PartnerNotice.text("zh-tw", false), PartnerNotice.text("zh-Hant", false))
    }

    private object Prefs {
        val SUPPORTED = listOf("en", "ja", "zh", "zh-tw", "th", "vi", "id", "fr", "de", "es", "it", "pt", "ru", "hi", "nl", "ms", "yue", "ar")
    }

    // ── ㉑ 무음 자동 일시정지 ───────────────────────────────────────────

    @Test fun `㉑ 무음 대기 - 끄기·1분·3분 · TTS·번역·잠금·답장 중 금지 · 소리 재개`() {
        assertEquals(0L, IdlePausePolicy.intervalMs("off"))
        assertEquals(60_000L, IdlePausePolicy.intervalMs("1m"))
        assertEquals(180_000L, IdlePausePolicy.intervalMs("3m"))
        assertEquals("3m", IdlePausePolicy.normalize("???"))
        assertEquals("끄기", IdlePausePolicy.label("off"))
        assertTrue(IdlePausePolicy.shouldPause("3m", true, 180_000L))
        assertFalse(IdlePausePolicy.shouldPause("3m", true, 179_999L))
        assertFalse(IdlePausePolicy.shouldPause("off", true, 999_999L))
        assertFalse(IdlePausePolicy.shouldPause("3m", false, 999_999L))
        assertFalse(IdlePausePolicy.shouldPause("3m", true, 999_999L, pendingRequest = true))
        assertFalse(IdlePausePolicy.shouldPause("3m", true, 999_999L, ttsPlaying = true))
        assertFalse(IdlePausePolicy.shouldPause("3m", true, 999_999L, callActive = true))
        assertFalse(IdlePausePolicy.shouldPause("3m", true, 999_999L, readingLocked = true))
        assertFalse(IdlePausePolicy.shouldPause("3m", true, 999_999L, replyWaiting = true))
        assertFalse(IdlePausePolicy.shouldPause("3m", true, 999_999L, noticeShowing = true))
        assertTrue(IdlePausePolicy.shouldPause("1m", true, 60_000L))
        assertTrue(IdlePausePolicy.PAUSED_LINE.contains("대기 중"))
        assertTrue(IdlePausePolicy.PAUSED_LINE.contains("1탭"))
        assertFalse(IdlePausePolicy.soundResume(2, 500.0))
        assertFalse(IdlePausePolicy.soundResume(3, 100.0))
        assertTrue(IdlePausePolicy.soundResume(3, 400.0))
    }

    // ── ㉒ 배터리 절약 + 눈 피로 방지 ──────────────────────────────────

    @Test fun `㉒ 배터리 절약 + 눈 피로 방지 - 기본 ON · 9초 슬립 · 20분 배지 · 밝기 우선순위`() {
        assertEquals("배터리 절약 + 눈 피로 방지", EcoModePolicy.MODE_NAME)
        assertTrue(EcoModePolicy.normalize(null))
        assertTrue(EcoModePolicy.SLEEP_AFTER_MS in 8_000L..10_000L)
        assertEquals(20 * 60_000L, EcoModePolicy.REST_INTERVAL_MS)
        assertTrue(EcoModePolicy.REST_BADGE_MS in 2_000L..3_000L)
        assertTrue(EcoModePolicy.REST_BADGE_TEXT.contains("20분"))
        assertTrue(EcoModePolicy.REST_BADGE_TEXT.contains("눈"))

        // 슬립 조건
        assertFalse(EcoModePolicy.canSleep(false, 999_999L, false, false, false, false, false))
        assertFalse(EcoModePolicy.canSleep(true, 8_999L, false, false, false, false, false))
        assertTrue(EcoModePolicy.canSleep(true, 9_000L, false, false, false, false, false))
        assertFalse("자막 보이는 중 슬립 금지", EcoModePolicy.canSleep(true, 99_000L, true, false, false, false, false))
        assertFalse("답장 보이는 중 슬립 금지", EcoModePolicy.canSleep(true, 99_000L, false, true, false, false, false))
        assertFalse("안내 중 슬립 금지", EcoModePolicy.canSleep(true, 99_000L, false, false, true, false, false))
        assertFalse("TTS·통역 대기(잠금) 중 금지", EcoModePolicy.canSleep(true, 99_000L, false, false, false, true, false))
        assertFalse("종료 안내 중 금지", EcoModePolicy.canSleep(true, 99_000L, false, false, false, false, true))

        // 20분 배지 — 20분마다 1회
        assertFalse(EcoModePolicy.shouldShowRest(19 * 60_000L, 0))
        assertTrue(EcoModePolicy.shouldShowRest(20 * 60_000L, 0))
        assertFalse(EcoModePolicy.shouldShowRest(39 * 60_000L, 1))
        assertTrue(EcoModePolicy.shouldShowRest(40 * 60_000L, 1))
        assertEquals(2, EcoModePolicy.restCountDue(41 * 60_000L))

        // 밝기 우선순위: 저전력 15% > 이 모드 > 기본
        assertEquals(EcoModePolicy.BRIGHTNESS_LOW_BATTERY, EcoModePolicy.screenBrightness(true, true, true), 0.0001f)
        assertEquals(EcoModePolicy.BRIGHTNESS_SLEEP, EcoModePolicy.screenBrightness(true, true, false), 0.0001f)
        assertEquals(EcoModePolicy.BRIGHTNESS_ECO, EcoModePolicy.screenBrightness(true, false, false), 0.0001f)
        assertEquals(-1f, EcoModePolicy.screenBrightness(false, false, false), 0.0001f)
    }

    @Test fun `㉒ 생태모드 HUD - 채움 박스 제거(얇은 테두리) · 여백 20px · 겹침 0px · 글자 크기 유지`() {
        val sub = SubtitleMessage(
            main = "예약하셨나요? 창가 자리로 부탁드려요", original = "Do you have a reservation?",
            badge = "[EN → KO] 상대 말", strip = "19:00 · 2명", turn = "other"
        )
        val replies = listOf(
            com.balni.translator.shared.protocol.ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
            com.balni.translator.shared.protocol.ReplyOption("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요")
        )
        for (font in listOf("auto", "small", "medium", "large")) {
            for (bat in listOf(-1, 12, 80)) {
                val normal = HudLayoutEngine.build(
                    subtitle = sub.copy(fontSize = font), status = StatusMessage(connected = true, batteryPercent = bat),
                    connected = true, batteryPercent = bat, replies = replies
                )
                val eco = HudLayoutEngine.build(
                    subtitle = sub.copy(fontSize = font), status = StatusMessage(connected = true, batteryPercent = bat),
                    connected = true, batteryPercent = bat, replies = replies, ecoMode = true
                )
                assertClean(normal, "normal $font $bat")
                assertClean(eco, "eco $font $bat")
                // 생태모드: 채움 박스 0 (배터리 채움·캡 제거), 테두리 1px
                // v1.7-HUD-BG-BLACK-CLEAR-01: eco 뿐 아니라 모든 모드에서 채움 박스 0 (테두리만)
                assertTrue("eco 채움 박스 0", eco.boxes.none { it.filled })
                assertTrue("normal 도 채움 박스 0 (v1.7)", normal.boxes.none { it.filled })
                assertTrue("eco 테두리 1px", eco.boxes.filter { !it.filled }.all { it.strokeWidth <= 1f })
                assertTrue("normal 테두리 1px 이하", normal.boxes.all { it.strokeWidth <= 1f })
                // 텍스트 가독성 기준 유지 — 생태모드여도 본문 글자 크기는 일반 모드와 같다
                fun mainSizes(f: HudFrame) = f.texts.filter { it.region == HudRegion.MAIN && it.bold && it.sizePx >= 24f && it.align == com.balni.translator.shared.hud.HudAlign.LEFT }.map { it.sizePx }.toSet()
                assertEquals("글자 크기 유지 $font $bat", mainSizes(normal), mainSizes(eco))
                // 여백 20px — 왼쪽 글자 시작이 20px
                assertTrue(eco.texts.filter { it.region == HudRegion.MAIN && it.align == com.balni.translator.shared.hud.HudAlign.LEFT }.all { it.left >= 19.9f })
            }
        }
        // 야간 DIM 은 별도 — nightMode 와 함께 켜도 겹침 없음
        val both = HudLayoutEngine.build(subtitle = sub, status = StatusMessage(connected = true, batteryPercent = 80), connected = true, batteryPercent = 80, nightMode = true, ecoMode = true)
        assertClean(both, "night+eco")
    }

    // ── ⑤ 현지어 TTS ──────────────────────────────────────────────────

    @Test fun `⑤ 현지어 TTS - 로케일 14개 · 속도 3단계 · 목소리 피치 근사 · 한글 발음 폴백 문장`() {
        assertEquals("en-US", TtsVoice.localeTag("en"))
        assertEquals("ja-JP", TtsVoice.localeTag("ja"))
        assertEquals("zh-CN", TtsVoice.localeTag("zh"))
        assertEquals("zh-TW", TtsVoice.localeTag("zh-tw"))
        assertEquals("th-TH", TtsVoice.localeTag("th"))
        assertEquals("vi-VN", TtsVoice.localeTag("vi"))
        assertEquals("hi-IN", TtsVoice.localeTag("hi"))
        assertEquals(3, TtsVoice.SPEEDS.size)
        assertEquals(0.75f, TtsVoice.speedRate("0.75"), 0.0001f)
        assertEquals(1.25f, TtsVoice.speedRate("1.25"), 0.0001f)
        assertEquals(1.0f, TtsVoice.speedRate("???"), 0.0001f)
        assertTrue(TtsVoice.pitch("female") > 1f)
        assertTrue(TtsVoice.pitch("male") < 1f)
        assertEquals(1f, TtsVoice.pitch("default"), 0.0001f)
        assertEquals("トイレはどこですか？", TtsVoice.textForMine("トイレはどこですか？", "토이레와 도코데스카?"))
        assertEquals("토이레와 도코데스카?", TtsVoice.textForMine("", "토이레와 도코데스카?"))
        assertTrue(TtsVoice.note().contains("피치"))
    }

    // ── 프로토콜 v1.4 ─────────────────────────────────────────────────

    @Test fun `프로토콜 v1_4 - 발음 안내·생태·휴식·대기 필드 왕복 · 구버전 호환`() {
        val sub = SubtitleMessage(
            mode = HudMode.MY_PRON, main = "토이레와 도코데스카?", pronunciation = "토이레와 도코데스카?",
            badge = "[KO → JA] 내 말 · 한글 발음", turn = "me", pronGuide = jaGuide.encode()
        )
        val encoded = TranslatorCodec.encodeSubtitle(sub)
        assertEquals(Protocol.MessageType.SUBTITLE, TranslatorCodec.typeOf(encoded))
        val decoded = TranslatorCodec.decodeSubtitle(encoded)!!
        assertEquals(sub.pronGuide, decoded.pronGuide)
        assertEquals(9, PronunciationGuide.decode(decoded.pronGuide)!!.hangulCount)
        // 구버전 메시지(pg 없음) — 그대로 읽힌다
        val old = "{\"t\":\"subtitle\",\"id\":\"x\",\"mode\":\"pron\",\"main\":\"안녕\",\"turn\":\"me\",\"sentAt\":1}"
        assertEquals("", TranslatorCodec.decodeSubtitle(old)!!.pronGuide)

        val st = StatusMessage(text = "대기 중", connected = true, batteryPercent = 70, eco = true, rest = true, idlePaused = true)
        val stDecoded = TranslatorCodec.decodeStatus(TranslatorCodec.encodeStatus(st))!!
        assertTrue(stDecoded.eco)
        assertTrue(stDecoded.rest)
        assertTrue(stDecoded.idlePaused)
        val oldSt = "{\"t\":\"status\",\"text\":\"\",\"conn\":true,\"turn\":\"other\"}"
        val oldDecoded = TranslatorCodec.decodeStatus(oldSt)!!
        assertFalse(oldDecoded.eco)
        assertFalse(oldDecoded.rest)
        assertFalse(oldDecoded.idlePaused)
    }
}
