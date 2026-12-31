package com.balni.translator.shared.v187

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.asMap
import com.balni.translator.shared.str
import com.balni.translator.shared.lang.LangRegistry
import com.balni.translator.shared.text.HangulPronunciation
import com.balni.translator.shared.text.TextMetrics
import com.balni.translator.shared.v186.KanaHangulV186
import java.util.Locale
import kotlin.math.max

/**
 * v1.8.7 (`versionCode 20`) 정책 — 순수 Kotlin/JVM.
 *
 *  ① `v1.8.7-LIVE-AUTO-DETECT-STUCK-JA-01` — [LiveAutoLangV187]: Live `inputTranscription`/확정 원문에서
 *     상대 언어(`de`·`es`·`en`·`it`·`fr`·`zh`·`ja`·`vi`·`pt`·`ru`·`ar`·`th`·`id` …)를 즉시 판별해
 *     `autoDetectedLang` 을 갱신한다(스크립트 판별 + 라틴 움라우트/악센트 + 고빈도 어휘 점수 + 경량 보강 판별, `ko` 오갱신 방지).
 *  ② `v1.8.7-LIVE-HANGUL-PRON-NO-KANJI-AND-FIT-01` — [PronHangulV187]: 전 언어 순수 한글 발음 필터(한자·가나·라틴 0자)
 *     + 경량 보강 프롬프트 + 짧은 문장 1줄 자동 축소 / 긴 문장 어절 기준 균형 2줄.
 *  ③ `v1.8.7-LIVE-FASTEST-SPEECH-AND-TEXT-01` — [LiveSubtitleThrottleV187](16ms) · [LiveFastChunkV187](50ms 기본 ON) ·
 *     [LiveOutputBufferV187](~42ms 재생 시작 버퍼) · [LiveInterpreterToneV187](더 짧고 즉각적인 동시통역 지시문) ·
 *     `LiveSpeechRatePolicy` 확장(1.0/1.15/1.25/1.35 기본/1.5/1.65).
 *  ④ `v1.8.7-GLASSES-GREEN-RECT-DEEP-DIFF-01` — [HudDiagV187]: 안경 녹색 사각형 원인 비교용 진단 모드(끄기/진단 줄/검정 비트맵/밝은 패턴).
 */

/** ② 부분 자막 최소 전송 간격 — v1.8.6 35ms → v1.8.7 16ms (프레임 단위 즉시 반영) */
object LiveSubtitleThrottleV187 {
    const val SUBTITLE_THROTTLE_MS = 16L
    const val PREVIOUS_THROTTLE_MS = 35L
}

/** ③ 초저지연 50ms 오디오 청크 — v1.8.7 부터 기본 ON(설정에서 OFF 로 100ms 복귀) */
object LiveFastChunkV187 {
    const val DEFAULT_ON = true
    const val FAST_CHUNK_MS = 50
    const val NORMAL_CHUNK_MS = 100
    fun frameMsFor(fastChunk50On: Boolean = DEFAULT_ON): Int =
        if (fastChunk50On) FAST_CHUNK_MS else NORMAL_CHUNK_MS
    fun frameBytesFor(fastChunk50On: Boolean = DEFAULT_ON): Int = frameMsFor(fastChunk50On) * 32
}

/**
 * ③ `AudioTrack` 재생 시작 버퍼 최소화 — v1.8.2 의 83ms(rate/12) → v1.8.7 은 약 42ms(rate/24).
 * 24kHz · 16bit 모노 → 1,000 샘플 = 2,000 바이트 = 41.7ms. 기기 최소 버퍼(minBuf)보다 작게는 못 잡으므로 max().
 */
object LiveOutputBufferV187 {
    const val BUFFER_SAMPLES_DIVISOR = 24
    const val TARGET_MS = 42
    const val PREVIOUS_TARGET_MS = 83
    fun targetBufferBytes(sampleRate: Int): Int = (sampleRate.coerceAtLeast(0) / BUFFER_SAMPLES_DIVISOR) * 2
    fun outputBufferBytes(sampleRate: Int, minBuf: Int): Int =
        max(minBuf.coerceAtLeast(0), targetBufferBytes(sampleRate))
    fun bufferMs(sampleRate: Int, bytes: Int): Int =
        if (sampleRate <= 0) 0 else (bytes * 1000L / (sampleRate * 2L)).toInt()
}

