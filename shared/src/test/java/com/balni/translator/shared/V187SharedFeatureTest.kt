package com.balni.translator.shared

import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.text.TextMetrics
import com.balni.translator.shared.v18.LiveProtocol
import com.balni.translator.shared.v186.LiveSpeechRatePolicy
import com.balni.translator.shared.v187.HudDiagV187
import com.balni.translator.shared.v187.LiveAutoLangV187
import com.balni.translator.shared.v187.LiveFastChunkV187
import com.balni.translator.shared.v187.LiveInterpreterToneV187
import com.balni.translator.shared.v187.LiveOutputBufferV187
import com.balni.translator.shared.v187.LiveSubtitleThrottleV187
import com.balni.translator.shared.v187.PronHangulV187
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.8.7 (`versionCode 20`) 공용 정책 —
 *  ① Live 자동 언어 감지(de/es/en/it/ja … · ko 오갱신 방지 · 경량 보강 판별)
 *  ② 전 언어 순수 한글 발음 필터(한자·가나·라틴 0자) + 1줄 자동 축소 · 어절 기준 균형 2줄
 *  ③ 배속 1.0~1.65(기본 1.35) · 50ms 청크 기본 ON · 스로틀 16ms · 재생 버퍼 ~42ms · 즉각 동시통역 지시문
 *  ④ 안경 진단 모드(끄기/진단 줄/검정 비트맵/밝은 패턴) + 상태 메시지 diag 키
 */
class V187SharedFeatureTest {

    // ── ① Live 자동 언어 감지 ─────────────────────────────────────

    @Test fun `v1_8_7 ① LiveAutoLangV187 - 독일어·스페인어·영어·이탈리아어·일본어 즉시 판별`() {
        assertEquals("de", LiveAutoLangV187.detect("Guten Tag, ich möchte bitte einen Tisch reservieren").code)
        assertEquals("de", LiveAutoLangV187.detect("Danke schön").code)
        assertEquals("de", LiveAutoLangV187.detect("Ich verstehe nicht").code)
        assertEquals("es", LiveAutoLangV187.detect("Hola, buenos días, quiero una mesa por favor").code)
        assertEquals("es", LiveAutoLangV187.detect("¿Cuánto cuesta el billete?").code)
        assertEquals("en", LiveAutoLangV187.detect("Hello, I have a reservation for two people please").code)
        assertEquals("en", LiveAutoLangV187.detect("Where is the nearest subway station?").code)
        assertEquals("it", LiveAutoLangV187.detect("Buongiorno, vorrei un tavolo per favore").code)
        assertEquals("it", LiveAutoLangV187.detect("Quanto costa questo?").code)
        assertEquals("ja", LiveAutoLangV187.detect("ありがとうございます").code)
        assertEquals("ja", LiveAutoLangV187.detect("予約しました。窓側の席でお願いします").code)
        assertEquals("zh", LiveAutoLangV187.detect("你好，我想预订一张桌子").code)
        assertEquals("ru", LiveAutoLangV187.detect("Здравствуйте, где находится метро?").code)
        assertEquals("th", LiveAutoLangV187.detect("สวัสดีครับ ขอบคุณมาก").code)
        assertEquals("vi", LiveAutoLangV187.detect("Xin chào, tôi muốn một bàn").code)
    }

    @Test fun `v1_8_7 ① LiveAutoLangV187 - 한국어(한글) 오갱신 방지 · 빈 값·잡음 · 적용 규칙`() {
        assertEquals("ko", LiveAutoLangV187.detect("안녕하세요, 예약했습니다").code)
        assertFalse("ko 는 적용하지 않는다", LiveAutoLangV187.detect("안녕하세요").applicable)
        assertEquals("ko", LiveAutoLangV187.detect("Hello 안녕하세요").code)
        assertFalse("한국어 섞이면 외국어로 덮지 않는다", LiveAutoLangV187.detect("Hello 안녕하세요").applicable)
        assertEquals("", LiveAutoLangV187.detect("").code)
        assertEquals("", LiveAutoLangV187.detect("   ").code)
        assertEquals("", LiveAutoLangV187.detect("12345 ?!").code)
        // 모호한 짧은 라틴 조각은 단정하지 않고 needsRefine 을 요청(또는 빈 코드)
        val amb = LiveAutoLangV187.detect("la")
        assertFalse("근거 부족 — 적용하지 않는다", amb.applicable)
        // 적용 규칙
        assertEquals("de", LiveAutoLangV187.apply("ja", LiveAutoLangV187.Detection("de", 6, 3, false)))
        assertEquals("ja", LiveAutoLangV187.apply("ja", LiveAutoLangV187.Detection("ko", 100, 100, false)))
        assertEquals("ja", LiveAutoLangV187.apply("ja", LiveAutoLangV187.Detection("", 0, 0, true)))
        // 경량 보강 판별 요청 → 응답 코드 파싱
        val req = LiveAutoLangV187.buildRefineRequestJson("Hallo Welt")
        assertTrue(req.contains("\"contents\""))
        assertTrue(req.contains("ISO 639-1"))
        val resp = """{"candidates":[{"content":{"parts":[{"text":"de"}]}}]}"""
        assertEquals("de", LiveAutoLangV187.parseRefineCode(resp))
        assertEquals("ko", LiveAutoLangV187.parseRefineCode("""{"candidates":[{"content":{"parts":[{"text":"ko\n"}]}}]}"""))
        assertEquals("", LiveAutoLangV187.parseRefineCode("""{"candidates":[]}"""))
        assertEquals("", LiveAutoLangV187.parseRefineCode("not json"))
        assertTrue(LiveAutoLangV187.displayName("de").contains("독일"))
    }

