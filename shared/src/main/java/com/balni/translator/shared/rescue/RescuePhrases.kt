package com.balni.translator.shared.rescue

import java.util.Locale

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.asList
import com.balni.translator.shared.asMap
import com.balni.translator.shared.str
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.text.HangulPronunciation

/** v1.4 #14 — 못 알아들었을 때 1탭 복구 문장 1개 (한국어 원문 · 현지어 · 한글 발음) */
data class RescuePhrase(
    val ko: String,
    val text: String,
    val pronunciation: String = ""
)

/** 언어쌍별 복구 문장 4종 묶음 — 로컬(0원)에 남는다. 민감 내용 없음 */
data class RescueSet(
    val targetLang: String,
    val phrases: List<RescuePhrase>
) {
    val isComplete: Boolean get() = phrases.size == 4 && phrases.all { it.text.isNotBlank() }
}

/**
 * 복구 문장 정책 — **0원 · 평소 API 0회**.
 *
 *  · 4문장은 `다시 말해 주세요 · 조금 천천히 말해 주세요 · 여기 써 주세요 · 알겠습니다`.
 *  · 자주 쓰는 14개 언어는 **내장 번역**을 바로 쓴다(API 호출 0).
 *  · 내장이 없는 언어쌍은 언어쌍이 바뀔 때만 Gemini 텍스트 1콜로 만들어 로컬 캐시(`Prefs`)에 남긴다.
 *  · 결과 카드의 `⚠ 못 알아들었어요` 보조 버튼으로만 진입 — 추천 답변 대기(REPLY_WAIT) 중에는 폰이 비활성한다.
 */
object RescuePhrasePolicy {

    const val COUNT = 4
    const val MAX_PRON_CHARS = 80

    val KO_SOURCES: List<String> = listOf(
        "다시 말해 주세요",
        "조금 천천히 말해 주세요",
        "여기 써 주세요",
        "알겠습니다"
    )

