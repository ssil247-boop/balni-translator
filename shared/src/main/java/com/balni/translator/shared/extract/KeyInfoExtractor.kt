package com.balni.translator.shared.extract

import java.util.Locale

/**
 * 대화에서 **숫자 · 금액 · 시간 · 게이트 · 코드** 만 뽑아 안경 하단 고정 스트립으로 만든다.
 *
 * 예: `"It's 65,000 won, boarding at Gate 12 at 2:30 PM"` → `"65,000원 · Gate 12 · 14:30"`
 *
 * v1.1 파서 보강:
 *  · 여행 통화 1,000배 오류 수정 — `Rp 150.000`, `50.000₫`, `12,50 €`, `€1.234,56`, `4,50유로`, `1,500만원`, `6만 5천원`
 *  · 여러 통화/환산문(`1,200 baht or 35 dollars or 4,500 yen`, `2,500 yen is about 23,000 won`) 모두 추출
 *  · 단위·퍼센트 보존(`500mg`, `30%`, `38.5°C`, `100g`) — 팁 `%` 가 금액을 밀어내지 않는다
 *  · 계약·비자 코드(`net-30`, `F-6-1`, `A-2026-121`), 전화(`010-1234-5678`), 날짜(`2027-02-28`), `@handle`
 *  · `11시`·`14時30分` 같은 시각, `30%` 와 `30일` dedupe 충돌 해소, 원문/번역문 중복(`500円`→`500엔`) 제거
 *  · 뽑은 값은 원문에 나온 순서대로 최대 4개, 전체 44자 안으로 줄인다(안경 하단 한 줄).
 */
data class KeyStrip(val items: List<String> = emptyList()) {
    val isEmpty: Boolean get() = items.isEmpty()
    val text: String get() = items.joinToString(" · ")
}

object KeyStripPolicy {
    /**
     * 새 발화에서 뽑은 키가 있으면 그것으로 바꾸고, 없으면 이전 스트립을 유지한다.
     * 사용자가 확인(1탭)하면 비운다.
     */
    fun retain(previous: KeyStrip, extracted: KeyStrip, confirmed: Boolean = false): KeyStrip {
        if (confirmed) return KeyStrip()
        return if (!extracted.isEmpty) extracted else previous
    }
}

object KeyInfoExtractor {

    const val MAX_ITEMS = 4
    const val MAX_CHARS = 44

    /** 천단위 점/쉼표/공백(1 234,56 — NBSP·좁은 NBSP 포함)과 소수점을 모두 담는 숫자 토큰 (v1.5-KEYINFO-INTL-01) */
    private const val NUM = "(?:\\d{1,3}(?:[.,\\u00A0\\u202F ]\\d{3})+(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d+)?)"

