package com.balni.translator.shared

import com.balni.translator.shared.extract.KeyInfoExtractor
import com.balni.translator.shared.extract.KeyStrip
import com.balni.translator.shared.extract.KeyStripPolicy
import com.balni.translator.shared.text.HangulPronunciation
import com.balni.translator.shared.text.TextCut
import com.balni.translator.shared.text.TextMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyInfoAndTextTest {

    @Test fun `금액 - 원·달러·엔·기호 변형`() {
        assertEquals(listOf("65,000원"), KeyInfoExtractor.extract("It's 65,000원, please.").items)
        assertEquals(listOf("₩65,000"), KeyInfoExtractor.extract("Total is ₩ 65,000").items)
        assertEquals(listOf("\$12.50"), KeyInfoExtractor.extract("That will be \$ 12.50").items)
        assertEquals(listOf("3,500엔"), KeyInfoExtractor.extract("駅まで3,500 円です".replace("円", "엔")).items)
        assertEquals(listOf("USD 20"), KeyInfoExtractor.extract("It costs USD 20").items)
        // 한국어 번역문에서도 금액을 뽑는다
        assertEquals(listOf("12,000원"), KeyInfoExtractor.extract("총 12,000원입니다").items)
    }

    @Test fun `시간 - 12시간제와 한국어 오전 오후를 24시간으로`() {
        assertEquals(listOf("14:30"), KeyInfoExtractor.extract("Boarding at 2:30 PM").items)
        assertEquals(listOf("09:05"), KeyInfoExtractor.extract("Meet at 9:05 AM").items)
        assertEquals(listOf("14:30"), KeyInfoExtractor.extract("오후 2시 30분에 뵐게요").items)
        assertEquals(listOf("08:00"), KeyInfoExtractor.extract("오전 8시에 출발합니다").items)
        assertEquals(listOf("00:30"), KeyInfoExtractor.extract("12:30 AM").items)
        assertEquals(listOf("12:00"), KeyInfoExtractor.extract("12:00 PM").items)
        assertEquals(listOf("3:30"), KeyInfoExtractor.extract("3시 반에 만나요").items)
        assertEquals(listOf("14:30"), KeyInfoExtractor.extract("14:30에 시작").items)
    }

    @Test fun `게이트 - Gate 게이트 탑승구 G코드`() {
        assertEquals(listOf("Gate 12"), KeyInfoExtractor.extract("Please go to Gate 12").items)
        assertEquals(listOf("Gate B7"), KeyInfoExtractor.extract("게이트 b7 으로 오세요").items)
        assertEquals(listOf("Gate 12"), KeyInfoExtractor.extract("탑승구 12").items)
        assertEquals(listOf("Gate 4"), KeyInfoExtractor.extract("G4").items)
    }

    @Test fun `숫자 - 번호 층 호와 일반 숫자`() {
        assertEquals(listOf("3층"), KeyInfoExtractor.extract("3층으로 올라오세요").items)
        assertEquals(listOf("105호"), KeyInfoExtractor.extract("객실은 105호입니다").items)
        assertEquals(listOf("12번"), KeyInfoExtractor.extract("12번 창구로 가세요").items)
        assertEquals(listOf("24"), KeyInfoExtractor.extract("Platform 24").items)
    }

    @Test fun `한 문장에서 원문 순서대로 최대 4개 · 중복 제거`() {
        val s = "It's ₩65,000 at Gate 12 at 2:30 PM. Again ₩65,000, Gate 12."
        val strip = KeyInfoExtractor.extract(s)
        assertEquals(listOf("₩65,000", "Gate 12", "14:30"), strip.items)
        assertEquals("₩65,000 · Gate 12 · 14:30", strip.text)
        val many = KeyInfoExtractor.extract("1층 2층 3층 4층 5층 6층")
        assertEquals(4, many.items.size)
    }

    @Test fun `스트립은 확인할 때까지 유지하고 확인하면 비운다`() {
        val prev = KeyStrip(listOf("Gate 12"))
        assertEquals(prev, KeyStripPolicy.retain(prev, KeyStrip(), confirmed = false))
        assertEquals(KeyStrip(listOf("₩5,000")), KeyStripPolicy.retain(prev, KeyStrip(listOf("₩5,000"))))
        assertTrue(KeyStripPolicy.retain(prev, KeyStrip(), confirmed = true).isEmpty)
    }

    @Test fun `스트립 전체 44자 제한`() {
        val s = "₩65,000 Gate 12 14:30 AA-1234-BB 99999 88888"
        val strip = KeyInfoExtractor.extract(s)
        assertTrue(strip.text.length <= 44)
    }

    @Test fun `한글 발음 정규화 - 괄호 따옴표 줄바꿈 공백 정리`() {
        assertEquals("웨어 이즈 더 게이트?", HangulPronunciation.normalize(" \"웨어 이즈 더 게이트?\" "))
        assertEquals("익스큐즈 미", HangulPronunciation.normalize("(익스큐즈 미)"))
        assertEquals("하우 머치 이즈 잇", HangulPronunciation.normalize("하우   머치\n이즈 잇"))
        assertEquals("", HangulPronunciation.normalize(""))
        assertEquals("", HangulPronunciation.normalize(null))
    }

    @Test fun `한글 발음 길이 계산과 읽기 잠금 시간 v1_2 최대 12초`() {
        val short = "익스큐즈 미"
        val long = "웨어 이즈 더 게이트 트웰브 아이 캔트 파인드 마이 탑승권"
        assertEquals(5, HangulPronunciation.syllableCount(short))
        // v1.2 P0-08: 2,500 + 글자수×230ms, 상한 12,000ms
        assertEquals(2_500L + 5 * 230L, HangulPronunciation.readingLockMs(short))
        assertTrue(HangulPronunciation.readingLockMs(long) in 5_700L..12_000L)
        assertTrue(HangulPronunciation.readingLockMs(long) >= HangulPronunciation.readingLockMs(short))
        assertEquals(12_000L, HangulPronunciation.readingLockMs("가".repeat(80)))
        assertEquals(2_500L, HangulPronunciation.readingLockMs(""))
    }

    @Test fun `발음이 비면 원문으로 폴백`() {
        assertEquals("웨어 이즈 더 게이트?", HangulPronunciation.forHud("Where is the gate?", "웨어 이즈 더 게이트?"))
        assertEquals("Where is the gate?", HangulPronunciation.forHud("Where is the gate?", ""))
        assertEquals("Where is the gate?", HangulPronunciation.forHud("Where is the gate?", null))
    }

    @Test fun `긴급 문장 판별`() {
        assertTrue(HangulPronunciation.isUrgent("Please call an ambulance"))
        assertTrue(HangulPronunciation.isUrgent("병원이 어디예요?"))
        assertTrue(HangulPronunciation.isUrgent("Total is 65,000원"))
        assertFalse(HangulPronunciation.isUrgent("Nice to meet you"))
    }

    @Test fun `줄바꿈 금지 토큰이 두 줄로 쪼개지지 않는다`() {
        val text = "The total price for two adults is ₩65,000 and the gate is Gate 12 at 14:30"
        val w = TextCut.wrap(text, 448f, 30f, 10)
        val joined = w.lines.joinToString(" ")
        assertTrue(joined.contains("₩65,000"))
        assertTrue(joined.contains("Gate 12"))
        assertTrue(joined.contains("14:30"))
        assertFalse(w.lines.any { it == "₩65," || it == "000" })
        assertTrue("토큰이 쪼개진 기록: ${w.splitTokens}", w.splitTokens.isEmpty())
    }

    @Test fun `페이지 나누기 - 긴 글을 3줄 페이지로`() {
        val text = "가나다라마바사아자차카타파하".repeat(10) // 140자
        val pages = TextCut.paginate(text, 448f, 30f, 3)
        assertTrue("페이지 수: ${pages.size}", pages.size >= 2)
        assertTrue(pages.all { it.size <= 3 })
        assertEquals(text, pages.flatten().joinToString(""))
        pages.forEach { page -> page.forEach { line -> assertTrue(TextMetrics.widthPx(line, 30f) <= 448f + 2f) } }
    }

    @Test fun `그래핌 묶음 - 결합 문자 변형 선택자`() {
        assertEquals(1, TextMetrics.graphemes("e\u0301").size)
        assertEquals(1, TextMetrics.graphemes("❤️").size)
        assertEquals(2, TextMetrics.graphemes("🇰🇷🇺🇸").size)
        assertTrue(TextMetrics.widthPx("가나다", 30f) == 90f)
        assertTrue(TextMetrics.widthPx("abc", 30f) < 60f)
    }
}
