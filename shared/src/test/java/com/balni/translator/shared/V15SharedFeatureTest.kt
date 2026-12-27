package com.balni.translator.shared

import com.balni.translator.shared.audio.DataSaverPolicy
import com.balni.translator.shared.audio.NetInfo
import com.balni.translator.shared.emergency.EmergencyCardPolicy
import com.balni.translator.shared.emergency.MedicalCard
import com.balni.translator.shared.engine.AutoLangDetect
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.PrepNotes
import com.balni.translator.shared.engine.ProfileEntry
import com.balni.translator.shared.engine.ProfilePackPolicy
import com.balni.translator.shared.engine.TranslationRequest
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.extract.KeyInfoExtractor
import com.balni.translator.shared.fallback.FallbackPolicy
import com.balni.translator.shared.fallback.TranslationLane
import com.balni.translator.shared.hud.EcoModePolicy
import com.balni.translator.shared.hud.HudFrame
import com.balni.translator.shared.hud.HudGlyphPolicy
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.hud.QuietModePolicy
import com.balni.translator.shared.lang.LangRegistry
import com.balni.translator.shared.offline.OfflinePack
import com.balni.translator.shared.offline.OfflinePhrasePack
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.rescue.RescuePhrasePolicy
import com.balni.translator.shared.session.ArchiveEntry
import com.balni.translator.shared.session.ConversationArchivePolicy
import com.balni.translator.shared.session.SessionLogEntry
import com.balni.translator.shared.session.SessionLogExporter
import com.balni.translator.shared.session.TripWipePolicy
import com.balni.translator.shared.text.HangulPronunciation
import com.balni.translator.shared.text.PartnerNotice
import com.balni.translator.shared.text.RtlPolicy
import com.balni.translator.shared.text.TextCut
import com.balni.translator.shared.text.TextMetrics
import com.balni.translator.shared.text.TtsVoice
import com.balni.translator.shared.turn.EchoGuard
import com.balni.translator.shared.usage.UsageMeter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Balni 양방향 통역 v1.5 공통(shared) 테스트 —
 * LangRegistry 18개 언어 · NL/MS/YUE/AR · 자동 감지 보완 · NET VALIDATED · 오프라인 팩 ·
 * 전화 통역 · 데이터 절약 · 로그 타임코드 · 기록함 · 응급 카드 · TTS 로케일 · 야외 프리셋 ·
 * 조용한 곳 · 태국어 줄바꿈 · RTL · 국제 키 스트립 · 초기화 시각 · 답장 2줄 · 아바타 말풍선 · 글리프 QA.
 */
class V15SharedFeatureTest {

    private fun assertClean(frame: HudFrame, label: String = "") {
        val findings = HudOverlapChecker.check(frame)
        assertTrue("겹침/이탈 ${findings.size}건 $label: $findings", findings.isEmpty())
    }

    private fun wrap(json: String) = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":${MiniJson.quote(json)}}]}}]}"

    // ── 1. LangRegistry 단일 레지스트리 ──────────────────────────────

    @Test fun `LANG-REGISTRY - 18개 언어가 모든 메타데이터 표에 존재한다`() {
        assertEquals(18, LangRegistry.SUPPORTED.size)
        for (c in listOf("nl", "ms", "yue", "ar")) assertTrue("v1.5 추가 $c", c in LangRegistry.SUPPORTED_CODES)
        for (lang in LangRegistry.SUPPORTED_CODES) {
            val info = LangRegistry.info(lang)!!
            assertEquals(lang, info.code)
            assertTrue("$lang label", info.labelKo.isNotBlank() && info.labelKo != lang)
            assertTrue("$lang chip", info.chip.isNotBlank())
            assertTrue("$lang tts", info.ttsLocale.contains("-"))
            assertTrue("$lang prompt", info.promptName.isNotBlank())
            assertTrue("$lang iso", info.iso.isNotBlank())
            // 8개 목록이 모두 같은 레지스트리에서 파생된다
            assertTrue("$lang AutoLangDetect", lang in AutoLangDetect.SUPPORTED)
            assertTrue("$lang PartnerNotice 문구", PartnerNotice.text(lang, false).isNotBlank() && PartnerNotice.text(lang, true) != PartnerNotice.text(lang, false))
            assertNotNull("$lang 복구 문장 내장", RescuePhrasePolicy.builtin(lang))
            assertTrue("$lang TTS 로케일", TtsVoice.localeTag(lang) == info.ttsLocale)
            assertEquals(info.ttsName, TtsVoice.localeName(lang))
            assertEquals(info.promptName, GeminiProtocol.targetLanguageName(lang))
            assertEquals(lang, AutoLangDetect.normalizeDetected(lang))
            assertEquals(info.labelKo, AutoLangDetect.displayName(lang))
        }
        assertEquals(18, PartnerNotice.LANGS.size)
        assertEquals(18, AutoLangDetect.SUPPORTED.size)
        // 지역 변이 4종 (v1.7.2: en-AU 추가)
        assertEquals(listOf("en-GB", "en-AU", "es-419", "pt-BR"), LangRegistry.VARIANT_CODES)
        assertEquals("en-GB", TtsVoice.localeTag("en-GB"))
        assertEquals("es-419", TtsVoice.localeTag("es-419"))
        assertEquals("pt-BR", TtsVoice.localeTag("pt-BR"))
        assertEquals("en", LangRegistry.baseCode("en-GB"))
        assertEquals("es", LangRegistry.baseCode("es-419"))
        assertEquals("pt", LangRegistry.baseCode("pt-BR"))
        assertTrue(LangRegistry.promptName("en-GB").contains("UK"))
        assertTrue(LangRegistry.promptName("pt-BR").contains("Brazil"))
        // 정규화
        assertEquals("nl", LangRegistry.normalize("NL"))
        assertEquals("ms", LangRegistry.normalize("ms_MY"))
        assertEquals("yue", LangRegistry.normalize("zh-HK"))
        assertEquals("yue", LangRegistry.normalize("cantonese"))
        assertEquals("zh-tw", LangRegistry.normalize("zh-Hant"))
        assertEquals("en", LangRegistry.normalize("xx"))
        assertEquals("en-GB", LangRegistry.normalize("en-gb"))
    }