    /** 브라질 R$ — $ 50(말락) 오독 방지: 다른 금액보다 먼저 소비한다 */
    private val AMOUNT_BRL = Regex("(?i)R\\$\\s?($NUM)")
    /** v1.7.2-KEYINFO-GLOBAL-CURRENCY-FIX-01: NT$·HK$·S$·US$ 등 달러 계열 접두 통화 */
    private val AMOUNT_DOLLAR_PREFIX = Regex("(?i)(NT|HK|S|US|A|C|NZ|MX)\\$\\s?($NUM)")
    /** v1.7.2: 인도 루피 `₹1,00,000`(인도식 그룹) — 기호 파서보다 먼저 소비 */
    private val AMOUNT_INR = Regex("(?:₹|Rs\\.?\\s?)(\\d{1,2}(?:,\\d{2})*,\\d{3}|\\d+(?:\\.\\d+)?)")
    /** v1.7.2: 말레이시아 링깃 `RM 25` */
    private val AMOUNT_RM = Regex("(?i)\\bRM\\s?($NUM)")
    private val AMOUNT_PREFIX_SYMBOL = Regex("([₩$€£¥￥₹฿₺₽₱₪₴])\\s?($NUM)")
    private val AMOUNT_SUFFIX_EURO = Regex("($NUM)\\s?€")
    private val AMOUNT_SUFFIX_LOCAL = Regex("($NUM)\\s?(zł|kr|Kč|₺|₽|₱|TL)")
    private val AMOUNT_SUFFIX_DONG = Regex("($NUM)\\s?(₫|đ)")
    private val AMOUNT_RP = Regex("(?i)\\bRp\\.?\\s?($NUM)")
    private val AMOUNT_CODE = Regex(
        "(?i)\\b(KRW|USD|JPY|CNY|RMB|EUR|THB|IDR|VND|SGD|MYR|PHP|GBP|AUD|HKD|TWD|CHF|CAD" +
            "|INR|RUB|TRY|PLN|SEK|NOK|DKK|BRL|MXN|ARS|COP|CLP|PEN|ZAR|KES|AED|SAR|ILS|NZD|CZK|HUF|RON|BGN|UAH|PKR|BDT|LKR|NPR)\\s?($NUM)"
    )
    /** v1.7.2: 숫자 뒤 통화코드 `1.250,00 EUR`·`5000 JPY` */
    private val AMOUNT_CODE_SUFFIX = Regex(
        "(?i)($NUM)\\s?(USD|EUR|GBP|CHF|MYR|RUB|JPY|CNY|RMB|KRW|THB|IDR|VND|SGD|AUD|HKD|TWD|CAD" +
            "|INR|TRY|PLN|SEK|NOK|DKK|BRL|MXN|ARS|COP|CLP|PEN|ZAR|KES|AED|SAR|ILS|NZD|CZK|HUF|RON|BGN|UAH|PKR|BDT|LKR|NPR)\\b"
    )
    /** v1.7.2: 일본어 `8万5000円`·`1億2000万` — 万=만, 億=억 */
    private val AMOUNT_JA = Regex("(?<![\\d.])((?:\\d+億)?(?:\\d+万)?\\d+|\\d+億(?:\\d+万)?|\\d+万)\\s?円")
    /** v1.7.2: 인도 lakh/crore — `2 lakh`→20만, `1.5 crore`→1,500만 */
    private val AMOUNT_LAKH = Regex("(?i)($NUM)\\s?(lakhs?|lacs?|crores?|cr)\\b")
    private val AMOUNT_KO_BIG = Regex("(?<!\\d)($NUM)\\s?(만|억)\\s?(?:($NUM)\\s?(천|백|십)?\\s?)?원")
    private val AMOUNT_KO_SMALL = Regex("(?<!\\d)($NUM)\\s?(천|백)\\s?원")
    /** v1.7-KEYINFO-CJK-VN-TH-01: 중국어 금액 `3万元`·`500元`·`100块/塊` (万/萬 = 1만), `3万` 단독은 `3만` */
    private val AMOUNT_CN = Regex("(?<![\\d.])($NUM)\\s?([万萬千])?\\s?([元块塊])")
    private val AMOUNT_CN_WAN = Regex("(?<![\\d.])($NUM)\\s?([万萬])(?![元块塊\\d])")
    /** v1.7: `50k`·`50k đồng`·`50k บาท`·`50k฿` — 천 단위 줄임 표기 */
    private val AMOUNT_K = Regex("(?i)(?<![\\d.,])($NUM)\\s?([kK])\\s?(đồng|dong|đ|บาท|฿|동|원|원)?(?![A-Za-z])")
    /** v1.7: 태국 바트 후치 기호 `500฿` */
    private val AMOUNT_SUFFIX_THB = Regex("($NUM)\\s?฿")
    private val AMOUNT_WORD = Regex(
        "(?i)($NUM)\\s?(원|달러|엔|유로|위안|바트|동|링깃|페소|루피아|루피|리라|루블|円|원화|달러화|엔화|유로화" +
            "|บาท|đồng|đ|元|块|塊|ريال|درهم|جنيه|دينار" +
            "|рублей|рубль|руб|reais|real|soles|sol" +
            "|won|dollars?|yen|euros?|baht|yuan|dong|ringgit|pesos?|rupiah|rupees?|lira|zloty|zł|koruna|krona|krone|ruble|rubles)"
    )