/** ③ 더 짧고 즉각적인 동시통역 톤 — 기존 간결 구어체 문구(conversational·concise) 유지 + 즉시성·무설명 강화 */
object LiveInterpreterToneV187 {
    const val CLAUSE =
        "Simultaneous interpretation: output the most concise conversational translation word by word the moment you hear it — " +
            "short spoken fragments, no filler words, no explanations, no commentary, no repetition, no restating the source."
    fun clause(): String = CLAUSE
    fun instruction(targetIsKorean: Boolean, targetName: String, sourceName: String): String =
        if (targetIsKorean) {
            "You are a real-time simultaneous interpreter. The speaker may speak any language (commonly $sourceName). " +
                "Translate every utterance into Korean immediately, word by word, as soon as you hear it. " +
                "Speak short natural Korean with zero filler or commentary. $CLAUSE"
        } else {
            "You are a real-time simultaneous interpreter. The speaker speaks Korean. " +
                "Translate Korean speech into $targetName immediately, word by word, as soon as you hear it. " +
                "Speak short natural $targetName with zero filler or commentary. $CLAUSE"
        }
}

/**
 * ① `v1.8.7-LIVE-AUTO-DETECT-STUCK-JA-01` — Live 자동 언어 감지.
 *
 *  · 스크립트 우선: 한글 → `ko`(오갱신 방지 · 바꾸지 않음) · 가나 → `ja` · 한자만 → `zh` · 키릴 → `ru` · 아랍 → `ar` ·
 *    태국 → `th` · 데바나가리 → `hi`.
 *  · 라틴 문자: 움라우트/악센트 등 고유 철자 + 고빈도 어휘 점수로 `de/es/en/it/fr/pt/vi/id/nl/ms` 를 가린다.
 *  · 점수가 낮거나 1·2위 차이가 작으면 `needsRefine=true` → 호출부가 경량 Gemini 판별 1회로 보강한다.
 *  · 한국어가 섞인 텍스트는 `ko` 로 돌려 **절대 다른 언어로 덮지 않는다**.
 */
object LiveAutoLangV187 {

    data class Detection(val code: String, val score: Int, val margin: Int, val needsRefine: Boolean) {
        /** 실제로 autoDetectedLang 을 바꿔도 되는가(빈 값·ko 제외) */
        val applicable: Boolean get() = code.isNotBlank() && code != "ko"
    }

    private val LATIN_LANGS = listOf("en", "de", "es", "it", "fr", "pt", "vi", "id", "nl", "ms")