    @Test fun `LANG-NL-MY - NL·MS·YUE·AR 자동감지·TTS·복구·안내·프롬프트`() {
        assertEquals("nl", (AutoLangDetect.decide("NL", 0.9, 1200) as AutoLangDetect.Decision.Switch).targetLang)
        assertEquals("ms", (AutoLangDetect.decide("MS", 0.9, 1200) as AutoLangDetect.Decision.Switch).targetLang)
        assertEquals("yue", (AutoLangDetect.decide("YUE", 0.9, 1200) as AutoLangDetect.Decision.Switch).targetLang)
        assertEquals("yue", (AutoLangDetect.decide("ZH-HK", 0.9, 1200) as AutoLangDetect.Decision.Switch).targetLang)
        assertEquals("ar", (AutoLangDetect.decide("AR", 0.9, 1200) as AutoLangDetect.Decision.Switch).targetLang)
        assertEquals("nl-NL", TtsVoice.localeTag("nl"))
        assertEquals("ms-MY", TtsVoice.localeTag("ms"))
        assertEquals("yue-HK", TtsVoice.localeTag("yue"))
        assertEquals("ar-SA", TtsVoice.localeTag("ar"))
        // 모르는 코드는 en-US 로 몰래 바꾸지 않고 Locale.forLanguageTag 로 만든다
        assertEquals("sv", TtsVoice.localeTag("sv"))
        for (lang in listOf("nl", "ms", "yue", "ar")) {
            val set = RescuePhrasePolicy.builtin(lang)!!
            assertTrue("$lang 복구 4문장", set.isComplete && set.phrases.all { it.pronunciation.isNotBlank() })
            assertTrue("$lang 프롬프트 이름", GeminiProtocol.targetLanguageName(lang).isNotBlank())
        }
        assertEquals("Dutch", GeminiProtocol.targetLanguageName("nl"))
        assertEquals("Malay", GeminiProtocol.targetLanguageName("ms"))
        assertEquals("Cantonese", GeminiProtocol.targetLanguageName("yue"))
        assertEquals("Arabic", GeminiProtocol.targetLanguageName("ar"))
        assertTrue(LangRegistry.ISO_EXAMPLES.contains("NL") && LangRegistry.ISO_EXAMPLES.contains("MS") && LangRegistry.ISO_EXAMPLES.contains("YUE") && LangRegistry.ISO_EXAMPLES.contains("AR"))
    }

    // ── 2. AUTO-DETECT-02 ─────────────────────────────────────────────

    @Test fun `AUTO-DETECT-02 - 미지원 감지 안내 보존 · ISO 예시 NL·MS·YUE · 프롬프트 충돌 제거`() {
        val kept = AutoLangDetect.unsupportedNoticeKeptTranslation("SV")
        assertTrue(kept.contains("SV") && kept.contains("한국어 번역"))
        val req = TranslationRequest("r", Direction.TARGET_TO_KO, "auto", text = "Hej")
        val sys = GeminiProtocol.systemPrompt("auto", "auto")
        assertTrue(sys.contains("NL, MS, YUE, AR"))
        assertTrue("reply_suggestions 한글 발음 허용", sys.contains("reply_suggestions and follow_ups still include pronunciation_hangul"))
        assertFalse("v1.4 충돌 문구 제거", sys.contains("pronunciation_hangul and pronunciation_guide stay empty in this mode"))
        assertTrue(GeminiProtocol.buildBody(req).contains("Auto-detect"))
    }

    // ── 3. NET-VALIDATED-02 ───────────────────────────────────────────

    @Test fun `NET-VALIDATED - VALIDATED false 여도 INTERNET 있으면 시도 · 실패 시에만 차단망·VPN 안내`() {
        assertTrue(FallbackPolicy.shouldAttemptGemini(hasInternet = true, validated = false))
        assertTrue(FallbackPolicy.shouldAttemptGemini(hasInternet = true, validated = true))
        assertFalse(FallbackPolicy.shouldAttemptGemini(hasInternet = false, validated = true))
        assertTrue(FallbackPolicy.isCaptivePortalCapture(302, redirectedToLogin = true))
        assertFalse(FallbackPolicy.isCaptivePortalCapture(200, redirectedToLogin = false))
        val ok = FallbackPolicy.decide(errorKind = null, targetLang = "en", online = true, captivePortal = false, notValidated = true)
        assertEquals(TranslationLane.GEMINI, ok.lane)
        val fail = FallbackPolicy.decide(errorKind = FallbackPolicy.KIND_TIMEOUT, targetLang = "th", notValidated = true, offlinePackReady = true)
        assertEquals(TranslationLane.MLKIT, fail.lane)
        assertTrue(fail.userMessage.contains("VPN"))
        assertTrue(fail.userMessage.contains("차단망"))
        assertTrue("오프라인 팩 안내", fail.userMessage.contains("오프라인 필수 문장 팩"))
        val plain = FallbackPolicy.decide(errorKind = FallbackPolicy.KIND_TIMEOUT, targetLang = "th", notValidated = false)
        assertFalse(plain.userMessage.contains("VPN"))
    }

    // ── 4. OFFLINE-CARDS-01 ───────────────────────────────────────────

    @Test fun `OFFLINE-CARDS - 10문장 팩 1콜 파싱 · 캐시 왕복 · API 0회 재생 데이터`() {
        assertEquals(10, OfflinePhrasePack.COUNT)
        assertEquals(10, OfflinePhrasePack.SOURCES.size)
        for (cat in listOf("인사", "가격", "천천히", "병원", "약국", "화장실", "택시", "집주인", "은행", "응급")) {
            assertTrue("분류 $cat", cat in OfflinePhrasePack.CATEGORIES)
        }
        val body = OfflinePhrasePack.buildBody("th", com.balni.translator.shared.engine.GeminiModelPolicy.DEFAULT_MODEL)
        assertTrue(body.contains("Thai") && body.contains("responseSchema") && body.contains("안녕하세요"))
        val phrases = (1..10).joinToString(",") { "{\"text\":\"문장 $it\",\"pronunciation_hangul\":\"문장$it\"}" }
        val ok = wrap("{\"phrases\":[$phrases]}")
        val pack = OfflinePhrasePack.parseResponse(ok, "th", 1234L)!!
        assertTrue(pack.isComplete)
        assertEquals("인사", pack.phrases[0].category)
        assertEquals("안녕하세요", pack.phrases[0].ko)
        assertEquals("문장 1", pack.phrases[0].text)
        val cacheJson = OfflinePhrasePack.encodeCache(mapOf("th" to pack))
        val back = OfflinePhrasePack.decodeCache(cacheJson)
        assertTrue(back["th"]!!.isComplete)
        assertEquals(pack.phrases.map { it.text }, back["th"]!!.phrases.map { it.text })
        assertTrue(OfflinePhrasePack.packOf(back["th"], "th") != null)
        assertNull(OfflinePhrasePack.packOf(back["th"], "vi"))
        // 10개 미만 · SAFETY → null
        assertNull(OfflinePhrasePack.parseResponse(wrap("{\"phrases\":[{\"text\":\"a\",\"pronunciation_hangul\":\"가\"}]}"), "th"))
        assertNull(OfflinePhrasePack.parseResponse("{\"candidates\":[{\"finishReason\":\"SAFETY\"}]}", "th"))
        assertTrue(OfflinePhrasePack.buttonLabel("태국어").contains("이 나라 오프라인 팩 받기"))
    }