    /** YYYY-MM-DD · DD/MM/YYYY · DD.MM.YYYY — v1.5 유럽·영국·호주 표기 추가 */
    private val DATE = Regex("(?<!\\d)(?:\\d{4}[-./]\\d{1,2}[-./]\\d{1,2}|\\d{1,2}[-./]\\d{1,2}[-./]\\d{4})(?!\\d)")
    /** v1.7.2: 일본어 날짜 `2027年2月28日` */
    private val DATE_JA = Regex("(\\d{4})年(\\d{1,2})月(\\d{1,2})日")
    private val PHONE = Regex("(?<!\\d)\\d{2,3}-\\d{3,4}-\\d{4}(?!\\d)")
    private val CONTRACT_CODE = Regex("(?i)\\b[A-Za-z]{1,4}-\\d{1,4}(?:-[A-Za-z0-9]{1,4}){0,2}\\b")

    private val GATE = Regex("(?i)(?:boarding\\s+gate|gate|게이트|탑승구|بوابة)\\s?([A-Za-z]?\\s?\\d{1,3})")
    private val GATE_SHORT = Regex("(?i)(?<![A-Za-z])G\\s?(\\d{1,3})(?!\\d)")
    private val TIME_AMPM = Regex("(?i)(?<![\\d:])(1[0-2]|0?[1-9])(?::([0-5]\\d))?\\s?(a\\.?m\\.?|p\\.?m\\.?)(?![A-Za-z])")
    private val TIME_HM = Regex("(?<![\\d:])([01]?\\d|2[0-3]):([0-5]\\d)(?![\\d:])")
    private val TIME_KO = Regex("(오전|오후)\\s?(\\d{1,2})시(?!간)(?:\\s?(\\d{1,2})분|\\s?반)?")
    private val TIME_KO_PLAIN = Regex("(?<![\\d])(\\d{1,2})시(?!간)(?:\\s?(\\d{1,2})분|\\s?반)?")
    private val TIME_JA = Regex("(?<![\\d])(\\d{1,2})時(?:\\s?(\\d{1,2})分)?")
    /** v1.7.2: 독일어 `14.30 Uhr`·`14 Uhr` */
    private val TIME_DE_UHR_HM = Regex("(?<![\\d.])(\\d{1,2})\\.([0-5]\\d)\\s?Uhr\\b")
    private val TIME_DE_UHR_H = Regex("(?<![\\d.])(\\d{1,2})\\s?Uhr\\b")
    /** v1.7.2: 아랍어 12시간제 오후 표지 (`٦:٣٠ مساءً` → 18:30) */
    private val TIME_ARABIC = Regex("(?<![\\d:])(\\d{1,2})[:：]([0-5]\\d)\\s?(مساءً|مساء|عصراً|عصر|ظهراً|ظهر|ليلاً|ليلا|صباحاً|صباح|ص|م)")
    /** v1.7.2: 중국어 오전·오후 표지 `下午3点` → 15:00 */
    private val TIME_CN = Regex("(上午|下午|凌晨|晚上|中午)\\s?(\\d{1,2})\\s?[点时](?:\\s?(\\d{1,2})\\s?分?|\\s?半)?")
    /** v1.7.2: 힌디어 오전·오후 표지 `सुबह 9 बजे` */
    private val TIME_HI = Regex("(सुबह|दोपहर|शाम|रात)\\s?(\\d{1,2})(?:[:.](\\d{2}))?\\s?बजे")
    /** v1.7: 프랑스식 시각 표기 `14h30`·`9h` → 14:30 / 09:00 */
    private val TIME_FR_HM = Regex("(?<![\\d:])(\\d{1,2})\\s?h\\s?([0-5]\\d)(?![\\d])")
    private val TIME_FR_H = Regex("(?<![\\d:])(\\d{1,2})\\s?h(?![\\dA-Za-z])")