    private val WORDS: Map<String, Set<String>> = mapOf(
        "de" to setOf(
            "ich", "du", "er", "sie", "es", "wir", "ihr", "nicht", "und", "der", "die", "das", "ist", "sind",
            "ein", "eine", "einen", "einem", "einer", "mit", "zu", "von", "auf", "für", "fur", "sich", "auch",
            "wie", "aber", "oder", "bitte", "danke", "hallo", "guten", "tag", "morgen", "abend", "wo", "was",
            "wann", "warum", "wer", "kann", "können", "konnen", "haben", "hat", "bin", "bist", "sein", "werden",
            "wird", "bei", "nach", "über", "uber", "unter", "noch", "schon", "sehr", "nein", "gut", "mehr",
            "möchte", "mochte", "hätte", "hatte", "brauche", "kostet", "entschuldigung", "sprechen", "deutsch",
            "verstehen", "viel", "uhr", "heute", "danke schön", "guten tag", "wie viel", "wo ist"
        ),
        "es" to setOf(
            "el", "la", "los", "las", "que", "en", "un", "una", "es", "por", "para", "con", "no", "se", "del",
            "al", "como", "más", "mas", "pero", "muy", "hola", "gracias", "favor", "dónde", "donde", "qué",
            "cuándo", "cuando", "cómo", "bien", "bueno", "buena", "quiero", "necesito", "tiene", "tienes", "hay",
            "soy", "estoy", "eres", "está", "esta", "están", "este", "eso", "sí", "si", "adiós", "adios",
            "buenos", "días", "dias", "tardes", "noches", "cuánto", "cuanto", "precio", "reserva", "mesa",
            "hablar", "español", "espanol", "entiende", "puede", "puedo", "por favor", "mucho", "gusto"
        ),
        "en" to setOf(
            "the", "and", "is", "are", "you", "do", "does", "have", "has", "to", "of", "in", "it", "that",
            "this", "what", "where", "when", "how", "can", "could", "would", "should", "please", "thank",
            "thanks", "hello", "hi", "yes", "my", "your", "for", "with", "on", "at", "be", "was", "were",
            "will", "not", "i", "we", "they", "he", "she", "me", "him", "her", "our", "their", "there",
            "here", "from", "about", "want", "need", "reservation", "table", "price", "much", "how much",
            "excuse", "sorry", "good", "morning", "night", "speak", "english", "understand", "have a"
        ),
        "fr" to setOf(
            "le", "la", "les", "de", "des", "du", "un", "une", "et", "est", "que", "qui", "je", "tu", "il",
            "elle", "nous", "vous", "ils", "elles", "pas", "pour", "avec", "dans", "sur", "ce", "cette",
            "ces", "bonjour", "bonsoir", "merci", "plaît", "plait", "oui", "non", "où", "quand", "comment",
            "combien", "suis", "sont", "êtes", "avez", "voulez", "voudrais", "peux", "pourrais", "excusez",
            "moi", "parle", "français", "francais", "bien", "très", "tres", "s'il", "vous plaît", "je voudrais"
        ),
        "it" to setOf(
            "il", "lo", "la", "gli", "le", "di", "che", "e", "è", "un", "una", "per", "con", "non", "sono",
            "sei", "siamo", "come", "dove", "quando", "perché", "perche", "cosa", "ciao", "grazie", "prego",
            "buongiorno", "buonasera", "vorrei", "ho", "hai", "ha", "questo", "questa", "del", "della", "dei",
            "delle", "al", "alla", "su", "sì", "molto", "bene", "quanto", "costa", "prezzo", "tavolo",
            "prenotazione", "parlare", "italiano", "capisce", "posso", "per favore"
        ),
        "pt" to setOf(
            "o", "a", "os", "as", "de", "do", "da", "dos", "das", "que", "e", "é", "em", "um", "uma", "para",
            "com", "não", "nao", "sim", "obrigado", "obrigada", "olá", "ola", "bom", "dia", "tarde", "noite",
            "onde", "quando", "como", "quanto", "quero", "preciso", "tem", "você", "voce", "eu", "ele", "ela",
            "tudo", "bem", "preço", "preco", "mesa", "reserva", "falar", "português", "portugues", "entende",
            "posso", "por favor", "bom dia", "muito"
        ),
        "vi" to setOf(
            "không", "khong", "có", "co", "của", "cua", "và", "va", "là", "la", "tôi", "toi", "bạn", "ban",
            "xin", "chào", "chao", "cảm", "cam", "ơn", "on", "bao", "nhiêu", "nhieu", "ở", "đâu", "dau",
            "khi", "nào", "nao", "thế", "này", "nay", "đó", "do", "muốn", "muon", "cần", "can", "cảm ơn",
            "xin chào", "tôi muốn", "bao nhiêu", "không có"
        ),
        "id" to setOf(
            "yang", "dan", "di", "ke", "dari", "untuk", "dengan", "tidak", "ini", "itu", "ada", "saya",
            "kamu", "anda", "mau", "bisa", "apa", "siapa", "bagaimana", "kapan", "dimana", "terima", "kasih",
            "selamat", "pagi", "siang", "malam", "harga", "berapa", "tolong", "maaf", "ya", "terima kasih",
            "selamat pagi", "berapa harga"
        ),
        "nl" to setOf(
            "de", "het", "een", "en", "van", "in", "is", "dat", "op", "te", "met", "voor", "niet", "zijn",
            "ik", "je", "jij", "u", "hij", "zij", "wij", "hoe", "wat", "waar", "wanneer", "waarom", "kan",
            "kun", "kunt", "hebben", "heeft", "graag", "dank", "bedankt", "alsjeblieft", "hallo",
            "goedemorgen", "goedemiddag", "goedenavond", "ja", "nee", "hoeveel", "kost", "prijs", "tafel",
            "reservering", "dank u", "goedemorgen"
        ),
        "ms" to setOf(
            "yang", "dan", "di", "ke", "dari", "untuk", "dengan", "tidak", "ini", "itu", "ada", "saya",
            "awak", "anda", "mahu", "boleh", "apa", "siapa", "bagaimana", "bila", "mana", "terima", "kasih",
            "selamat", "pagi", "petang", "malam", "harga", "berapa", "tolong", "maaf", "ya", "terima kasih"
        )
    )