    // ── 5. DATA-SAVER-01 ──────────────────────────────────────────────

    @Test fun `DATA-SAVER - 로밍·미터드 감지 · 바이트 어림 · 15초 상한 · 1회 시도`() {
        assertTrue(DataSaverPolicy.shouldSuggest(NetInfo(hasInternet = true, roaming = true)))
        assertTrue(DataSaverPolicy.shouldSuggest(NetInfo(hasInternet = true, metered = true)))
        assertFalse(DataSaverPolicy.shouldSuggest(NetInfo(hasInternet = true, metered = false)))
        assertFalse(DataSaverPolicy.shouldSuggest(NetInfo(hasInternet = false, metered = true)))
        assertTrue(DataSaverPolicy.suggestionText(NetInfo(true, roaming = true)).contains("로밍"))
        val bytes = DataSaverPolicy.uploadBytes(25.0)
        assertTrue("25초 음성 ≈ 1MB: $bytes", bytes in 1_000_000L..1_200_000L)
        assertTrue(DataSaverPolicy.textUploadBytes("안녕하세요") < 10_000L)
        assertTrue(DataSaverPolicy.formatBytes(bytes).contains("MB"))
        assertTrue(DataSaverPolicy.formatBytes(DataSaverPolicy.textUploadBytes("안녕하세요")).contains("B"))
        assertTrue(DataSaverPolicy.formatBytes(1_500L).contains("KB"))
        assertTrue(DataSaverPolicy.estimateLine(4.0, textFirst = true, textLen = 10).contains("데이터 절약"))
        assertEquals(15_000, DataSaverPolicy.maxUtteranceMs(true, 25_000))
        assertEquals(15_000, DataSaverPolicy.maxUtteranceMs(true, 30_000))
        assertEquals(30_000, DataSaverPolicy.maxUtteranceMs(false, 30_000))
        assertEquals(1, DataSaverPolicy.maxAttempts(true))
        assertEquals(3, DataSaverPolicy.maxAttempts(false))
    }

    // ── 6. CALL-MODE-01 ───────────────────────────────────────────────

    @Test fun `CALL-MODE - 기본 차단 유지 · 명시적 ON 만 통화 중 허용 · 통화 종료 시 자동 OFF`() {
        val g = EchoGuard()
        g.onAudioMode(EchoGuard.MODE_IN_CALL, 1_000L)
        assertTrue(g.callActive)
        assertFalse("기본은 차단", g.canOpenMic(1_100L))
        assertEquals(EchoGuard.CALL_BLOCK_REASON, g.micBlockReason(1_100L))
        g.setCallTranslationMode(true, 1_200L)
        assertTrue("명시적 ON 이면 통화 중에도 열린다", g.canOpenMic(1_300L))
        assertNull(g.micBlockReason(1_300L))
        // 통화 종료 → 자동 OFF
        g.onAudioMode(0, 2_000L)
        assertFalse(g.callActive)
        assertFalse("통화가 끝나면 자동으로 꺼짐", g.callTranslationMode)
        // 다음 통화는 다시 차단
        g.onAudioMode(EchoGuard.MODE_IN_CALL, 3_000L)
        assertFalse(g.canOpenMic(3_100L))
        // 읽기 잠금은 전화 통역 모드에서도 유지
        g.setCallTranslationMode(true, 3_200L)
        g.onPronunciationShown(3_300L, "안녕하세요 반갑습니다")
        assertFalse(g.canOpenMic(3_400L))
        assertTrue(g.canOpenMic(10_000L))
        assertTrue(com.balni.translator.shared.turn.CallTranslationPolicy.NOTICE.contains("이번 세션"))
        assertTrue(com.balni.translator.shared.turn.CallTranslationPolicy.shouldAutoOff(callEnded = true, wasCallActive = true))
        assertFalse(com.balni.translator.shared.turn.CallTranslationPolicy.shouldAutoOff(false, true))
    }

    // ── 7. LOG-TIME-01 ────────────────────────────────────────────────

    @Test fun `LOG-TIME - epoch ms 입력도 세션 시작 기준 00_00_00 상대시간으로`() {
        val base = 1_766_000_000_000L
        val entries = listOf(
            SessionLogEntry(index = 1, startMs = base, endMs = base + 2_000L, sourceText = "Hi", translatedText = "안녕"),
            SessionLogEntry(index = 2, startMs = base + 5_250L, endMs = base + 7_500L, sourceText = "Bye", translatedText = "잘 가")
        )
        val srt = SessionLogExporter.srt(entries)
        assertTrue(srt.contains("00:00:00,000 --> 00:00:02,000"))
        assertTrue(srt.contains("00:00:05,250 --> 00:00:07,500"))
        assertFalse("epoch ms 그대로면 49만 시간대", srt.contains("490555"))
        val vtt = SessionLogExporter.vtt(entries)
        assertTrue(vtt.contains("00:00:00.000 --> 00:00:02.000"))
        val csv = SessionLogExporter.csv(entries)
        assertTrue(csv.contains(",\"00:00:00,000\",\"00:00:02,000\","))
        // 이미 상대시간이면 그대로
        val rel = listOf(SessionLogEntry(index = 1, startMs = 1_000L, endMs = 2_000L, sourceText = "a"))
        assertTrue(SessionLogExporter.srt(rel).contains("00:00:01,000 --> 00:00:02,000"))
        // relativize 직접
        val norm = SessionLogExporter.relativize(entries)
        assertEquals(0L, norm[0].startMs)
        assertEquals(5_250L, norm[1].startMs)
    }

    // ── 8. HISTORY-ARCHIVE-01 ─────────────────────────────────────────