    private val UNIT = Regex(
        "(?<![\\d.])($NUM)\\s?(mg|㎎|kg|mL|ml|km|cm|mm|g|L|m²|°C|℃|℉|%|개월|시간|분|초|일|박|개|명|회차|회|차|세|살|년|주|달|번째|층|호|번" +
            "|น\\.|ชั่วโมง|giờ|phút|ngày|mois|heure|heures|semaines?|min|Std\\.|Tage?)(?![A-Za-z\\u00C0-\\u024F\\u1E00-\\u1EFF])"
    )
    private val PLUS_CODE = Regex("(?<!\\d)\\d+\\+\\d+(?!\\d)")
    private val DECIMAL = Regex("(?<![\\d.,])\\d+\\.\\d+(?![\\d.])")
    private val HANDLE = Regex("(?<![A-Za-z0-9_])@[A-Za-z0-9_.]{2,30}")
    private val ROOM_WORD = Regex("(?i)\\b(?:room|platform|seat|좌석|객실)\\s?(\\d{1,3})(?![\\d])")
    private val NUMBER_UNIT = Regex("(?<!\\d)(\\d{1,4})\\s?(번|층|호)")
    private val PLAIN_NUMBER = Regex("(?<![\\d,.:/@A-Za-z_\\-])\\d{2,}(?![\\d,A-Za-z_])")

    private data class Hit(val start: Int, val end: Int, val value: String, val priority: Int)
    private data class Span(var start: Int, var end: Int)

    private fun mapWordUnit(u: String): String = when (u.lowercase(Locale.ROOT)) {
        "won", "원", "원화" -> "원"
        "dollar", "dollars", "달러", "달러화" -> "달러"
        "yen", "엔", "円", "엔화" -> "엔"
        "euro", "euros", "유로", "유로화" -> "유로"
        "baht", "บาท" -> "바트"
        "yuan", "元", "块", "塊" -> "위안"
        "dong", "đồng", "đ" -> "동"
        "ringgit" -> "링깃"
        "peso", "pesos" -> "페소"
        "rupiah" -> "루피아"
        "rupee", "rupees" -> "루피"
        "lira" -> "리라"
        "ruble", "rubles", "руб", "рубль", "рублей" -> "루블"
        "reais", "real" -> "헤알"
        "soles", "sol" -> "솔"
        "ريال" -> "리얄"
        "درهم" -> "디르함"
        "جنيه" -> "파운드"
        "دينار" -> "디나르"
        else -> u
    }