    /** 내장 번역 — (현지어 문장, 한글 발음) */
    private val BUILTIN: Map<String, List<Pair<String, String>>> = mapOf(
        "en" to listOf(
            "Could you say that again, please?" to "쿠드 유 세이 댓 어게인, 플리즈?",
            "A little more slowly, please." to "어 리틀 모어 슬로울리, 플리즈",
            "Could you write it here, please?" to "쿠드 유 라이트 잇 히어, 플리즈?",
            "I understand, thank you." to "아 아이 언더스탠드, 땡큐"
        ),
        "ja" to listOf(
            "もう一度お願いします" to "모오 이치도 오네가이시마스",
            "もう少しゆっくりお願いします" to "모오 스코시 윳쿠리 오네가이시마스",
            "ここに書いてください" to "코코니 카이테 쿠다사이",
            "わかりました" to "와카리마시타"
        ),
        "zh" to listOf(
            "请再说一遍" to "칭 짜이 슈어 이 삔",
            "请说慢一点" to "칭 슈어 만 이 뎬",
            "请写在这里" to "칭 셰 짜이 쩌 리",
            "我知道了" to "워 즈따오 러"
        ),
        "zh-tw" to listOf(
            "請再說一遍" to "칭 짜이 슈어 이 삔",
            "請說慢一點" to "칭 슈어 만 이 뎬",
            "請寫在這裡" to "칭 셰 짜이 쩌 리",
            "我知道了" to "워 즈따오 러"
        ),
        "th" to listOf(
            "กรุณาพูดอีกครั้ง" to "꾸나 푸드 익 크랑",
            "กรุณาพูดช้าลงหน่อย" to "꾸나 푸드 차 롱 너이",
            "กรุณาเขียนที่นี่" to "꾸나 키안 티 니",
            "เข้าใจแล้ว" to "카오짜이 레오"
        ),
        "vi" to listOf(
            "Xin nói lại lần nữa" to "씬 노이 라이 런 느어",
            "Xin nói chậm hơn một chút" to "씬 노이 짬 헌 못 춧",
            "Xin viết ở đây" to "씬 비엣 어 더이",
            "Tôi hiểu rồi" to "또이 히우 로이"
        ),
        "id" to listOf(
            "Tolong ulangi lagi" to "똘롱 울랑이 라기",
            "Tolong bicara lebih lambat" to "똘롱 비짜라 르비 라밧",
            "Tolong tulis di sini" to "똘롱 뚤리스 디 시니",
            "Saya mengerti" to "사야 멍어르띠"
        ),
        "fr" to listOf(
            "Pouvez-vous répéter, s'il vous plaît ?" to "푸베 부 레페테, 실 부 플레?",
            "Un peu plus lentement, s'il vous plaît." to "앙 푸 플뤼 러트망, 실 부 플레",
            "Pouvez-vous l'écrire ici, s'il vous plaît ?" to "푸베 부 레크리르 이시, 실 부 플레?",
            "Je comprends, merci." to "쥬 콩프랑, 메르시"
        ),
        "de" to listOf(
            "Könnten Sie das bitte wiederholen?" to "쾨넨 지 다스 비테 비더홀렌?",
            "Bitte etwas langsamer." to "비테 에트바스 랑자머",
            "Könnten Sie es hier aufschreiben?" to "쾨넨 지 에스 히어 아우프슈라이벤?",
            "Verstanden, danke." to "페어슈탄덴, 당케"
        ),
        "es" to listOf(
            "¿Puede repetirlo, por favor?" to "푸에데 레뻬티를로, 뽀르 파보르?",
            "Un poco más despacio, por favor." to "운 뽀꼬 마스 데스빠시오, 뽀르 파보르",
            "¿Puede escribirlo aquí, por favor?" to "푸에데 에스끄리비를로 아끼, 뽀르 파보르?",
            "Entendido, gracias." to "엔텐디도, 그라시아스"
        ),
        "it" to listOf(
            "Può ripetere, per favore?" to "푸오 리페테레, 페르 파보레?",
            "Un po' più lentamente, per favore." to "운 포 뿌 렌타멘테, 페르 파보레",
            "Può scriverlo qui, per favore?" to "푸오 스크리베를로 퀴, 페르 파보레?",
            "Ho capito, grazie." to "오 카피토, 그라치에"
        ),
        "pt" to listOf(
            "Pode repetir, por favor?" to "뽀지 헤뻬치르, 뽀르 파보르?",
            "Um pouco mais devagar, por favor." to "움 뽀꾸 마이스 데바가르, 뽀르 파보르",
            "Pode escrever aqui, por favor?" to "뽀지 에스크레베르 아퀴, 뽀르 파보르?",
            "Entendi, obrigado." to "엔텐지, 오브리가두"
        ),
        "ru" to listOf(
            "Повторите, пожалуйста." to "파프또리쩨, 빠좔루스따",
            "Говорите немного медленнее, пожалуйста." to "가바리쩨 니므노가 메들렌녜예, 빠좔루스따",
            "Напишите это здесь, пожалуйста." to "나삐쉬쩨 에따 즈데스, 빠좔루스따",
            "Понял, спасибо." to "뻐냘, 스빠시바"
        ),
        "hi" to listOf(
            "कृपया फिर से कहिए" to "끄리뺘 피르 세 까히예",
            "कृपया थोड़ा धीरे बोलिए" to "끄리뺘 토라 디레 볼리예",
            "कृपया यहाँ लिखिए" to "끄리뺘 야하̃ 리키예",
            "समझ गया, धन्यवाद" to "삼즈 가야, 단야바드"
        ),
        "nl" to listOf(
            "Kunt u dat alstublieft herhalen?" to "퀸트 위 닷 알스트뷔블리프트 헤어할런?",
            "Kunt u iets langzamer praten?" to "퀸트 위 이츠 랑자머 프라턴?",
            "Kunt u het hier opschrijven?" to "퀸트 위 헛 히어 옵스크라이번?",
            "Ik begrijp het, dank u." to "익 버그레이프 헛, 당크 위"
        ),
        "ms" to listOf(
            "Boleh tolong ulang?" to "볼레 똘롱 울랑?",
            "Boleh cakap lebih perlahan?" to "볼레 차칵 르비 펄라한?",
            "Boleh tulis di sini?" to "볼레 뚤리스 디 시니?",
            "Saya faham, terima kasih." to "사야 파함, 터리마 카시"
        ),
        "yue" to listOf(
            "請你再講一次" to "칭 네이 짜이 꽁 얏 치",
            "請你講慢啲" to "칭 네이 꽁 만 디",
            "請你寫喺呢度" to "칭 네이 세 하이 니 도우",
            "我明白喇" to "응오 밍 빠익 라"
        ),
        "ar" to listOf(
            "من فضلك قل ذلك مرة أخرى" to "민 파들락 꼴 딸리카 마라 우크라",
            "من فضلك تكلم ببطء أكثر" to "민 파들락 타깔람 비불 아크타르",
            "من فضلك اكتبها هنا" to "민 파드라크 옥툽하 후나",
            "فهمت، شكراً" to "파힘투 슈크란"
        )
    )