    @Test fun `HISTORY-ARCHIVE - 날짜별 인코딩 · 검색(키워드·날짜·언어) · 보존 만료 · 내보내기`() {
        val tz = TimeZone.getTimeZone("Asia/Seoul")
        val cal = Calendar.getInstance(tz).apply { set(2026, 11, 20, 10, 0, 0); set(Calendar.MILLISECOND, 0) }
        val t1 = cal.timeInMillis
        val entries = listOf(
            ArchiveEntry(t1, "other", "target_to_ko", "th", "มียาไหม", "약 있나요?", "", "gemini"),
            ArchiveEntry(t1 + 60_000L, "me", "ko_to_target", "nl", "약국이 어디예요?", "Waar is de apotheek?", "바르 이스 더 아포테익", "gemini")
        )
        val json = ConversationArchivePolicy.encodeDay(entries)
        val back = ConversationArchivePolicy.decodeDay(json)
        assertEquals(2, back.size)
        assertEquals("약국이 어디예요?", back[1].source)
        assertEquals("2026-12-20", ConversationArchivePolicy.dayKey(t1, tz))
        assertEquals(1, ConversationArchivePolicy.search(back, query = "apotheek").size)
        assertEquals(1, ConversationArchivePolicy.search(back, query = "약국").size)
        assertEquals(1, ConversationArchivePolicy.search(back, lang = "nl").size)
        assertEquals(2, ConversationArchivePolicy.search(back, dateKey = "2026-12-20").size)
        assertEquals(0, ConversationArchivePolicy.search(back, dateKey = "2026-11").size)
        assertEquals(2, ConversationArchivePolicy.search(back, dateKey = "2026-12").size)
        // 보존 기간
        assertTrue(ConversationArchivePolicy.isExpired("2026-06-01", "2026-12-20", 90))
        assertFalse(ConversationArchivePolicy.isExpired("2026-10-01", "2026-12-20", 90))
        assertFalse("무제한", ConversationArchivePolicy.isExpired("2020-01-01", "2026-12-20", 0))
        assertEquals(listOf("2026-06-01"), ConversationArchivePolicy.expiredDays(listOf("2026-06-01", "2026-12-01"), "2026-12-20", 90))
        // 내보내기 — epoch ms → 상대시간
        val csv = ConversationArchivePolicy.export(back, SessionLogExporter.CSV_EXT)
        assertTrue(csv.contains("00:00:00,000"))
        assertEquals(90, ConversationArchivePolicy.normalizeRetention(999))
        assertEquals("6개월(180일)", ConversationArchivePolicy.retentionLabel(180))
    }

    // ── 9. EMERGENCY-CARD-01 ──────────────────────────────────────────

    @Test fun `EMERGENCY-CARD - 국가별 응급번호 · 원탭 다이얼 URI · 의료 카드 왕복 · 현지어 응급 키워드`() {
        assertEquals("1669", EmergencyCardPolicy.forLang("th").ambulance)
        assertEquals("191", EmergencyCardPolicy.forLang("th").police)
        assertEquals("CN", EmergencyCardPolicy.forLang("zh").code)
        assertEquals("JP", EmergencyCardPolicy.forLang("ja").code)
        assertEquals("VN", EmergencyCardPolicy.forLang("vi").code)
        assertEquals("MY", EmergencyCardPolicy.forLang("ms").code)
        assertEquals("FR", EmergencyCardPolicy.forLang("fr").code)
        assertEquals("GB", EmergencyCardPolicy.forLang("en-GB").code)
        assertEquals("NL", EmergencyCardPolicy.forLang("nl").code)
        assertEquals("US", EmergencyCardPolicy.forLang("en").code)
        // v1.7.2-EMERGENCY-COUNTRIES-GLOBAL-01: 아랍어(ar)는 사우디 고정 해제 — 국가 선택 필수(기본은 국제 112 안내)
        assertEquals("INTL", EmergencyCardPolicy.forLang("ar").code)
        assertEquals("EG", EmergencyCardPolicy.forLang("ar-EG").code)
        assertEquals("BE", EmergencyCardPolicy.forLang("fr-BE").code)
        assertEquals("GB", EmergencyCardPolicy.forLang("en-GB").code)
        assertEquals("US", EmergencyCardPolicy.forLang("en").code)
        assertEquals("SA", EmergencyCardPolicy.forCountry("SA")?.code)
        val kr = EmergencyCardPolicy.forLang("ko")
        assertEquals("112", kr.police)
        assertEquals("119", kr.ambulance)
        assertTrue(kr.dials().any { it.second == "1339" })
        assertTrue(EmergencyCardPolicy.forLang("th").dials().any { it.second == "1669" })
        assertEquals("tel:119", EmergencyCardPolicy.dialUri("119"))
        assertTrue(EmergencyCardPolicy.formatNumbers(kr).contains("112"))
        val card = MedicalCard("A+", "페니실린", "혈압약", "천식", "삼성화재 1234", "010-0000-0000")
        val back = EmergencyCardPolicy.decodeMedical(EmergencyCardPolicy.encodeMedical(card))
        assertEquals(card, back)
        // v1.7.2-MEDICAL-CARD-BILINGUAL-01: 의료 카드 라벨 한+영(＋현지어) 병기
        assertTrue(EmergencyCardPolicy.medicalCardText(card).contains("알레르기 / Allergies: 페니실린"))
        assertTrue(EmergencyCardPolicy.medicalCardText(card, "ja").contains("血液型"))
        assertTrue(EmergencyCardPolicy.medicalCardText(card, "ar").contains("فصيلة الدم"))
        assertTrue(MedicalCard().isEmpty)
        assertTrue(EmergencyCardPolicy.decodeMedical("oops").isEmpty)
        // 현지어 응급 키워드 확장
        for (s in listOf("โรงพยาบาล", "ช่วยด้วย", "bệnh viện", "cấp cứu", "病院", "助けて", "医院", "救护车", "hôpital", "secours",
            "hospital", "ambulancia", "ziekenhuis", "kecemasan", "ambulans", "مستشفى", "ساعدني", "больница", "अस्पताल")) {
            assertTrue("현지 응급 키워드: $s", HangulPronunciation.isEmergency(s))
        }
        assertFalse(HangulPronunciation.isEmergency("Nice to meet you"))
    }

    // ── 10. BRIGHT-OUTDOOR-01 · QUIET-MODE-01 ─────────────────────────