    // ── ② 순수 한글 발음 + 1줄_균형 2줄 ────────────────────────────

    @Test fun `v1_8_7 ② PronHangulV187 - 전 언어 발음 줄 한자·가나·라틴 잔류 0자`() {
        // 일본어 가나 즉시 변환(한자 없음)
        assertEquals("아리가토우고자이마스", PronHangulV187.instantReading("ありがとうございます", "ja"))
        // 한자 포함 일본어는 보강 전까지 즉시 독음 금지(부분 독음이 새지 않는다)
        assertEquals("", PronHangulV187.instantReading("予約しました", "ja"))
        assertTrue(PronHangulV187.needsHint("予約しました", "ja"))
        assertFalse(PronHangulV187.needsHint("ありがとう", "ja"))
        // 모든 비한국어 언어는 보강 필요
        assertTrue(PronHangulV187.needsHint("Hello", "en"))
        assertTrue(PronHangulV187.needsHint("Guten Tag", "de"))
        assertTrue(PronHangulV187.needsHint("Hola", "es"))
        assertTrue(PronHangulV187.needsHint("Buongiorno", "it"))
        assertTrue(PronHangulV187.needsHint("你好", "zh"))
        assertFalse(PronHangulV187.needsHint("안녕하세요", "ko"))
        // 필터 — 한자·가나·라틴·숫자 제거, 한글·공백·문장부호만
        assertEquals("헬로 굿 모닝", PronHangulV187.pureHangul("헬로 굿 모닝 (Hello 123)"))
        assertEquals("니하오", PronHangulV187.pureHangul("你好 니하오 你好"))
        assertEquals("구텐 탁", PronHangulV187.pureHangul("Guten Tag 구텐 탁"))
        assertEquals("예약", PronHangulV187.pureHangul("予約 예약 予約"))
        assertEquals("", PronHangulV187.pureHangul("予約しました"))
        assertEquals("", PronHangulV187.pureHangul("Hello world"))
        assertEquals("", PronHangulV187.pureHangul(""))
        // 잔여 문자 카운트 0
        for (raw in listOf("헬로 굿 모닝", "니하오", "구텐 탁", "예약", "부온조르노")) {
            assertEquals("$raw 잔여 0", 0, PronHangulV187.foreignResidueCount(raw))
        }
        assertTrue(PronHangulV187.foreignResidueCount("予約 헬로") > 0)
        assertTrue(PronHangulV187.foreignResidueCount("Hello 헬로") > 0)
        // 보강 요청 프롬프트 — 한글만 출력, 한자·가나·로마자 금지 명시
        for (lang in listOf("ja", "en", "de", "es", "it", "zh")) {
            val req = PronHangulV187.buildPronRequestJson("test", lang)
            assertTrue("$lang: 한글만", req.contains("Hangul"))
            assertTrue("$lang: 한자·가나 금지", req.contains("Chinese characters") && req.contains("kana"))
            assertTrue("$lang: 라틴 금지", req.contains("Latin letters"))
        }
        // 보강 응답 파싱 — 잔여 문자가 섞이면 필터로 제거, 한글이 없으면 빈 값
        val resp = """{"candidates":[{"content":{"parts":[{"text":"구텐 탁 (Guten Tag 漢字)"}]}}]}"""
        assertEquals("구텐 탁", PronHangulV187.parsePronResponse(resp))
        assertEquals("", PronHangulV187.parsePronResponse("""{"candidates":[{"content":{"parts":[{"text":"Guten Tag"}]}}]}"""))
    }