    private fun builtinKey(lang: String): String {
        val strict = com.balni.translator.shared.lang.LangRegistry.normalizeStrict(lang)
        return if (strict != null) com.balni.translator.shared.lang.LangRegistry.baseCode(strict)
        else lang.trim().lowercase(java.util.Locale.ROOT)
    }

    fun builtin(lang: String): RescueSet? {
        val key = builtinKey(lang)
        val rows = BUILTIN[key] ?: return null
        return RescueSet(
            targetLang = key,
            phrases = KO_SOURCES.mapIndexed { i, ko ->
                RescuePhrase(ko = ko, text = rows[i].first, pronunciation = rows[i].second)
            }
        )
    }

    fun builtinLangs(): List<String> = BUILTIN.keys.toList()

    // ── 언어쌍별 로컬 캐시 ──────────────────────────────────────────

    fun encodeCache(sets: Map<String, RescueSet>): String {
        val sb = StringBuilder(512)
        sb.append('{')
        var first = true
        for ((lang, set) in sets) {
            if (!first) sb.append(',')
            first = false
            sb.append(MiniJson.quote(lang)).append(":[")
            set.phrases.forEachIndexed { i, p ->
                if (i > 0) sb.append(',')
                sb.append('{')
                sb.append("\"ko\":").append(MiniJson.quote(p.ko)).append(',')
                sb.append("\"text\":").append(MiniJson.quote(p.text)).append(',')
                sb.append("\"pron\":").append(MiniJson.quote(p.pronunciation))
                sb.append('}')
            }
            sb.append(']')
        }
        sb.append('}')
        return sb.toString()
    }