    @Test fun `BRIGHT-OUTDOOR - 밝기 1_0 · 슬립 30초 별도 프리셋 · eco 0_5 기본 유지`() {
        assertEquals(1.0f, EcoModePolicy.BRIGHTNESS_OUTDOOR, 0.0001f)
        assertEquals(0.5f, EcoModePolicy.BRIGHTNESS_ECO, 0.0001f)
        assertEquals(30_000L, EcoModePolicy.SLEEP_AFTER_OUTDOOR_MS)
        assertEquals(9_000L, EcoModePolicy.SLEEP_AFTER_MS)
        assertEquals(1.0f, EcoModePolicy.screenBrightness(ecoOn = true, sleeping = false, lowBattery = false, outdoor = true), 0.0001f)
        assertEquals(0.02f, EcoModePolicy.screenBrightness(ecoOn = true, sleeping = true, lowBattery = false, outdoor = true), 0.0001f)
        assertEquals(0.2f, EcoModePolicy.screenBrightness(ecoOn = true, sleeping = false, lowBattery = true, outdoor = true), 0.0001f)
        assertEquals(0.5f, EcoModePolicy.screenBrightness(ecoOn = true, sleeping = false, lowBattery = false, outdoor = false), 0.0001f)
        assertTrue(EcoModePolicy.canSleep(true, 30_000L, false, false, false, false, false, outdoor = true))
        assertFalse(EcoModePolicy.canSleep(true, 29_999L, false, false, false, false, false, outdoor = true))
        assertTrue(EcoModePolicy.canSleep(false, 40_000L, false, false, false, false, false, outdoor = true))
        assertFalse("기본 eco 는 9초 미만 슬립 금지", EcoModePolicy.canSleep(true, 8_999L, false, false, false, false, false))
        assertTrue(EcoModePolicy.OUTDOOR_NAME.contains("야외"))
        assertEquals(9_000L, EcoModePolicy.sleepAfterMs(false))
        assertEquals(30_000L, EcoModePolicy.sleepAfterMs(true))
    }

    @Test fun `QUIET-MODE - 원탭 ON 이면 TTS OFF·이어폰 전용·eco ON · 끄면 이전 설정 복원`() {
        val on = QuietModePolicy.applyOn()
        assertTrue(on.quietOn && !on.ttsOn && on.earbudOnly && on.ecoOn && on.silentNotifications)
        val off = QuietModePolicy.applyOff(prevTtsOn = true, prevEarbudOnly = false, prevEcoOn = true)
        assertTrue(!off.quietOn && off.ttsOn && !off.earbudOnly && off.ecoOn)
        assertTrue(QuietModePolicy.DESCRIPTION.contains("TTS OFF") && QuietModePolicy.DESCRIPTION.contains("슬립 9초"))
        assertTrue(QuietModePolicy.ON_NOTICE.contains("조용한 곳"))
    }

    // ── 11. THAI-WRAP-01 ──────────────────────────────────────────────

    @Test fun `THAI-WRAP - 공백 없는 태국어 단어 경계 줄바꿈 · 금칙 확장 · charWeight 보정`() {
        val th = "열이 나고 기침이 심하면 가까운 병원에 가세요".replace("열이 나고 기침이 심하면 가까운 병원에 가세요",
            "มีไข้และไอมากให้ไปโรงพยาบาลใกล้เคียงและควรดื่มน้ำมากๆด้วยนะครับ")
        assertTrue(TextCut.isSpacelessText(th))
        val seg = TextCut.segmentSpaceless(th, "th")
        assertTrue("단어 분절 ${seg.size}개", seg.size >= 3)
        assertEquals(th, seg.joinToString(""))
        val w = TextCut.wrap(th, 448f, 30f, 3)
        assertTrue(w.lines.size >= 2)
        for (line in w.lines) assertTrue("줄 폭 초과: $line", TextMetrics.widthPx(line, 30f) <= 448f + 6f)
        assertFalse("줄 첫머리에 ๆ 금칙", w.lines.any { it.isNotEmpty() && it.first() == 'ๆ' })
        // 금칙 확장 — 다다·»·태국 문장부호
        val hi = "यह वाक्य है। दूसरा वाक्य «उद्धरण» है।"
        val wh = TextCut.wrap(hi, 200f, 24f, 10)
        assertFalse(wh.lines.any { it.isNotEmpty() && it.first() == '।' })
        // charWeight — 태국어 결합부호가 0 이 아니고 기본 글자보다 작다
        val tone = '\u0E48' // MAI EK (Mn)
        assertTrue(TextMetrics.charWeight(tone) > 0f && TextMetrics.charWeight(tone) < TextMetrics.charWeight('ก'))
        assertEquals(0f, TextMetrics.charWeight('\u0301')) // 라틴 결합 악센트는 0 유지
        // RTL 단어 keep-together — 아랍어 낱말이 두 줄로 쪼개지지 않는다
        val ar = "أين توجد أقرب صيدلية مفتوحة الآن؟"
        assertTrue(TextCut.wrap(ar, 448f, 24f, 5).splitTokens.isEmpty())
    }

    // ── 12. RTL-01 ────────────────────────────────────────────────────

    @Test fun `RTL - 아랍어 지원 · 문단 방향·정렬 · 격리문자 · 금액·숫자 보존`() {
        assertTrue(LangRegistry.isRtl("ar"))
        assertTrue(RtlPolicy.isRtlLang("ar"))
        assertFalse(RtlPolicy.isRtlLang("en"))
        assertNotNull(RtlPolicy.meta("he"))
        assertNotNull(RtlPolicy.meta("fa"))
        assertTrue(RtlPolicy.containsRtl("مستشفى"))
        assertTrue(RtlPolicy.paragraphIsRtl("أين الصيدلية؟", "ar"))
        assertFalse(RtlPolicy.paragraphIsRtl("Where is it?", "en"))
        assertTrue(RtlPolicy.alignRight("أين توجد أقرب صيدلية", null))
        assertFalse(RtlPolicy.alignRight("가장 가까운 약국", null))
        assertTrue(RtlPolicy.alignRight("안녕", "ar"))
        assertEquals("rtl", RtlPolicy.directionLabel("مستشفى", "ar"))
        assertEquals("ltr", RtlPolicy.directionLabel("병원", "ko"))
        val iso = RtlPolicy.isolate("أحتاج 10 حبات")
        assertTrue(iso.startsWith(RtlPolicy.RLI) && iso.endsWith(RtlPolicy.PDI))
        assertEquals("أحتاج 10 حبات", RtlPolicy.preserveDigits("أحتاج 10 حبات"))
    }

    // ── 13. KEYINFO-INTL-01 ───────────────────────────────────────────