    /** 고유 철자 — 언어별 가중치(한 글자라도 나오면 강한 증거) */
    private val CHAR_CLUES: Map<Char, Map<String, Int>> = buildMap {
        fun put(lang: String, vararg chars: Char, weight: Int) {
            for (c in chars) {
                val cur = get(c) ?: emptyMap()
                put(c, cur + (lang to weight))
            }
        }
        put("de", 'ä', 'ö', 'ü', 'ß', weight = 5)
        put("es", 'ñ', '¿', '¡', weight = 6)
        put("es", 'á', 'é', 'í', 'ó', 'ú', weight = 1)
        put("pt", 'ã', 'õ', weight = 6)
        put("pt", 'ç', 'ê', 'ô', 'â', 'á', 'é', 'í', 'ó', 'ú', weight = 1)
        put("fr", 'è', 'ê', 'à', 'â', 'ç', 'œ', 'ë', 'ï', 'î', 'ô', 'ù', weight = 2)
        put("fr", 'é', weight = 1)
        put("it", 'ì', 'ò', 'ù', weight = 3)
        put("it", 'à', 'è', 'é', weight = 1)
        // 베트남어 고유 철자 — 매우 강한 증거
        put("vi", 'ă', 'â', 'đ', 'ơ', 'ư', 'ạ', 'ả', 'ấ', 'ầ', 'ẩ', 'ẫ', 'ậ', 'ắ', 'ằ', 'ẳ', 'ẵ', 'ặ',
            'ẹ', 'ẻ', 'ẽ', 'ế', 'ề', 'ể', 'ễ', 'ệ', 'ỉ', 'ị', 'ọ', 'ỏ', 'ố', 'ồ', 'ổ', 'ỗ', 'ộ',
            'ớ', 'ờ', 'ở', 'ỡ', 'ợ', 'ụ', 'ủ', 'ứ', 'ừ', 'ử', 'ữ', 'ự', 'ỳ', 'ỷ', 'ỹ', 'ỵ', weight = 6)
    }

    private val TOKEN_SPLIT = Regex("[^\\p{L}]+")

    fun normalizeCode(raw: String?): String {
        val lower = raw?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-').orEmpty()
        if (lower == "ko" || lower == "ko-kr" || lower == "korean") return "ko"
        val strict = LangRegistry.normalizeStrict(raw) ?: return ""
        if (strict == "ko") return "ko"
        val base = LangRegistry.baseCode(strict).lowercase(Locale.ROOT)
        if (base == "ko") return "ko"
        return if (strict in LangRegistry.AUTO_DETECT_CODES) strict else base
    }

    private fun isHangul(c: Char): Boolean = c in '가'..'힣' || c in 'ㄱ'..'ㅎ' || c in 'ㅏ'..'ㅣ'
    private fun isKana(c: Char): Boolean = KanaHangulV186.isKana(c)
    private fun isHan(c: Char): Boolean = c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' || c == '\u3005'
    private fun isCyrillic(c: Char): Boolean = c in '\u0400'..'\u04FF'
    private fun isArabic(c: Char): Boolean = c in '\u0600'..'\u06FF'
    private fun isThai(c: Char): Boolean = c in '\u0E00'..'\u0E7F'
    private fun isDevanagari(c: Char): Boolean = c in '\u0900'..'\u097F'
    private fun isLatin(c: Char): Boolean = c in 'A'..'Z' || c in 'a'..'z' || c in '\u00C0'..'\u024F' || c in '\u1E00'..'\u1EFF'

