package com.balni.translator.shared

import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.hud.HudRegion
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.text.TextCut
import com.balni.translator.shared.text.TextMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudLayoutEngineTest {

    private fun assertClean(frame: com.balni.translator.shared.hud.HudFrame) {
        val findings = HudOverlapChecker.check(frame)
        assertTrue("겹침/이탈 ${findings.size}건: $findings", findings.isEmpty())
    }

    @Test fun `480x640 기본 격자 - 30px 한 줄 14자`() {
        assertEquals(480, HudLayoutEngine.BASE_WIDTH.toInt())
        assertEquals(640, HudLayoutEngine.BASE_HEIGHT.toInt())
        assertEquals(14, TextMetrics.safeCharsPerLine(30f))
        assertEquals(18, TextMetrics.safeCharsPerLine(24f))
    }

    @Test fun `30px 3줄 42자 한국어 번역이 상단 영역에 들어간다`() {
        val text = "탑승 게이트는 12번이고 지금 바로 탑승을 시작합니다" // 26자
        val subtitle = SubtitleMessage(main = text, mode = HudMode.OTHER_KO, badge = "[EN → KO] 상대 말", strip = "Gate 12 · 14:30")
        val frame = HudLayoutEngine.build(subtitle, StatusMessage(batteryPercent = 82), connected = true)
        assertClean(frame)
        val mainLines = frame.texts.filter { it.region == HudRegion.MAIN && it.sizePx == 30f }
        assertTrue("본문 줄이 1~3줄이어야 한다: ${mainLines.size}", mainLines.size in 1..3)
        assertTrue(mainLines.all { it.maxWidth == 448f })
        assertTrue(frame.texts.filter { it.region == HudRegion.MAIN }.all { it.bottom <= frame.mainRegionBottom })
        assertTrue(frame.texts.filter { it.region == HudRegion.BOTTOM }.all { it.top >= frame.bottomStripTop })
    }

    @Test fun `긴급 문장은 24px 3줄 54자로 전환한다`() {
        val text = "지금 당장 구급차를 불러 주세요. 아버지가 가슴 통증을 느끼고 숨을 쉬지 못하고 있어요. 빨리 도와주세요. 의사 선생님도 필요해요. 꼭 좀 부탁드립니다."
        val subtitle = SubtitleMessage(main = text, urgent = true, mode = HudMode.OTHER_KO, strip = "119")
        val frame = HudLayoutEngine.build(subtitle)
        assertClean(frame)
        val mainLines = frame.texts.filter { it.region == HudRegion.MAIN && it.sizePx == 24f }
        assertEquals(3, mainLines.size)
        val wrapped = TextCut.wrap(text, 448f, 24f, 3)
        assertTrue(wrapped.truncated)
        assertTrue(wrapped.remainder.isNotBlank())
    }

    @Test fun `한글 발음 모드 - 원문과 상태 메모까지 겹침 0건`() {
        val subtitle = SubtitleMessage(
            mode = HudMode.MY_PRON,
            main = "웨어 이즈 더 게이트 트웰브?",
            original = "Where is Gate 12?",
            badge = "[KO → EN] 내 말 · 한글 발음",
            state = "읽는 중 · 마이크 꺼짐 (안경 1탭 = 재개)",
            turn = "me", mic = "안경", strip = "Gate 12"
        )
        val frame = HudLayoutEngine.build(subtitle, StatusMessage(text = "", connected = true, batteryPercent = 95, micOn = true, turn = "me", locked = true))
        assertClean(frame)
        val texts = frame.texts.map { it.text }
        assertTrue(texts.any { it.contains("웨어 이즈") })
        assertTrue(texts.any { it.contains("Where is Gate 12?") })
        assertTrue(texts.any { it.contains("마이크 꺼짐") })
    }

    @Test fun `하단 스트립 - 숫자 금액 시간 게이트 + 상태 + 상단 우측 배터리 %`() {
        val subtitle = SubtitleMessage(main = "총 65,000원입니다", strip = "₩65,000 · 14:30 · Gate 12")
        val frame = HudLayoutEngine.build(subtitle, StatusMessage(connected = true, batteryPercent = 64, micOn = true, turn = "other"), batteryPercent = 64)
        assertClean(frame)
        assertTrue(frame.texts.any { it.text == "₩65,000 · 14:30 · Gate 12" && it.region == HudRegion.BOTTOM && it.bold })
        // v1.2: 배터리는 하단 상태줄이 아니라 상단 우측 아이콘+% (16px급)
        val batText = frame.texts.firstOrNull { it.text == "64%" }
        assertTrue("상단 우측 64% 텍스트", batText != null && batText.align == com.balni.translator.shared.hud.HudAlign.RIGHT && batText.x == 464f && batText.top < 40f)
        assertEquals(3, frame.boxes.count { it.y < 100f })
    }

    @Test fun `배터리 0~100 모든 값에서 겹침 0건`() {
        for (b in listOf(0, 1, 5, 20, 50, 80, 100)) {
            val frame = HudLayoutEngine.build(
                SubtitleMessage(main = "약국이 어디예요?", strip = "₩12,500 · 09:05 · Gate A12".take(44)),
                StatusMessage(batteryPercent = b, micOn = b % 2 == 0, locked = b < 10)
            )
            assertClean(frame)
        }
    }

    @Test fun `상태별 화면 - 대기·안내·종료·연결끊김 모두 겹침 0건`() {
        val frames = listOf(
            HudLayoutEngine.build(null, StatusMessage(), connected = true),
            HudLayoutEngine.build(null, StatusMessage(), notice = "안경 앱 업데이트 중 42%", connected = true),
            HudLayoutEngine.build(null, StatusMessage(connected = false), connected = false),
            HudLayoutEngine.build(null, closingMessage = "Balni 양방향 통역을 종료합니다")
        )
        frames.forEach { assertClean(it) }
        assertTrue(frames[0].texts.any { it.text == "통역 대기 중" })
        assertTrue(frames[1].texts.any { it.text.contains("업데이트 중") })
        assertTrue(frames[2].texts.any { it.text == "폰 연결 대기 중" })
    }

    @Test fun `아주 긴 한국어·영어·이모지 혼합 20종 겹침 0건`() {
        val samples = listOf(
            "안녕하세요, 오늘 저녁 7시에 예약한 김성실입니다. 창가 자리로 부탁드려요.",
            "Could you tell me how to get to the platform for the airport express train?",
            "가격은 1인당 12,500원이고 음료는 별도입니다. 카드 결제도 됩니다.",
            "The gate closes at 14:30, so please arrive at Gate 12 before 14:00.",
            "🙋‍♀️👨‍👩‍👧‍👦 ✈️ 여권과 탑승권을 보여 주세요 🎫",
            "예약 확인서에 적힌 번호가 3번 창구로 가서 다시 확인해 주세요. 감사합니다.",
            "Is there any allergy information for this dish? I cannot eat peanuts.",
            "我们今天晚上七点见，请带好护照。",
            "駅はどこですか。東京駅までいくらですか。",
            "I need a doctor. My friend has a fever and a bad headache. Please call an ambulance.",
            "₩65,000 · 14:30 · Gate 12 · 3층 · 105호",
            "가".repeat(90),
            "a".repeat(120),
            "😀".repeat(40),
            "한글English123섞인긴문장을아주길게쓴예시입니다".repeat(3),
            "The quick brown fox jumps over the lazy dog 0123456789.",
            "약국은 어디에 있나요? 지금 급하게 약이 필요해요.",
            "ホテルのチェックインは何時からですか。",
            "总计六万五千韩元，请问可以刷卡吗？",
            "Thanks! — I'll take two, please. 12,000 won each, right?"
        )
        for (s in samples) {
            val frame = HudLayoutEngine.build(
                SubtitleMessage(main = s, original = s.take(60), badge = "[EN → KO] 상대 말 · 1/3", strip = "₩12,000 · 12:00 · Gate 9".take(44)),
                StatusMessage(batteryPercent = 77, micOn = true, turn = "other")
            )
            assertClean(frame)
        }
    }

    @Test fun `작은 글자(24px) 54자까지 3줄에 들어간다`() {
        val text54 = "가나다라마바사아자차카타파하".repeat(4)
        assertEquals(56, text54.length)
        val w = TextCut.wrap(text54.take(54), 448f, 24f, 3)
        assertFalse(w.truncated)
        assertEquals(3, w.lines.size)
        val frame = HudLayoutEngine.build(SubtitleMessage(main = text54.take(54), urgent = true))
        assertClean(frame)
    }

    @Test fun `서로게이트 안전 절단 - 이모지가 반으로 잘리지 않는다`() {
        val text = "예약 확인 🙋‍♀️👨‍👩‍👧‍👦 완료되었습니다"
        val truncated = TextCut.safeTruncate(text, 8)
        assertFalse("서로게이트 반쪽이 남으면 안 된다: $truncated", truncated.any { it.isHighSurrogate() && truncated.indexOf(it) == truncated.length - 1 })
        // 잘린 결과를 UTF-8 로 인코딩했다가 되돌려도 깨지지 않는다
        assertEquals(truncated, String(truncated.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        assertTrue(truncated.endsWith("…"))
        assertTrue(TextMetrics.graphemes("👨‍👩‍👧‍👦").size == 1)
        assertTrue(TextMetrics.graphemes("🇰🇷").size == 1)
        assertTrue(TextMetrics.graphemes("👍🏽").size == 1)
        assertEquals("🙋‍♀️", TextMetrics.graphemes("🙋‍♀️")[0])
    }

    @Test fun `fitTextToWidth 는 폭 안에서 그래핌 경계로 줄인다`() {
        val text = "가나다라마바사아자차카타파하가나다라마바사아자차카타파하"
        val fitted = HudLayoutEngine.fitTextToWidth(text, 448f, 30f)
        assertTrue(TextMetrics.widthPx(fitted, 30f) <= 448f)
        assertTrue(fitted.endsWith("…"))
        val emoji = "😀".repeat(30)
        val ef = HudLayoutEngine.fitTextToWidth(emoji, 200f, 30f)
        assertEquals(ef, String(ef.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        assertTrue(ef.endsWith("😀…") || ef == "…")
    }

    @Test fun `하단 상태 줄 문구`() {
        val line = HudLayoutEngine.bottomStatusLine(
            StatusMessage(connected = true, batteryPercent = 73, micOn = true, turn = "me", locked = true),
            connected = true, micLabel = "안경", turn = "me", locked = true
        )
        assertTrue(line.contains("● 연결"))
        assertTrue(line.contains("내 차례"))
        // v1.7.2-HUD-GLYPH-FONT-POLISH-01: 상태줄 이모지 → sanitizeForHud ASCII 대체
        assertTrue(line.contains("MIC 안경"))
        assertTrue(line.contains("LOCK 잠금"))
        // v1.2: 배터리는 상단 우측 % 로 — 하단 상태줄에서는 뺐다
        assertFalse(line.contains("배터리"))
        val line2 = HudLayoutEngine.bottomStatusLine(null, connected = false, micLabel = "폰", turn = "other")
        assertTrue(line2.contains("○ 대기"))
        assertTrue(line2.contains("상대 차례"))
        assertTrue(line2.contains("MUTE 폰"))
        val line3 = HudLayoutEngine.bottomStatusLine(
            StatusMessage(connected = true, turn = "other", autoContinue = true, earbudTts = true), connected = true, micLabel = "폰"
        )
        assertTrue(line3.contains("3초 이어듣기 대기"))
        assertTrue(line3.contains("이어폰 TTS"))
        // 저전력이면 경고 표시
        val low = HudLayoutEngine.bottomStatusLine(StatusMessage(batteryPercent = 10, micOn = true), connected = true)
        assertTrue(low.contains("! 저전력"))
    }
}