    @Test fun `KEYINFO-INTL - R총 오독 제거 · 공백 천단위 · dd_mm_yyyy · 각국 통화·단위`() {
        assertEquals(listOf("R\$ 50"), KeyInfoExtractor.extract("Custa R\$ 50, por favor").items)
        assertFalse("달러 오독 금지", KeyInfoExtractor.extract("Custa R\$ 50").items.any { it == "\$ 50" || it == "\$50" })
        val fr = KeyInfoExtractor.extract("Le prix est 1 234,56 €").items
        assertTrue("프랑스 공백 천단위: $fr", fr.any { it.contains("1 234,56") && it.contains("€") })
        assertFalse("234,56 € 오독 금지", fr.any { it == "€234,56" })
        assertEquals(listOf("€12,50"), KeyInfoExtractor.extract("Das kostet 12,50 €").items)
        assertEquals(listOf("€1.234,56"), KeyInfoExtractor.extract("Der Preis ist €1.234,56").items)
        // 날짜 dd/mm/yyyy · dd.mm.yyyy
        assertEquals(listOf("12/03/2027"), KeyInfoExtractor.extract("Rendez-vous le 12/03/2027").items)
        assertEquals(listOf("05.06.2027"), KeyInfoExtractor.extract("Vertrag bis 05.06.2027").items)
        assertEquals(listOf("2027-02-28"), KeyInfoExtractor.extract("만료일 2027-02-28").items)
        // 각국 통화 기호·코드
        assertTrue(KeyInfoExtractor.extract("Fiyat 250 ₺").items.any { it.contains("₺") && it.contains("250") })
        assertTrue(KeyInfoExtractor.extract("Цена 1 500 ₽").items.any { it.contains("₽") })
        assertTrue(KeyInfoExtractor.extract("Koszt 120 zł").items.any { it.contains("zł") })
        assertTrue(KeyInfoExtractor.extract("Pris 99 kr").items.any { it.contains("kr") })
        assertTrue(KeyInfoExtractor.extract("₱150").items.any { it.contains("₱") })
        for (code in listOf("INR", "RUB", "TRY", "PLN", "SEK", "BRL", "MXN", "AED", "SAR")) {
            assertTrue("ISO $code", KeyInfoExtractor.extract("Total is $code 120").items.any { it.contains(code) })
        }
        // 태국 숫자·현지 단위
        assertTrue(KeyInfoExtractor.extract("รอ ๓๐ น.").items.any { it.contains("30") || it.contains("น.") })
        assertTrue(KeyInfoExtractor.extract("2 giờ nữa").items.any { it.contains("giờ") })
        assertTrue(KeyInfoExtractor.extract("dans 3 mois").items.any { it.contains("mois") })
        // 기존 계약 유지
        assertEquals(listOf("65,000원"), KeyInfoExtractor.extract("It's 65,000 won, please").items)
        assertEquals(listOf("Rp 150.000"), KeyInfoExtractor.extract("It costs Rp 150.000").items)
        assertEquals(listOf("50.000₫"), KeyInfoExtractor.extract("Giá là 50.000₫").items)
    }

    // ── 14. RESET-LOCAL-01 ────────────────────────────────────────────