    @Test fun `v1_8_7 ② PronHangulV187 - 짧은 문장 1줄 자동 축소 · 긴 문장 어절 기준 균형 2줄`() {
        val maxW = 319f
        val base = 24f
        val min = 20f
        // 아주 짧은 문장 — 기준 24px 그대로 1줄
        val short = PronHangulV187.layout("헬로", maxW, base, min)
        assertTrue(short.oneLine)
        assertEquals(1, short.lines.size)
        assertEquals(24f, short.fontPx, 0.001f)
        // 1줄에 들어가는 중간 문장 — 가독 하한(20px) 이상으로 자동 축소되어 1줄
        val medium = "구텐 탁 비테 예약하고 싶습니다" // 16자 안팎 → 24px 넘침, 20~23px 에 들어감
        val mLayout = PronHangulV187.layout(medium, maxW, base, min)
        val w24 = TextMetrics.widthPx(medium, 24f)
        val wMin = TextMetrics.widthPx(medium, 20f)
        assertTrue("가정: 24px 는 넘치고 20px 는 들어간다 ($w24 / $wMin)", w24 > maxW && wMin <= maxW)
        assertTrue(mLayout.oneLine)
        assertEquals(1, mLayout.lines.size)
        assertTrue("자동 축소됐다: ${mLayout.fontPx}", mLayout.fontPx in 20f..23.1f)
        assertEquals(medium, mLayout.lines[0])
        // 긴 문장 — 어절(공백) 기준 균형 2줄, 글자 수가 비슷하고 두 줄 모두 폭 안
        val long = "요야쿠시마시타 마도기와노 세키데 오네가이시마스"
        val l = PronHangulV187.layout(long, maxW, base, min)
        assertFalse("긴 문장은 2줄", l.oneLine)
        assertEquals(2, l.lines.size)
        assertTrue(l.fontPx in min..base)
        assertTrue("두 줄 모두 폭 안: ${l.lines.map { TextMetrics.widthPx(it, l.fontPx) }}", l.lines.all { TextMetrics.widthPx(it, l.fontPx) <= maxW })
        assertEquals("글자 누락 0", long.replace(" ", ""), l.lines.joinToString("") { it.replace(" ", "") })
        val diff = kotlin.math.abs(l.lines[0].length - l.lines[1].length)
        assertTrue("균형 분할(글자 수 차 $diff): ${l.lines}", diff <= 12)
        // 공백 없는 문장도 음절 기준 균형 2줄
        val noSpace = "가나다라마바사아자차카타파하가나다라마바사아자차카타파하"
        val ns = PronHangulV187.layout(noSpace, maxW, base, min)
        assertEquals(2, ns.lines.size)
        assertEquals(noSpace, ns.lines.joinToString(""))
        // 한자·라틴이 섞여도 표시 전 필터로 0자
        val dirty = PronHangulV187.layout("구텐 탁 Guten 漢字 123", maxW, base, min)
        assertEquals("구텐 탁", dirty.lines.joinToString(" "))
    }

    // ── ③ 배속·청크·스로틀·버퍼·지시문 ────────────────────────────