    /** 유니코드 숫자(태국·아랍-인도·데바나가리·벵골·구자라트·타밀·크메르·미얀마·전각)와 아랍 소수/천단위 구분자를 ASCII 로 옮긴다 */
    private fun normalizeDigits(text: String): String {
        var needs = false
        for (c in text) {
            val code = c.code
            if (code in 0x0660..0x0669 || code in 0x06F0..0x06F9 || code in 0x0966..0x096F || code in 0x0E50..0x0E59 ||
                code in 0x09E6..0x09EF || code in 0x0AE6..0x0AEF || code in 0x0BE6..0x0BEF || code in 0x17E0..0x17E9 ||
                code in 0x1040..0x1049 || code in 0xFF10..0xFF19 || code == 0x066B || code == 0x066C || code == 0xFFE5 || code == 0xFF1A ||
                code == 0xFF0C || code == 0xFF0E
            ) {
                needs = true; break
            }
        }
        if (!needs) return text
        val sb = StringBuilder(text.length)
        for (c in text) {
            val code = c.code
            val d = when (code) {
                in 0x0660..0x0669 -> code - 0x0660
                in 0x06F0..0x06F9 -> code - 0x06F0
                in 0x0966..0x096F -> code - 0x0966
                in 0x0E50..0x0E59 -> code - 0x0E50
                in 0x09E6..0x09EF -> code - 0x09E6
                in 0x0AE6..0x0AEF -> code - 0x0AE6
                in 0x0BE6..0x0BEF -> code - 0x0BE6
                in 0x17E0..0x17E9 -> code - 0x17E0
                in 0x1040..0x1049 -> code - 0x1040
                in 0xFF10..0xFF19 -> code - 0xFF10
                else -> -1
            }
            when {
                d >= 0 -> sb.append(('0' + d))
                code == 0x066C -> sb.append(',')
                code == 0x066B -> sb.append('.')
                code == 0xFFE5 -> sb.append('¥')
                code == 0xFF1A -> sb.append(':')
                code == 0xFF0C -> sb.append(',')
                code == 0xFF0E -> sb.append('.')
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** 원문·번역문에서 키 정보를 뽑아 스트립으로 */
    fun extract(vararg texts: String): KeyStrip {
        val hits = ArrayList<Hit>()
        for (rawText in texts) {
            val text = normalizeDigits(rawText)
            if (text.isBlank()) continue
            val spans = ArrayList<Span>()
            fun occupied(a: Int, b: Int): Boolean = spans.any { a < it.end && b > it.start }
            fun accept(spanStart: Int, spanEnd: Int, value: String, priority: Int) {
                if (value.isBlank()) return
                if (occupied(spanStart, spanEnd)) return
                spans.add(Span(spanStart, spanEnd))
                hits.add(Hit(spanStart, spanEnd, value, priority))
            }
            fun accept(m: MatchResult, value: String, priority: Int) = accept(m.range.first, m.range.last + 1, value, priority)

            // 1) 금액 — R$ 먼저(달러 오독 방지) · 기호/코드/현지 통화/한국어 큰 단위/단어 단위
            for (m in AMOUNT_BRL.findAll(text)) accept(m, "R\$ " + m.groupValues[1], 1)
            // v1.7.2: 달러 계열 접두(NT$·HK$·S$·US$) · 인도 ₹1,00,000 · RM
            for (m in AMOUNT_DOLLAR_PREFIX.findAll(text)) accept(m, m.groupValues[1].uppercase(Locale.ROOT) + "\$ " + m.groupValues[2], 1)
            for (m in AMOUNT_INR.findAll(text)) accept(m, "₹" + m.groupValues[1], 1)
            for (m in AMOUNT_RM.findAll(text)) accept(m, "RM " + m.groupValues[1], 1)
            for (m in AMOUNT_PREFIX_SYMBOL.findAll(text)) accept(m, m.groupValues[1] + m.groupValues[2], 1)
            for (m in AMOUNT_SUFFIX_EURO.findAll(text)) accept(m, "€" + m.groupValues[1], 1)
            for (m in AMOUNT_SUFFIX_LOCAL.findAll(text)) accept(m, m.groupValues[1] + m.groupValues[2], 1)
            for (m in AMOUNT_SUFFIX_DONG.findAll(text)) accept(m, m.groupValues[1] + "₫", 1)
            for (m in AMOUNT_RP.findAll(text)) accept(m, "Rp " + m.groupValues[1], 1)
            for (m in AMOUNT_CODE.findAll(text)) accept(m, "${m.groupValues[1].uppercase(java.util.Locale.ROOT)} ${m.groupValues[2]}", 1)
            for (m in AMOUNT_CODE_SUFFIX.findAll(text)) accept(m, "${m.groupValues[1].replace(" ", "")} ${m.groupValues[2].uppercase(Locale.ROOT)}", 1)
            // v1.7.2: 일본어 万/億円 · 인도 lakh/crore
            for (m in AMOUNT_JA.findAll(text)) {
                val v = m.groupValues[1].replace("億", "억").replace("万", "만")
                accept(m, v + "엔", 1)
            }
            for (m in AMOUNT_LAKH.findAll(text)) {
                val num = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: continue
                val unit = m.groupValues[2].lowercase(Locale.ROOT)
                val man = if (unit.startsWith("cr")) num * 1000.0 else num * 10.0
                val fmt = if (man == Math.floor(man)) {
                    val iv = man.toLong()
                    if (iv >= 1000) "%,d".format(Locale.US, iv) else iv.toString()
                } else "%,.1f".format(Locale.US, man).trimEnd('0').trimEnd('.')
                accept(m, fmt + "만", 1)
            }
            for (m in AMOUNT_KO_BIG.findAll(text)) {
                val v = m.value.replace(Regex("\\s+"), "")
                accept(m, v, 1)
            }
            for (m in AMOUNT_KO_SMALL.findAll(text)) accept(m, m.value.replace(Regex("\\s+"), ""), 1)
            // v1.7: 중국어 금액·`50k`·태국 후치 ฿
            for (m in AMOUNT_CN.findAll(text)) {
                val big = m.groupValues[2]
                val unit = m.groupValues[3]
                accept(m, m.groupValues[1] + big + unit, 1)
            }
            for (m in AMOUNT_CN_WAN.findAll(text)) accept(m, m.groupValues[1] + "만", 1)
            for (m in AMOUNT_K.findAll(text)) {
                val unit = m.groupValues[3]
                val tail = when (unit.lowercase(Locale.ROOT)) {
                    "đồng", "dong", "đ", "동" -> "동"
                    "บาท" -> "바트"
                    "฿" -> "฿"
                    "원" -> "원"
                    else -> ""
                }
                accept(m, m.groupValues[1] + "k" + tail, 1)
            }
            for (m in AMOUNT_SUFFIX_THB.findAll(text)) accept(m, m.groupValues[1] + "฿", 1)
            for (m in AMOUNT_WORD.findAll(text)) {
                val num = m.groupValues[1]
                val unit = mapWordUnit(m.groupValues[2])
                accept(m, num + unit, 1)
            }

            // 2) 날짜 · 전화 · 계약/비자 코드
            for (m in DATE.findAll(text)) accept(m, m.value.replace(' ', '-'), 2)
            for (m in DATE_JA.findAll(text)) accept(m, "%04d-%02d-%02d".format(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()), 2)
            for (m in PHONE.findAll(text)) accept(m, m.value, 2)
            for (m in CONTRACT_CODE.findAll(text)) accept(m, m.value, 2)

            // 3) 게이트
            for (m in GATE.findAll(text)) {
                val code = m.groupValues[1].replace(" ", "").uppercase(Locale.ROOT)
                accept(m, "Gate $code", 2)
            }
            for (m in GATE_SHORT.findAll(text)) accept(m, "Gate ${m.groupValues[1]}", 2)

            // 4) 시간 (12시간 AM/PM → 24시간 · 일본어 時 · 한국어 시)
            for (m in TIME_KO.findAll(text)) {
                val h = to24(m.groupValues[1], m.groupValues[2].toInt())
                val min = when {
                    m.groupValues[3].isNotBlank() -> m.groupValues[3].toInt()
                    m.value.endsWith("반") -> 30
                    else -> 0
                }
                accept(m, "%02d:%02d".format(h, min), 3)
            }
            for (m in TIME_AMPM.findAll(text)) {
                val h = to24(if (m.groupValues[3].lowercase(Locale.ROOT).startsWith("p")) "오후" else "오전", m.groupValues[1].toInt())
                val min = m.groupValues[2].ifBlank { "00" }.toInt()
                accept(m, "%02d:%02d".format(h, min), 3)
            }
            // v1.7.2: 아랍어 12시간제 · 중국어·힌디 AM/PM · 독일어 Uhr
            for (m in TIME_ARABIC.findAll(text)) {
                val mark = m.groupValues[3]
                val pm = mark.contains("مساء") || mark.contains("عصر") || mark.contains("ظهر") || mark.contains("ليل") || mark == "م"
                val h12 = m.groupValues[1].toInt()
                val h = when {
                    pm && h12 < 12 -> h12 + 12
                    !pm && h12 == 12 -> 0
                    else -> h12
                }
                if (h in 0..23) accept(m, "%02d:%02d".format(h, m.groupValues[2].toInt()), 3)
            }
            for (m in TIME_CN.findAll(text)) {
                val mark = m.groupValues[1]
                val pm = mark == "下午" || mark == "晚上"
                val h12 = m.groupValues[2].toInt()
                val h = if (pm && h12 < 12) h12 + 12 else h12
                val min = when {
                    m.value.endsWith("半") -> 30
                    m.groupValues[3].isNotBlank() -> m.groupValues[3].toInt()
                    else -> 0
                }
                if (h in 0..23) accept(m, "%02d:%02d".format(h, min), 3)
            }
            for (m in TIME_HI.findAll(text)) {
                val mark = m.groupValues[1]
                val pm = mark == "दोपहर" || mark == "शाम" || mark == "रात"
                val h12 = m.groupValues[2].toInt()
                val h = if (pm && h12 < 12) h12 + 12 else h12
                val min = m.groupValues[3].ifBlank { "00" }.toInt()
                if (h in 0..23) accept(m, "%02d:%02d".format(h, min), 3)
            }
            for (m in TIME_DE_UHR_HM.findAll(text)) {
                val h = m.groupValues[1].toInt()
                if (h in 0..23) accept(m, "%02d:%02d".format(h, m.groupValues[2].toInt()), 3)
            }
            for (m in TIME_DE_UHR_H.findAll(text)) {
                val h = m.groupValues[1].toInt()
                if (h in 0..23) accept(m, "%02d:00".format(h), 3)
            }
            for (m in TIME_HM.findAll(text)) {
                if (m.value.startsWith("+")) continue
                accept(m, "%02d:%02d".format(m.groupValues[1].toInt(), m.groupValues[2].toInt()), 3)
            }
            // v1.7: 프랑스식 `14h30`·`9h` 시각
            for (m in TIME_FR_HM.findAll(text)) {
                val h = m.groupValues[1].toInt()
                if (h in 0..24) accept(m, "%02d:%02d".format(h, m.groupValues[2].toInt()), 3)
            }
            for (m in TIME_FR_H.findAll(text)) {
                val h = m.groupValues[1].toInt()
                if (h in 0..24) accept(m, "%02d:00".format(h), 3)
            }
            for (m in TIME_JA.findAll(text)) {
                val h = m.groupValues[1].toInt()
                val min = m.groupValues[2].ifBlank { "00" }.toInt()
                if (h in 0..24) accept(m, "%02d:%02d".format(h, min), 3)
            }
            for (m in TIME_KO_PLAIN.findAll(text)) {
                val h = m.groupValues[1].toInt()
                if (h !in 0..24) continue
                val min = when {
                    m.groupValues[2].isNotBlank() -> m.groupValues[2].toInt()
                    m.value.endsWith("반") -> 30
                    else -> 0
                }
                accept(m, "%d:%02d".format(h, min), 3)
            }

            // 5) 단위 (mg·kg·ml·%·°C·일·시간·층·호·번 …)
            for (m in UNIT.findAll(text)) {
                accept(m, m.groupValues[1] + m.groupValues[2], 4)
            }
            // 6) 1+1 · 소수(체온 38.5 등) · @handle · Room/Platform 숫자
            for (m in PLUS_CODE.findAll(text)) accept(m, m.value, 4)
            for (m in DECIMAL.findAll(text)) accept(m, m.value, 4)
            for (m in HANDLE.findAll(text)) accept(m, m.value.trimEnd('.'), 4)
            for (m in ROOM_WORD.findAll(text)) accept(m, m.groupValues[1], 4)
            for (m in NUMBER_UNIT.findAll(text)) accept(m, "${m.groupValues[1]}${m.groupValues[2]}", 4)

            // 7) 그 밖의 숫자 (2자리 이상)
            for (m in PLAIN_NUMBER.findAll(text)) accept(m, m.value, 5)
        }

        // 원문 등장 순서대로 — 같은 값 중복 제거
        val ordered = hits.sortedWith(compareBy({ it.start }, { it.priority }))
        val values = ArrayList<String>()
        val seen = HashSet<String>()
        for (h in ordered) {
            val key = h.value.lowercase(java.util.Locale.ROOT)
            if (seen.add(key) && values.size < MAX_ITEMS) values.add(h.value)
        }
        return limitWidth(values)
    }

    /** `@handle` 만 따로 추출 — 폰 카드에서 별도 표시·복사용 */
    fun handles(vararg texts: String): List<String> {
        val out = LinkedHashSet<String>()
        for (t in texts) for (m in HANDLE.findAll(t)) out.add(m.value.trimEnd('.'))
        return out.toList()
    }

    /** 스트립 전체가 44자를 넘으면 뒤쪽 항목부터 뺀다 */
    private fun limitWidth(values: List<String>): KeyStrip {
        val out = ArrayList<String>()
        var len = 0
        for (v in values) {
            val add = if (out.isEmpty()) v.length else v.length + 3
            if (len + add > MAX_CHARS && out.isNotEmpty()) break
            out.add(v)
            len += add
        }
        return KeyStrip(out)
    }

    private fun to24(ampm: String, hour12: Int): Int {
        val pm = ampm == "오후" || ampm.equals("pm", true) || ampm.equals("p.m.", true)
        val h = hour12.coerceIn(0, 12)
        return when {
            pm && h < 12 -> h + 12
            !pm && h == 12 -> 0
            else -> h
        }
    }
}