    @Test fun `RESET-LOCAL - 무료 한도 초기화 시각을 기기 시간대로 표시`() {
        val kst = Calendar.getInstance(TimeZone.getTimeZone("Asia/Seoul")).apply { set(2026, 11, 21, 12, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val noteKst = UsageMeter.resetNote(kst, TimeZone.getTimeZone("Asia/Seoul"))
        assertTrue(noteKst.contains("오후 4") || noteKst.contains("오후 5"))
        assertTrue(noteKst.contains("이 기기 시간"))
        val noteUtc = UsageMeter.resetNote(kst, TimeZone.getTimeZone("UTC"))
        assertTrue(noteUtc.contains("오전 7") || noteUtc.contains("오전 8"))
        val noteNy = UsageMeter.resetNote(kst, TimeZone.getTimeZone("America/New_York"))
        assertTrue(noteNy.contains("오전"))
        assertTrue(noteNy != noteKst)
        assertEquals("무료 사용은 오후 4~5시에 다시 채워져요.", UsageMeter.resetNote())
    }

    // ── 15. REPLY-WRAP-01 / HUD 원문 120자 ─────────────────────────────

    @Test fun `REPLY-WRAP - 긴 추천답변 2줄 허용 + 원문 잘림 120자 + 겹침 0px`() {
        val longReply = ReplyOption(
            "Kunt u mij alstublieft vertellen waar het dichtstbijzijnde ziekenhuis is?",
            "퀸트 위 메이 알스트뷔블리프트 버텔런 와어 헛 딕스트바이언더 지켄하위스 이스?",
            "가장 가까운 병원이 어디인지 말씀해 주시겠어요?"
        )
        val sub = SubtitleMessage(
            main = "네, 알겠습니다. 잠시만 기다려 주세요.",
            original = "Could you show me your passport?",
            badge = "[EN → KO] 상대 말", strip = "Gate 12 · 14:30", turn = "other", langName = "영어"
        )
        val replies = listOf(
            longReply,
            ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다")
        )
        val frame = HudLayoutEngine.build(
            subtitle = sub, status = StatusMessage(connected = true, batteryPercent = 80),
            connected = true, batteryPercent = 80, replies = replies
        )
        assertClean(frame, "reply wrap")
        assertTrue("2줄로 나뉜 긴 답변", frame.texts.any { it.text.contains("ziekenhuis") })
        // 120자 원문이 90자 제한 없이 들어온다(HUD 는 2줄까지)
        val sub120 = sub.copy(original = "a".repeat(115) + "END")
        assertClean(HudLayoutEngine.build(subtitle = sub120, status = StatusMessage(connected = true), connected = true), "orig120")
    }

    // ── 16. AVATAR-BUBBLE-01 ──────────────────────────────────────────

    @Test fun `AVATAR-BUBBLE - 상대(오른쪽)·나(왼쪽) 말풍선 480x640 · 320x480 겹침 0px`() {
        val partnerSubs = listOf(
            SubtitleMessage(mode = HudMode.OTHER_KO, main = "여권을 보여 주시겠어요?", original = "Could you show me your passport?", badge = "[EN → KO] 상대 말", turn = "other", langName = "영어", state = "이제 내 차례예요"),
            SubtitleMessage(mode = HudMode.OTHER_KO, main = "가장 가까운 열린 약국이 어디예요? 지금 문 여나요?", original = "أين توجد أقرب صيدلية مفتوحة الآن؟", badge = "[AR → KO] 상대 말 · 자동 감지 아랍어", turn = "other", langName = "아랍어"),
            SubtitleMessage(mode = HudMode.OTHER_KO, main = "네, 예약하셨나요? 창가 자리로 부탁드려요", original = "Do you have a reservation? Please sit by the window.", badge = "[EN → KO] 상대 말", turn = "other", langName = "영어")
        )
        val mineSubs = listOf(
            SubtitleMessage(mode = HudMode.MY_PRON, main = "아이 로스트 마이 패스포트. 캔 유 헬프 미?", original = "I lost my passport. Can you help me?", pronunciation = "아이 로스트 마이 패스포트. 캔 유 헬프 미?", koSource = "여권을 잃어버렸어요. 도와주실 수 있나요?", badge = "[KO → EN] 내 말 · 한글 발음", turn = "me", langName = "영어", state = "읽는 중 · 마이크 꺼짐 — 1탭으로 계속"),
            SubtitleMessage(mode = HudMode.MY_PRON, main = "아흐타주 일라 다와안 릿-주캄. 와 우리두 10 하바트", original = "أحتاج إلى دواء للزكام وأريد 10 حبات", pronunciation = "아흐타주 일라 다와안 릿-주캄. 와 우리두 10 하바트", koSource = "저는 감기약이 필요해요. 10알 주세요.", badge = "[KO → AR] 내 말 · 한글 발음", turn = "me", langName = "아랍어"),
            SubtitleMessage(mode = HudMode.MY_PRON, main = "퀸트 위 헛 콘트락트 노흐 에인스 라턴 지엔?", original = "Kunt u het contract nog eens laten zien?", pronunciation = "", koSource = "계약서를 다시 한 번 보여 주세요.", badge = "[KO → NL] 내 말 · 한글 발음", turn = "me", langName = "네덜란드어"),
            SubtitleMessage(mode = HudMode.MY_PRON, main = "미 야 깨-뽁 마이 크랍", original = "มียาแก้ปวดไหมครับ", pronunciation = "미 야 깨-뽁 마이 크랍", koSource = "진통제 있나요?", badge = "[KO → TH] 내 말 · 한글 발음", turn = "me", langName = "태국어")
        )
        val replyOpts = listOf(
            ReplyOption("Yes, here it is.", "예스, 히어 잇 이즈", "네, 여기 있어요"),
            ReplyOption("No, I don't have it.", "노, 아이 돈트 해브 잇", "아니요, 없어요")
        )
        var checked = 0
        for (sub in partnerSubs + mineSubs) {
            for (eco in listOf(false, true)) for (night in listOf(false, true)) for (bat in listOf(-1, 12, 80)) {
                for (withReplies in listOf(false, true)) {
                    if (withReplies && sub.mode == HudMode.MY_PRON) continue
                    val frame = HudLayoutEngine.build(
                        subtitle = sub,
                        status = StatusMessage(connected = true, batteryPercent = bat, micOn = false, turn = sub.turn, bubble = true),
                        connected = true, batteryPercent = bat,
                        replies = if (withReplies) replyOpts else emptyList(),
                        nightMode = night, ecoMode = eco, avatarBubble = true
                    )
                    assertClean(frame, "bubble ${sub.langName} eco=$eco night=$night bat=$bat replies=$withReplies")
                    assertEquals("아바타 1개", 1, frame.avatars.size)
                    assertEquals("말풍선 1개", 1, frame.bubbles.size)
                    val av = frame.avatars[0]
                    val bub = frame.bubbles[0]
                    if (sub.mode == HudMode.MY_PRON) {
                        assertEquals("left", av.side)
                        assertEquals("left", bub.tailSide)
                        assertTrue("나 라벨", frame.texts.any { it.text == "나 · 실시간" })
                        assertTrue("한글 발음 줄", sub.pronunciation.isBlank() || frame.texts.any { it.text.length >= 4 && sub.pronunciation.contains(it.text) })
                        assertTrue("한국어 원문 작게 [${sub.koSource}] texts=" + frame.texts.map { it.text }, frame.texts.any { it.text.length >= 4 && sub.koSource.contains(it.text) })
                        assertTrue("v1.6: 한국어 원문 ①태그", frame.texts.any { it.text == "내 말 · KO" })
                    } else {
                        assertEquals("right", av.side)
                        assertEquals("right", bub.tailSide)
                        assertTrue("듣는 중 라벨", frame.texts.any { it.text == "듣는 중" })
                        assertTrue("상대방 라벨", frame.texts.any { it.text.startsWith("상대방 ·") })
                    }
                    // 320×480 비례 변환도 겹침 0
                    val small = HudLayoutEngine.scaleFrame(frame, 320, 480)
                    assertClean(small, "scaled320x480 ${sub.langName} eco=$eco replies=$withReplies")
                    assertEquals(320, small.width)
                    assertEquals(480, small.height)
                    checked++
                }
            }
        }
        assertTrue("조합 $checked", checked >= 40)
        // 말풍선 렌더러는 옵션 OFF(기본)에서 기존 레이아웃 그대로
        val plain = HudLayoutEngine.build(subtitle = partnerSubs[0], status = StatusMessage(connected = true), connected = true)
        assertTrue(plain.avatars.isEmpty() && plain.bubbles.isEmpty())
        assertFalse(plain.texts.any { it.text == "듣는 중" })
        // badgeIso
        assertEquals("EN", HudLayoutEngine.badgeIso("[EN → KO] 상대 말"))
        assertEquals("JA", HudLayoutEngine.badgeIso("[KO → JA] 내 말 · 한글 발음"))
    }

    // ── 17. HUD-GLYPH-QA-01 ───────────────────────────────────────────

    @Test fun `HUD-GLYPH-QA - 위험 글리프 탐지 · ASCII 대체 · 폭 여유 검사 · QA 체크리스트`() {
        assertTrue(HudGlyphPolicy.riskyGlyphs("🎤 안경").contains("🎤"))
        assertTrue(HudGlyphPolicy.riskyGlyphs("⚠ 저전력").contains("⚠"))
        assertTrue(HudGlyphPolicy.riskyGlyphs("가나다 🔒").contains("🔒"))
        assertFalse(HudGlyphPolicy.riskyGlyphs("여권을 보여 주시겠어요?").isNotEmpty())
        assertEquals("MIC 안경", HudGlyphPolicy.sanitizeForHud("🎤 안경"))
        assertEquals("! 저전력", HudGlyphPolicy.sanitizeForHud("⚠ 저전력"))
        assertTrue(HudGlyphPolicy.needsQaGlyph('▲'.code))
        assertTrue(HudGlyphPolicy.needsQaGlyph('ก'.code))
        assertTrue(HudGlyphPolicy.widthFits("가나다라", 30f, 200f))
        assertFalse(HudGlyphPolicy.widthFits("가".repeat(20), 30f, 200f))
        assertTrue(HudGlyphPolicy.auditLine("가".repeat(20), 30f, 200f).isNotEmpty())
        assertTrue(HudGlyphPolicy.QA_CHECKLIST.size >= 8)
        assertTrue(HudGlyphPolicy.QA_CHECKLIST.any { it.contains("태국어") } && HudGlyphPolicy.QA_CHECKLIST.any { it.contains("아랍어") })
        // v1.7.2-HUD-GLYPH-FONT-POLISH-01: 상태줄 이모지는 sanitizeForHud 로 ASCII 대체되어 위험 글리프가 없다
        val line = HudLayoutEngine.bottomStatusLine(StatusMessage(micOn = true, locked = true), connected = true, micLabel = "안경")
        assertFalse("상태줄에 위험 글리프 없음", HudGlyphPolicy.riskyGlyphs(line).isNotEmpty())
        assertTrue(line.contains("MIC 안경"))
        assertTrue(line.contains("LOCK 잠금"))
    }

    // ── 18. PROFILE-PACK-01 · TRIP-WIPE-01 · WORLD 프리셋 ───────────────

    @Test fun `PROFILE-PACK - 여러 연락처·기관 저장 · 활성 문맥 · 장기체류 프리셋`() {
        var list = emptyList<ProfileEntry>()
        list = ProfilePackPolicy.add(list, ProfileEntry(label = "집주인", name = "Jan de Vries", address = "Prinsengracht 12", note = "월세 15일"), 1L)
        list = ProfilePackPolicy.add(list, ProfileEntry(label = "은행", name = "ING", address = "Damrak 1", note = "계좌 1234"), 2L)
        assertEquals(2, list.size)
        val json = ProfilePackPolicy.encode(list)
        val back = ProfilePackPolicy.decode(json)
        assertEquals(2, back.size)
        assertEquals("집주인", back[0].label)
        val ctx = ProfilePackPolicy.contextLine(back[0])
        assertTrue(ctx.contains("Jan de Vries") && ctx.contains("Prinsengracht"))
        assertTrue(ProfilePackPolicy.maskNames(back).contains("Jan de Vries"))
        list = ProfilePackPolicy.remove(list, back[0].id)
        assertEquals(1, list.size)
        assertTrue(ProfilePackPolicy.summary(list).contains("1건"))
        // 12건 상한
        var many = emptyList<ProfileEntry>()
        for (i in 1..20) many = ProfilePackPolicy.add(many, ProfileEntry(name = "n$i"), i.toLong())
        assertEquals(ProfilePackPolicy.MAX_ENTRIES, many.size)
        // 장기체류 프리셋
        assertTrue(PrepNotes.WORLD_PRESETS.size >= 6)
        val labels = PrepNotes.WORLD_PRESETS.map { it.label }
        for (need in listOf("비자", "은행", "임대", "약국", "관공서", "공과금")) assertTrue("프리셋 $need", labels.any { it.contains(need) })
        assertEquals(PrepNotes.PRESETS.size + PrepNotes.WORLD_PRESETS.size, PrepNotes.presetsFor("nl").size)
    }

    @Test fun `TRIP-WIPE - 일괄 비우기 항목 · 보존 자동 정리`() {
        assertTrue(TripWipePolicy.WIPE_ITEMS.size >= 10)
        for (need in listOf("대화 기록함", "자주 쓰는 문장", "복구 문장 캐시", "준비 메모", "오프라인 필수 문장 팩", "의료 카드")) {
            assertTrue("항목 $need", TripWipePolicy.WIPE_ITEMS.any { it.contains(need) })
        }
        assertTrue(TripWipePolicy.CONFIRM_BODY.contains("되돌릴 수 없어요"))
        assertTrue(TripWipePolicy.BUTTON_TEXT.contains("일괄 비우기"))
        assertTrue(TripWipePolicy.shouldAutoCleanup("2026-01-01", "2026-12-25", 90))
        assertFalse(TripWipePolicy.shouldAutoCleanup("2026-12-01", "2026-12-25", 90))
    }

    // ── 19. 프로토콜 v1.5 ─────────────────────────────────────────────

    @Test fun `프로토콜 v1_5 - 말풍선 필드(langName·koSource) · 야외·버블·조용한 곳 왕복 · 구버전 호환`() {
        val sub = SubtitleMessage(
            mode = HudMode.MY_PRON, main = "아이 로스트 마이 패스포트", original = "I lost my passport.",
            koSource = "여권을 잃어버렸어요", badge = "[KO → EN] 내 말 · 한글 발음", turn = "me", langName = "영어"
        )
        val enc = TranslatorCodec.encodeSubtitle(sub)
        assertTrue(enc.contains("\"lang\""))
        val dec = TranslatorCodec.decodeSubtitle(enc)!!
        assertEquals("영어", dec.langName)
        assertEquals("여권을 잃어버렸어요", dec.koSource)
        val old = "{\"t\":\"subtitle\",\"id\":\"x\",\"mode\":\"pron\",\"main\":\"안녕\",\"turn\":\"me\",\"sentAt\":1}"
        assertEquals("", TranslatorCodec.decodeSubtitle(old)!!.langName)
        assertEquals("", TranslatorCodec.decodeSubtitle(old)!!.koSource)

        val st = StatusMessage(text = "", connected = true, outdoor = true, bubble = true, quiet = true)
        val d1 = TranslatorCodec.decodeStatus(TranslatorCodec.encodeStatus(st))!!
        assertTrue(d1.outdoor && d1.bubble && d1.quiet)
        val oldSt = "{\"t\":\"status\",\"text\":\"\",\"conn\":true,\"turn\":\"other\"}"
        val dOld = TranslatorCodec.decodeStatus(oldSt)!!
        assertFalse(dOld.outdoor)
        assertTrue("구버전은 말풍선 기본 ON", dOld.bubble)
        assertFalse(dOld.quiet)
        val off = TranslatorCodec.decodeStatus(TranslatorCodec.encodeStatus(StatusMessage(bubble = false)))!!
        assertFalse(off.bubble)
    }

    // ── 20. LOCALE-ROOT-01 ────────────────────────────────────────────

    @Test fun `LOCALE-ROOT - 소스에 로캘 없는 uppercase_lowercase 호출 0건`() {
        val dirs = listOf(
            File("src/main/java/com/balni/translator/shared"),
            File("../shared/src/main/java/com/balni/translator/shared")
        )
        val root = dirs.first { it.exists() }
        val bare = Regex("\\.(uppercase|lowercase)\\(\\s*\\)")
        val hits = ArrayList<String>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                if (bare.containsMatchIn(line) && !line.trimStart().startsWith("//") && !line.trimStart().startsWith("*")) {
                    hits.add("${f.name}:${i + 1}: ${line.trim()}")
                }
            }
        }
        assertTrue("로캘 없는 대소문자 변환 ${hits.size}건: $hits", hits.isEmpty())
        // 터키 로캘에서도 안전
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals("hi", AutoLangDetect.normalizeDetected("HI"))
            assertEquals("intimate", com.balni.translator.shared.engine.TonePolicy.normalize("INTIMATE"))
            assertEquals("en", LangRegistry.normalize("EN"))
            assertEquals("EN", HudLayoutEngine.badgeIso("[EN → KO] 상대 말"))
            assertEquals("en-US", TtsVoice.localeTag("en"))
        } finally {
            Locale.setDefault(prev)
        }
    }
}