    fun detect(raw: String?): Detection {
        val text = raw?.trim().orEmpty()
        if (text.isBlank()) return Detection("", 0, 0, false)
        var hangul = 0; var kana = 0; var han = 0; var cyr = 0; var ara = 0; var thai = 0; var dev = 0; var latin = 0
        for (c in text) {
            when {
                isHangul(c) -> hangul++
                isKana(c) -> kana++
                isHan(c) -> han++
                isCyrillic(c) -> cyr++
                isArabic(c) -> ara++
                isThai(c) -> thai++
                isDevanagari(c) -> dev++
                isLatin(c) -> latin++
            }
        }
        val total = hangul + kana + han + cyr + ara + thai + dev + latin
        if (total == 0) return Detection("", 0, 0, false)
        // 한국어(한글)가 들어 있으면 절대 다른 언어로 덮지 않는다 — 자동인식이 내 말 한국어를 외국어로 오갱신하는 것 방지
        if (hangul > 0 && hangul * 2 >= latin && hangul >= kana + han) {
            return Detection("ko", 100, 100, false)
        }
        if (kana > 0) return Detection("ja", 95, 60, false)
        if (han > 0 && latin * 2 < han + kana) return Detection("zh", 85, 50, false)
        if (cyr > 0 && cyr >= latin) return Detection("ru", 90, 50, false)
        if (ara > 0 && ara >= latin) return Detection("ar", 90, 50, false)
        if (thai > 0 && thai >= latin) return Detection("th", 90, 50, false)
        if (dev > 0 && dev >= latin) return Detection("hi", 90, 50, false)
        if (latin == 0) return Detection("", 0, 0, false)

        val lower = text.lowercase(Locale.ROOT)
        val scores = HashMap<String, Int>()
        for (lang in LATIN_LANGS) scores[lang] = 0
        // 철자 가중치 — 반복 등장해도 한 언어당 최대 +10 으로 캡
        val charScores = HashMap<String, Int>()
        for (c in lower) {
            val map = CHAR_CLUES[c] ?: continue
            for ((lang, w) in map) {
                if (scores.containsKey(lang)) {
                    val cur = charScores[lang] ?: 0
                    if (cur < 10) charScores[lang] = cur + w
                }
            }
        }
        for ((lang, w) in charScores) scores[lang] = (scores[lang] ?: 0) + minOf(w, 10)

        // 어휘 점수 — 토큰 + 두 단어 표현
        val tokens = lower.split(TOKEN_SPLIT).filter { it.isNotBlank() }
        val tokenSet = tokens.toSet()
        for (lang in LATIN_LANGS) {
            val words = WORDS[lang] ?: continue
            var s = scores[lang] ?: 0
            var hits = 0
            for (w in words) {
                if (w.contains(' ')) {
                    if (lower.contains(w)) { s += 2; hits++ }
                } else if (w in tokenSet) {
                    // 1~2글자 흔한 토큰은 약하게, 3글자 이상은 강하게
                    s += if (w.length <= 2) 1 else 2
                    hits++
                }
            }
            // 같은 단어 반복은 한 번만 셈(토큰 집합 기준) · 히트가 0 이면 철자 점수만 남긴다
            scores[lang] = if (hits == 0) (charScores[lang] ?: 0) else s
        }
        val sorted = scores.entries.sortedByDescending { it.value }
        val best = sorted.firstOrNull() ?: return Detection("", 0, 0, true)
        val second = sorted.getOrNull(1)?.value ?: 0
        val margin = best.value - second
        if (best.value < 2) {
            // 근거 부족 — 경량 보강 판별로 넘긴다
            return Detection("", best.value, margin, true)
        }
        if (best.value <= 4 && margin < 2) {
            // 1·2위가 팽팽하면 단정하지 않고 보강 판별을 요청한다
            return Detection("", best.value, margin, true)
        }
        return Detection(best.key, best.value, margin, best.value < 4 || margin < 3)
    }

    /** 경량 보강 판별 요청(:generateContent) — ISO 코드 한 개만 답하게 한다 */
    fun buildRefineRequestJson(text: String): String {
        val prompt = "Identify the language of the text below. Reply with ONLY its ISO 639-1 code " +
            "(for example: de, es, en, it, fr, pt, vi, id, nl, ms, ja, zh, ru, ar, th, hi, ko). " +
            "No punctuation, no explanation. If the text is Korean, reply ko.\n\n${text.take(600)}"
        return "{\"contents\":[{\"parts\":[{\"text\":${MiniJson.quote(prompt)}}]}]," +
            "\"generationConfig\":{\"temperature\":0,\"maxOutputTokens\":8}}"
    }