    @Test fun `v1_8_7 ③ 빠른 음성·글자 - 1_0~1_65 기본 1_35 · 50ms 기본 ON · 16ms 스로틀 · ~42ms 버퍼 · 즉각 지시문`() {
        // 배속 확장 + 기본 1.35
        assertEquals(listOf("1.0", "1.15", "1.25", "1.35", "1.5", "1.65"), LiveSpeechRatePolicy.RATES)
        assertEquals("1.35", LiveSpeechRatePolicy.DEFAULT_RATE_KEY)
        assertEquals(1.35f, LiveSpeechRatePolicy.rate(null), 0.0001f)
        assertEquals(1.65f, LiveSpeechRatePolicy.rate("1.65"), 0.0001f)
        assertEquals(1.65f, LiveSpeechRatePolicy.safeRate(1.65f, true), 0.0001f)
        assertEquals(1.0f, LiveSpeechRatePolicy.safeRate(1.65f, false), 0.0001f)
        assertEquals("1.35× (권장)", LiveSpeechRatePolicy.label("1.35"))
        // 50ms 청크 기본 ON · OFF 면 100ms
        assertTrue(LiveFastChunkV187.DEFAULT_ON)
        assertEquals(50, LiveFastChunkV187.frameMsFor())
        assertEquals(1_600, LiveFastChunkV187.frameBytesFor())
        assertEquals(100, LiveFastChunkV187.frameMsFor(false))
        assertEquals(3_200, LiveFastChunkV187.frameBytesFor(false))
        // 부분 자막 스로틀 35ms → 16ms
        assertEquals(16L, LiveSubtitleThrottleV187.SUBTITLE_THROTTLE_MS)
        assertEquals(35L, LiveSubtitleThrottleV187.PREVIOUS_THROTTLE_MS)
        val throttle = com.balni.translator.shared.turn.HudSendThrottle(LiveSubtitleThrottleV187.SUBTITLE_THROTTLE_MS)
        assertTrue(throttle.shouldSend("가", 1_000L))
        assertFalse("16ms 전에는 막힌다", throttle.shouldSend("가나", 1_010L))
        assertTrue("16ms 뒤에는 통과", throttle.shouldSend("가나", 1_016L))
        // 재생 시작 버퍼 ~42ms (24kHz → 2,000B = 41.7ms) · 기기 minBuf 하한 유지
        assertEquals(2_000, LiveOutputBufferV187.targetBufferBytes(24_000))
        assertEquals(2_000, LiveOutputBufferV187.outputBufferBytes(24_000, 512))
        assertEquals(4_000, LiveOutputBufferV187.outputBufferBytes(24_000, 4_000))
        assertEquals(41, LiveOutputBufferV187.bufferMs(24_000, 2_000))
        assertTrue(LiveOutputBufferV187.targetBufferBytes(24_000) < 4_000)
        // 더 짧고 즉각적인 동시통역 지시문이 setup systemInstruction 에 들어간다
        assertTrue(LiveInterpreterToneV187.CLAUSE.contains("Simultaneous interpretation"))
        assertTrue(LiveInterpreterToneV187.CLAUSE.contains("word by word"))
        assertTrue(LiveInterpreterToneV187.CLAUSE.contains("no filler"))
        assertTrue(LiveInterpreterToneV187.CLAUSE.contains("concise"))
        assertTrue(LiveInterpreterToneV187.CLAUSE.contains("conversational"))
        val koSetup = LiveProtocol.buildSetupMessage("ko", "ja")
        val deSetup = LiveProtocol.buildSetupMessage("de", "ko")
        assertTrue(koSetup.contains("word by word"))
        assertTrue(koSetup.contains("Korean"))
        assertTrue(deSetup.contains("German"))
        assertTrue(deSetup.contains("Simultaneous interpretation"))
    }

    // ── ④ 안경 진단 모드 + 프로토콜 diag ──────────────────────────

    @Test fun `v1_8_7 ④ HudDiagV187 - 모드 4종 · 라벨 · 상태 메시지 diag 왕복`() {
        assertEquals(listOf("off", "info", "bitmap", "dense"), HudDiagV187.MODES)
        assertEquals("off", HudDiagV187.normalize(null))
        assertEquals("off", HudDiagV187.normalize("이상한값"))
        assertEquals("info", HudDiagV187.normalize("INFO"))
        assertEquals("끄기", HudDiagV187.label("off"))
        assertEquals("진단 줄", HudDiagV187.label("info"))
        assertEquals("검정 비트맵", HudDiagV187.label("bitmap"))
        assertEquals("밝은 패턴", HudDiagV187.label("dense"))
        assertTrue(HudDiagV187.showInfo("info"))
        assertTrue(HudDiagV187.useBlackBitmap("bitmap"))
        assertTrue(HudDiagV187.useDensePattern("dense"))
        assertFalse(HudDiagV187.showInfo("off"))
        val line = HudDiagV187.formatLine(0.5f, 0.5f, 0x6000, 0, 1, true, -1, 480, 640)
        assertTrue(line, line.contains("br=0.50/0.50"))
        assertTrue(line.contains("lt=0"))
        assertTrue(line.contains("fmt=1"))
        assertTrue(line.contains("hw=1"))
        assertTrue(line.contains("480x640"))
        assertTrue(HudDiagV187.note().contains("녹색 사각형"))
        // StatusMessage diagMode — 기본 off 는 생략, 값이 있으면 왕복
        val off = TranslatorCodec.encodeStatus(StatusMessage(connected = true))
        assertFalse(off.contains("\"" + Protocol.DIAG + "\""))
        val msg = StatusMessage(connected = true, diagMode = "dense")
        val enc = TranslatorCodec.encodeStatus(msg)
        assertTrue(enc.contains("\"diag\":\"dense\""))
        assertEquals("dense", TranslatorCodec.decodeStatus(enc)?.diagMode)
        // 구버전 폰 메시지(diag 키 없음) → off
        assertEquals("off", TranslatorCodec.decodeStatus("""{"t":"status","conn":true}""")?.diagMode)
    }
}