    fun decodeCache(json: String?): Map<String, RescueSet> {
        if (json.isNullOrBlank()) return emptyMap()
        val root = runCatching { MiniJson.parseObject(json) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, RescueSet>()
        for ((lang, value) in root) {
            val list = ArrayList<RescuePhrase>()
            for (node in value.asList()) {
                val m = node.asMap() ?: continue
                val text = m.str("text").trim()
                if (text.isBlank()) continue
                list.add(
                    RescuePhrase(
                        ko = m.str("ko").trim().ifBlank { KO_SOURCES.getOrNull(list.size).orEmpty() },
                        text = text,
                        pronunciation = HangulPronunciation.normalize(m.str("pron")).take(MAX_PRON_CHARS)
                    )
                )
            }
            if (list.size == COUNT) out[lang.lowercase(Locale.ROOT)] = RescueSet(lang.lowercase(Locale.ROOT), list)
        }
        return out
    }

    fun lookup(lang: String, cache: Map<String, RescueSet>): RescueSet? =
        builtin(lang) ?: cache[lang.lowercase(Locale.ROOT)] ?: cache[builtinKey(lang)]

    // ── Gemini 1콜(내장이 없는 언어쌍만) ────────────────────────────

    const val MAX_OUTPUT_TOKENS = 450
    const val TEMPERATURE = 0.2

    val SYSTEM_PROMPT = """
You prepare four short rescue phrases for a Korean traveler whose smart-glasses translation app could not understand the other person.
The other person's language is the TARGET language in the user message. Write everything in that target language.
Keep each phrase short, polite and easy to say. These are the four fixed meanings (in order):
1. 다시 말해 주세요 — "Could you say that again, please?"
2. 조금 천천히 말해 주세요 — "A little more slowly, please."
3. 여기 써 주세요 — "Could you write it here, please?"
4. 알겠습니다 — "I understand, thank you."
For each phrase return text (target language) and pronunciation_hangul (how a Korean speaker reads it aloud, Hangul syllables only, no Latin letters).
Output ONLY JSON matching the given schema. No commentary.
""".trim()

    fun targetLangName(code: String): String = GeminiProtocol.targetLanguageName(code)

    fun responseSchema(): String =
        "{\"type\":\"OBJECT\",\"properties\":{\"phrases\":{\"type\":\"ARRAY\",\"items\":{\"type\":\"OBJECT\",\"properties\":{" +
            "\"text\":{\"type\":\"STRING\"},\"pronunciation_hangul\":{\"type\":\"STRING\"}" +
            "},\"propertyOrdering\":[\"text\",\"pronunciation_hangul\"]}}" +
            "},\"propertyOrdering\":[\"phrases\"]}"

    fun buildBody(targetLang: String, model: String = GeminiModelPolicy.DEFAULT_MODEL): String {
        val sb = StringBuilder(1024)
        sb.append("{\"systemInstruction\":{\"parts\":[{\"text\":").append(MiniJson.quote(SYSTEM_PROMPT)).append("}]},")
        sb.append("\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":")
        sb.append(MiniJson.quote("Write the four rescue phrases in " + targetLangName(targetLang) + " (" + targetLang.lowercase(Locale.ROOT) + ")."))
        sb.append("}]}],")
        sb.append("\"generationConfig\":{\"temperature\":").append(TEMPERATURE)
        sb.append(",\"maxOutputTokens\":").append(MAX_OUTPUT_TOKENS)
        sb.append(",\"responseMimeType\":\"application/json\",\"responseSchema\":").append(responseSchema()).append("}}")
        return sb.toString()
    }

    /** 응답 JSON → [RescueSet]. SAFETY 차단·빈 응답·4개 미만이면 null */
    fun parseResponse(responseJson: String, targetLang: String): RescueSet? {
        val root = runCatching { MiniJson.parseObject(responseJson) }.getOrNull() ?: return null
        val promptBlock = root["promptFeedback"].asMap()?.str("blockReason").orEmpty().trim()
        val first = root["candidates"].asList().firstOrNull().asMap()
        val finish = first?.str("finishReason").orEmpty().trim().uppercase(Locale.ROOT)
        if (promptBlock.isNotBlank() || finish in GeminiProtocol.BLOCKED_FINISH_REASONS) return null
        val text = GeminiProtocol.extractCandidateText(responseJson) ?: return null
        val cleaned = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val map = runCatching { MiniJson.parseObject(cleaned.substring(start, end + 1)) }.getOrNull() ?: return null
        val phrases = ArrayList<RescuePhrase>()
        for (node in map["phrases"].asList()) {
            val m = node.asMap() ?: continue
            val t = m.str("text").trim()
            if (t.isBlank()) continue
            val ko = KO_SOURCES.getOrNull(phrases.size).orEmpty()
            val pron = HangulPronunciation.normalize(m.str("pronunciation_hangul")).take(MAX_PRON_CHARS)
            phrases.add(RescuePhrase(ko = ko, text = t.take(140), pronunciation = pron))
            if (phrases.size == COUNT) break
        }
        if (phrases.size != COUNT) return null
        return RescueSet(targetLang.lowercase(Locale.ROOT), phrases)
    }
}