    /** 경량 판별 응답 JSON → 지원 언어 코드(모르면 "") */
    fun parseRefineCode(responseJson: String): String {
        val root = runCatching { MiniJson.parseObject(responseJson) }.getOrNull() ?: return ""
        val cands = root["candidates"] as? List<*> ?: return ""
        val first = cands.firstOrNull().asMap() ?: return ""
        val parts = first["content"].asMap()?.get("parts") as? List<*> ?: return ""
        val raw = parts.firstOrNull().asMap()?.str("text").orEmpty().trim()
        if (raw.isBlank()) return ""
        val token = Regex("[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,4})?").find(raw)?.value ?: return ""
        return normalizeCode(token)
    }

    /** 감지 결과를 기존 autoDetectedLang 에 반영 — 빈 값·ko 는 기존 유지 */
    fun apply(current: String, detection: Detection): String =
        if (detection.applicable) detection.code else current

    fun displayName(code: String): String = LangRegistry.label(code)
}

/**
 * ② `v1.8.7-LIVE-HANGUL-PRON-NO-KANJI-AND-FIT-01` — 전 언어 순수 한글 발음 + 1줄/균형 2줄 레이아웃.
 */
object PronHangulV187 {

    private val HANGUL = Regex("[가-힣]")
    private val ALLOWED_PUNCT = " .,!?~…·-'\u2019\u201C\u201D\u2018()[]:;\""

    fun isHangulSyllable(c: Char): Boolean = c in '가'..'힣'

    /** 한자·가나·라틴 잔여 문자 수(한글 음절은 제외) */
    fun foreignResidueCount(text: String): Int {
        var n = 0
        for (c in text) {
            when {
                isHangulSyllable(c) -> {}
                c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' || c == '\u3005' || c == '\u3006' -> n++
                KanaHangulV186.isKana(c) -> n++
                c in 'A'..'Z' || c in 'a'..'z' || c in '\u00C0'..'\u024F' || c in '\uFF21'..'\uFF3A' || c in '\uFF41'..'\uFF5A' -> n++
                c in '\u0400'..'\u04FF' || c in '\u0600'..'\u06FF' || c in '\u0E00'..'\u0E7F' || c in '\u0900'..'\u097F' -> n++
            }
        }
        return n
    }

    fun hasForeignResidue(text: String): Boolean = foreignResidueCount(text) > 0

    /**
     * 표시 전 필터 — 한글 음절·공백·기본 문장부호만 남긴다(한자·가나·라틴·숫자·기타 문자 제거).
     * 한글이 하나도 없으면 빈 문자열(발음 줄에 원문이 새지 않게).
     */
    fun pureHangul(raw: String?): String {
        val s = raw?.replace(Regex("[\\r\\n\\t]+"), " ")?.trim().orEmpty()
        if (s.isEmpty()) return ""
        val out = StringBuilder(s.length)
        for (c in s) {
            when {
                isHangulSyllable(c) -> out.append(c)
                c.isWhitespace() -> out.append(' ')
                ALLOWED_PUNCT.indexOf(c) >= 0 && c != ' ' -> out.append(c)
                else -> {} // 한자·가나·라틴·숫자 등은 버린다
            }
        }
        var cleaned = out.toString().replace(Regex("\\s+"), " ").trim()
        cleaned = cleaned.replace(Regex("\\s+([.,!?~…·:;])"), "$1")
        if (cleaned.none { isHangulSyllable(it) }) return ""
        // 문장부호만 남는 앞/뒤는 다듬는다
        cleaned = cleaned.trim { it !in '가'..'힣' && it != '…' }
        if (cleaned.none { isHangulSyllable(it) }) return ""
        return cleaned
    }

    /** 보강 호출이 필요한가 — ko 가 아니고 발음을 즉시 만들 수 없을 때 */
    fun needsHint(text: String, lang: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        val base = LangRegistry.baseCode(lang).lowercase(Locale.ROOT).substringBefore('-')
        if (base == "ko" || base.isEmpty()) return false
        if (base == "ja") return KanaHangulV186.containsKanji(t)
        return true
    }

    /** 보강 없이 즉시 만들 수 있는 발음 — 일본어 가나만(한자가 있으면 보강 전까지 빈 값 — 부분 독음 금지) */
    fun instantReading(text: String, lang: String): String {
        val base = LangRegistry.baseCode(lang).lowercase(Locale.ROOT).substringBefore('-')
        if (base != "ja") return ""
        if (KanaHangulV186.containsKanji(text)) return ""
        val converted = KanaHangulV186.transcribe(text)
        return pureHangul(converted)
    }

    /** 전 언어 공통 한글 발음 보강 요청(:generateContent) — 출력은 순수 한글만 */
    fun buildPronRequestJson(text: String, lang: String): String {
        val name = LangRegistry.promptName(lang).ifBlank { lang.uppercase(Locale.ROOT) }
        val prompt = "You are a pronunciation guide. Write ONLY how a Korean speaker pronounces this $name sentence aloud, " +
            "using Hangul syllables. Read the sentence in its original language and transcribe its pronunciation in Hangul only. " +
            "Output ONLY Hangul syllables, spaces, and basic punctuation (.,!?~). " +
            "NEVER output Chinese characters (hanzi or kanji), kana, Latin letters, romaji, digits, quotes, or any explanation.\n\n$text"
        return "{\"contents\":[{\"parts\":[{\"text\":${MiniJson.quote(prompt)}}]}]," +
            "\"generationConfig\":{\"temperature\":0,\"maxOutputTokens\":160}}"
    }

    /** 보강 응답 JSON → 순수 한글 발음(필터 통과분만). 실패·잔여 문자는 빈 문자열 */
    fun parsePronResponse(responseJson: String): String {
        val root = runCatching { MiniJson.parseObject(responseJson) }.getOrNull() ?: return ""
        val cands = root["candidates"] as? List<*> ?: return ""
        val first = cands.firstOrNull().asMap() ?: return ""
        val parts = first["content"].asMap()?.get("parts") as? List<*> ?: return ""
        val raw = parts.firstOrNull().asMap()?.str("text").orEmpty()
        if (raw.isBlank()) return ""
        val pure = pureHangul(raw)
        if (pure.isBlank()) return ""
        return HangulPronunciation.normalize(pure)
    }

    data class PronLayout(val lines: List<String>, val fontPx: Float, val oneLine: Boolean)

    /**
     * 안경 MY_PRON 한글 발음 줄 레이아웃 —
     *  · 1줄에 들어가면 자동 글자 축소([minFontPx] 하한 유지)로 1줄
     *  · 그 이상이면 어절(공백) 기준 균형 2줄
     *  · 한글·공백·문장부호 외 글자는 표시 전 필터로 먼저 제거
     */
    fun layout(
        raw: String,
        maxWidthPx: Float,
        baseFontPx: Float,
        minFontPx: Float = baseFontPx * 0.80f
    ): PronLayout {
        val text = pureHangul(raw)
        if (text.isBlank() || maxWidthPx <= 0f) return PronLayout(emptyList(), baseFontPx, true)
        val lo = minFontPx.coerceAtMost(baseFontPx).coerceAtLeast(8f)
        // 1) 기준 크기에서 한 줄에 들어가면 그대로
        if (TextMetrics.widthPx(text, baseFontPx) <= maxWidthPx) {
            return PronLayout(listOf(text), baseFontPx, true)
        }
        // 2) 가독 하한까지 줄여 가며 1줄 시도
        var f = baseFontPx - 1f
        while (f >= lo - 0.001f) {
            if (TextMetrics.widthPx(text, f) <= maxWidthPx) return PronLayout(listOf(text), f, true)
            f -= 1f
        }
        // 3) 어절 기준 균형 2줄 — 두 줄이 폭 안에 들어오는 가장 큰 글자 크기(하한 이상)
        var twoFont = lo
        var ff = baseFontPx
        while (ff >= lo - 0.001f) {
            val lines = balancedTwoLines(text, ff)
            if (lines.size == 2 && lines.all { TextMetrics.widthPx(it, ff) <= maxWidthPx }) {
                twoFont = ff
                return PronLayout(lines, twoFont, false)
            }
            ff -= 1f
        }
        return PronLayout(balancedTwoLines(text, twoFont), twoFont, false)
    }

    /** 어절(공백) 기준 균형 2줄 — 두 줄의 최대 폭이 가장 작아지는 분할(동률이면 글자 수가 비슷한 쪽) */
    fun balancedTwoLines(text: String, fontPx: Float): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        val words = t.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2) {
            // 공백이 없으면 음절(그래핌) 중간에서 나눈다
            val g = TextMetrics.graphemes(t)
            if (g.size < 2) return listOf(t)
            val mid = g.size / 2
            return listOf(g.subList(0, mid).joinToString("").trim(), g.subList(mid, g.size).joinToString("").trim())
        }
        var bestSplit = 1
        var bestCost = Float.MAX_VALUE
        var bestBalance = Int.MAX_VALUE
        for (k in 1 until words.size) {
            val left = words.subList(0, k).joinToString(" ")
            val right = words.subList(k, words.size).joinToString(" ")
            val cost = max(TextMetrics.widthPx(left, fontPx), TextMetrics.widthPx(right, fontPx))
            val balance = kotlin.math.abs(left.length - right.length)
            if (cost < bestCost - 0.01f || (kotlin.math.abs(cost - bestCost) <= 0.01f && balance < bestBalance)) {
                bestCost = cost; bestBalance = balance; bestSplit = k
            }
        }
        return listOf(
            words.subList(0, bestSplit).joinToString(" "),
            words.subList(bestSplit, words.size).joinToString(" ")
        )
    }
}

/**
 * ④ `v1.8.7-GLASSES-GREEN-RECT-DEEP-DIFF-01` — 안경 녹색 사각형 원인 비교용 진단 모드(폰 설정에서 켜고 끈다).
 *  · `info`   — 안경 화면 위에 실제 런타임 값 한 줄(밝기·flags·layerType·format·HW·발광 비율)
 *  · `bitmap` — Balni 내비처럼 화면 전체를 `drawBitmap`(검정 1×1 비트맵)으로 먼저 덮은 뒤 그림(D14 A/B)
 *  · `dense`  — 화면 45% 를 밝은 녹색 바로 채운 패턴(D16 콘텐츠 밀도 A/B)
 */
object HudDiagV187 {
    const val MODE_OFF = "off"
    const val MODE_INFO = "info"
    const val MODE_BITMAP = "bitmap"
    const val MODE_DENSE = "dense"
    val MODES = listOf(MODE_OFF, MODE_INFO, MODE_BITMAP, MODE_DENSE)
    const val DEFAULT_MODE = MODE_OFF

    fun normalize(mode: String?): String {
        val m = mode?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (m in MODES) m else DEFAULT_MODE
    }

    fun label(mode: String?): String = when (normalize(mode)) {
        MODE_INFO -> "진단 줄"
        MODE_BITMAP -> "검정 비트맵"
        MODE_DENSE -> "밝은 패턴"
        else -> "끄기"
    }

    fun note(): String =
        "안경 녹색 사각형 원인 비교용입니다. '진단 줄'은 실제 화면 밝기·flags·layerType·format 값, " +
            "'검정 비트맵'은 내비처럼 drawBitmap 경로로 한 번 더 덮기, '밝은 패턴'은 화면 45%를 밝은 바로 채우는 A/B 입니다. 평소엔 끄기."

    fun showInfo(mode: String?): Boolean = normalize(mode) == MODE_INFO
    fun useBlackBitmap(mode: String?): Boolean = normalize(mode) == MODE_BITMAP
    fun useDensePattern(mode: String?): Boolean = normalize(mode) == MODE_DENSE

    /** 안경 화면 위 진단 한 줄(짧게 · 11px) */
    fun formatLine(
        screenBrightness: Float,
        targetBrightness: Float,
        windowFlags: Int,
        viewLayerType: Int,
        decorFormat: Int,
        hardwareAccelerated: Boolean,
        litRatioPct: Int,
        screenWidth: Int,
        screenHeight: Int
    ): String {
        val br = if (screenBrightness.isFinite()) String.format(Locale.US, "%.2f", screenBrightness) else "none"
        val tg = if (targetBrightness.isFinite()) String.format(Locale.US, "%.2f", targetBrightness) else "-"
        val lit = if (litRatioPct in 0..100) "$litRatioPct%" else "-"
        return "br=$br/$tg f=0x${Integer.toHexString(windowFlags)} lt=$viewLayerType fmt=$decorFormat " +
            "hw=${if (hardwareAccelerated) 1 else 0} lit=$lit ${screenWidth}x$screenHeight"
    }
}
