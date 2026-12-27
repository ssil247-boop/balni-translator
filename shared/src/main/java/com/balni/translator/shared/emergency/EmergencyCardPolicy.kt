package com.balni.translator.shared.emergency

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.lang.LangRegistry
import java.util.Locale

/** 한 국가의 응급 번호 안내 */
data class EmergencyNumbers(
    val code: String,
    val nameKo: String,
    val lang: String,
    val general: String,
    val police: String = "",
    val ambulance: String = "",
    val fire: String = "",
    val extra: List<Pair<String, String>> = emptyList(),
    val note: String = ""
) {
    /** 원탭 다이얼 목록 — (라벨, 번호) */
    fun dials(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        out.add("통합 응급" to general)
        if (police.isNotBlank() && police != general) out.add("경찰" to police)
        if (ambulance.isNotBlank() && ambulance != general) out.add("구급" to ambulance)
        if (fire.isNotBlank() && fire != general) out.add("소방" to fire)
        for ((label, num) in extra) if (num.isNotBlank()) out.add(label to num)
        return out
    }
}

/** 응급 카드에 보여 줄 의료 정보 (로컬 전용 · 오프라인) */
data class MedicalCard(
    val bloodType: String = "",
    val allergies: String = "",
    val medications: String = "",
    val conditions: String = "",
    val insurance: String = "",
    val emergencyContact: String = ""
) {
    val isEmpty: Boolean
        get() = listOf(bloodType, allergies, medications, conditions, insurance, emergencyContact).all { it.isBlank() }

    fun lines(): List<String> = lines(null)

    /** v1.7.2-MEDICAL-CARD-BILINGUAL-01: 현지 의사·약사가 읽을 수 있게 영어(＋현지어) 병기 */
    fun lines(lang: String?): List<String> {
        val local = localLabels(lang)
        fun row(ko: String, en: String, idx: Int, v: String): String {
            val l = local.getOrNull(idx)
            return when {
                !l.isNullOrBlank() && l != en -> "$ko / $l / $en: $v"
                else -> "$ko / $en: $v"
            }
        }
        return buildList {
            if (bloodType.isNotBlank()) add(row("혈액형", "Blood type", 0, bloodType))
            if (allergies.isNotBlank()) add(row("알레르기", "Allergies", 1, allergies))
            if (medications.isNotBlank()) add(row("복용 중인 약", "Medications", 2, medications))
            if (conditions.isNotBlank()) add(row("기저질환", "Conditions", 3, conditions))
            if (insurance.isNotBlank()) add(row("보험", "Insurance", 4, insurance))
            if (emergencyContact.isNotBlank()) add(row("비상 연락처", "Emergency contact", 5, emergencyContact))
        }
    }

    companion object Local {
        private val EN = listOf("Blood type", "Allergies", "Medications", "Conditions", "Insurance", "Emergency contact")
        private val JA = listOf("血液型", "アレルギー", "服用中のお薬", "既往歴", "保険", "緊急連絡先")
        private val ZH = listOf("血型", "过敏史", "正在服用的药", "基础疾病", "保险", "紧急联系人")
        private val ES = listOf("Tipo de sangre", "Alergias", "Medicamentos", "Enfermedades", "Seguro", "Contacto de emergencia")
        private val FR = listOf("Groupe sanguin", "Allergies", "Médicaments", "Maladies", "Assurance", "Contact d'urgence")
        private val DE = listOf("Blutgruppe", "Allergien", "Medikamente", "Vorerkrankungen", "Versicherung", "Notfallkontakt")
        private val TH = listOf("กรุ๊ปเลือด", "อาการแพ้", "ยาที่ใช้อยู่", "โรคประจำตัว", "ประกัน", "ผู้ติดต่อฉุกเฉิน")
        private val VI = listOf("Nhóm máu", "Dị ứng", "Thuốc đang dùng", "Bệnh nền", "Bảo hiểm", "Liên hệ khẩn cấp")
        private val AR = listOf("فصيلة الدم", "الحساسية", "الأدوية", "الأمراض", "التأمين", "جهة اتصال الطوارئ")
        private val RU = listOf("Группа крови", "Аллергии", "Лекарства", "Заболевания", "Страховка", "Экстренный контакт")
        private val ID = listOf("Golongan darah", "Alergi", "Obat", "Penyakit", "Asuransi", "Kontak darurat")

        fun localLabels(lang: String?): List<String> {
            val base = LangRegistry.baseCode(lang).lowercase(Locale.ROOT)
            return when (base) {
                "ja" -> JA; "zh" -> ZH; "es" -> ES; "fr" -> FR; "de" -> DE; "th" -> TH; "vi" -> VI
                "ar" -> AR; "ru" -> RU; "id" -> ID; else -> EN
            }
        }
    }
}

/**
 * v1.5-EMERGENCY-CARD-01 — 세계 응급번호 원탭 다이얼 + 알레르기/복용약/보험 180° 카드.
 *
 *  · 국가별 응급번호는 공개된 일반 번호이며, 실제 연결은 현지 통신사·다이얼러 제약을 받을 수 있다(실기기 확인 필요).
 *  · 의료 카드는 로컬(`Prefs.medicalCardJson`)에만 저장 · 오프라인 · 180° 회전 보여주기 카드로 상대에게 보여 준다.
 *  · 현지어 응급 키워드는 [com.balni.translator.shared.text.HangulPronunciation] 확장으로 번역 전 원문에서도 잡는다.
 */
object EmergencyCardPolicy {

    const val TITLE = "응급 카드"
    const val MEDICAL_TITLE = "알레르기 · 복용약 · 보험 카드"
    const val DIAL_BUTTON = "☎ 바로 걸기"
    const val SAFETY_NOTE = "번호는 일반적인 안내이며 실제 연결은 현지 통신사 사정에 따라 다를 수 있습니다. 급하면 112(유럽)·911(미국) 등 통합 응급번호를 누르세요."
    const val NO_CALL_PERMISSION_NOTE = "전화 앱의 다이얼 화면을 엽니다(통화 권한 불필요 — 사용자가 통화 버튼을 누름)."
    const val MEDICAL_WARNING = "알레르기·복용약·보험 정보는 이 휴대폰에만 저장됩니다. 민감정보는 필요한 만큼만 적으세요."

    val COUNTRIES: List<EmergencyNumbers> = listOf(
        EmergencyNumbers("KR", "대한민국", "ko", "112", police = "112", ambulance = "119", fire = "119", extra = listOf("응급의료 상담" to "1339")),
        EmergencyNumbers("US", "미국", "en", "911", police = "911", ambulance = "911", fire = "911", extra = listOf("지역 비응급 안내" to "311")),
        EmergencyNumbers("GB", "영국", "en-GB", "999", police = "999", ambulance = "999", fire = "999", extra = listOf("통합 응급" to "112", "NHS 비응급" to "111")),
        EmergencyNumbers("CA", "캐나다", "en", "911"),
        EmergencyNumbers("AU", "호주", "en", "000", extra = listOf("통합 응급" to "112")),
        EmergencyNumbers("NZ", "뉴질랜드", "en", "111"),
        EmergencyNumbers("CN", "중국", "zh", "110", police = "110", ambulance = "120", fire = "119", extra = listOf("교통사고" to "122", "통합 응급" to "999")),
        EmergencyNumbers("TW", "대만", "zh-tw", "119", police = "110", ambulance = "119", fire = "119"),
        EmergencyNumbers("HK", "홍콩", "yue", "999"),
        EmergencyNumbers("JP", "일본", "ja", "119", police = "110", ambulance = "119", fire = "119"),
        EmergencyNumbers("TH", "태국", "th", "191", police = "191", ambulance = "1669", fire = "199", extra = listOf("관광경찰" to "1155")),
        EmergencyNumbers("VN", "베트남", "vi", "113", police = "113", ambulance = "115", fire = "114"),
        EmergencyNumbers("MY", "말레이시아", "ms", "999", police = "999", ambulance = "999", fire = "994", extra = listOf("통합 응급" to "112")),
        EmergencyNumbers("ID", "인도네시아", "id", "112", police = "110", ambulance = "118", fire = "113"),
        EmergencyNumbers("SG", "싱가포르", "en", "999", police = "999", ambulance = "995", fire = "995"),
        EmergencyNumbers("PH", "필리핀", "en", "911", extra = listOf("교통" to "117")),
        EmergencyNumbers("FR", "프랑스", "fr", "112", police = "17", ambulance = "15", fire = "18", extra = listOf("농인 문자 응급" to "114")),
        EmergencyNumbers("DE", "독일", "de", "112", police = "110", ambulance = "112", fire = "112"),
        EmergencyNumbers("NL", "네덜란드", "nl", "112", police = "112", ambulance = "112", fire = "112", extra = listOf("비응급 경찰" to "0900-8844")),
        EmergencyNumbers("ES", "스페인", "es", "112", police = "112", ambulance = "112", fire = "112"),
        EmergencyNumbers("IT", "이탈리아", "it", "112", police = "113", ambulance = "118", fire = "115"),
        EmergencyNumbers("PT", "포르투갈", "pt", "112"),
        EmergencyNumbers("BR", "브라질", "pt-BR", "190", police = "190", ambulance = "192", fire = "193"),
        EmergencyNumbers("MX", "멕시코", "es-419", "911"),
        EmergencyNumbers("AR", "아르헨티나", "es-419", "911", extra = listOf("구급" to "107", "소방" to "100")),
        EmergencyNumbers("RU", "러시아", "ru", "112", police = "102", ambulance = "103", fire = "101"),
        EmergencyNumbers("IN", "인도", "hi", "112", police = "100", ambulance = "108", fire = "101", extra = listOf("여성 안전" to "1091")),
        EmergencyNumbers("TR", "튀르키예", "tr", "112"),
        EmergencyNumbers("PL", "폴란드", "pl", "112", police = "997", ambulance = "999", fire = "998"),
        EmergencyNumbers("SE", "스웨덴", "sv", "112"),
        EmergencyNumbers("NO", "노르웨이", "no", "112", police = "112", ambulance = "113", fire = "110"),
        EmergencyNumbers("DK", "덴마크", "da", "112"),
        EmergencyNumbers("CH", "스위스", "de", "112", police = "117", ambulance = "144", fire = "118"),
        EmergencyNumbers("AT", "오스트리아", "de", "112", police = "133", ambulance = "144", fire = "122"),
        EmergencyNumbers("BE", "벨기에", "nl", "112", police = "101", ambulance = "112", fire = "112", extra = listOf("의사 당직(벨기에)" to "1733"), note = "네덜란드어·프랑스어·독일어 공용"),
        EmergencyNumbers("SA", "사우디아라비아", "ar", "999", police = "999", ambulance = "997", fire = "998"),
        EmergencyNumbers("AE", "아랍에미리트", "ar", "999", police = "999", ambulance = "998", fire = "997"),
        EmergencyNumbers("ZA", "남아프리카공화국", "en", "10111", police = "10111", ambulance = "10177", fire = "10111", extra = listOf("통합 응급" to "112")),
        // v1.7.2-EMERGENCY-COUNTRIES-GLOBAL-01: 유럽 미수록·중남미 4국·중동·아프리카·남아시아 추가
        EmergencyNumbers("IE", "아일랜드", "en", "112", police = "999", ambulance = "999", fire = "999"),
        EmergencyNumbers("FI", "핀란드", "fi", "112", police = "112", ambulance = "112", fire = "112"),
        EmergencyNumbers("IS", "아이슬란드", "en", "112"),
        EmergencyNumbers("LU", "룩셈부르크", "fr", "112", police = "113"),
        EmergencyNumbers("CZ", "체코", "en", "112", police = "158", ambulance = "155", fire = "150"),
        EmergencyNumbers("HU", "헝가리", "en", "112", police = "107", ambulance = "104", fire = "105"),
        EmergencyNumbers("RO", "루마니아", "en", "112", police = "112", ambulance = "112", fire = "112"),
        EmergencyNumbers("BG", "불가리아", "en", "112", police = "166", ambulance = "150", fire = "160"),
        EmergencyNumbers("HR", "크로아티아", "en", "112", police = "192", ambulance = "194", fire = "193"),
        EmergencyNumbers("SI", "슬로베니아", "en", "112", police = "113", ambulance = "112", fire = "112"),
        EmergencyNumbers("SK", "슬로바키아", "en", "112", police = "158", ambulance = "155", fire = "150"),
        EmergencyNumbers("EE", "에스토니아", "en", "112"),
        EmergencyNumbers("LV", "라트비아", "en", "112", police = "110", ambulance = "113", fire = "112"),
        EmergencyNumbers("LT", "리투아니아", "en", "112", police = "102", ambulance = "103", fire = "101"),
        EmergencyNumbers("RS", "세르비아", "en", "112", police = "192", ambulance = "194", fire = "193"),
        EmergencyNumbers("UA", "우크라이나", "uk", "112", police = "102", ambulance = "103", fire = "101"),
        EmergencyNumbers("GR", "그리스", "en", "112", police = "100", ambulance = "166", fire = "199"),
        EmergencyNumbers("IL", "이스라엘", "he", "112", police = "100", ambulance = "101", fire = "102"),
        EmergencyNumbers("EG", "이집트", "ar", "122", police = "122", ambulance = "123", fire = "180", extra = listOf("통합 응급" to "112")),
        EmergencyNumbers("MA", "모로코", "ar", "19", police = "19", ambulance = "15", fire = "15", extra = listOf("통합 응급" to "112")),
        EmergencyNumbers("KE", "케냐", "en", "999", police = "999", ambulance = "999", fire = "999", extra = listOf("통합 응급" to "112")),
        EmergencyNumbers("NG", "나이지리아", "en", "112", police = "112", ambulance = "112", fire = "112"),
        EmergencyNumbers("BD", "방글라데시", "en", "999", police = "999", ambulance = "999", fire = "999", extra = listOf("통합 응급" to "112")),
        EmergencyNumbers("PK", "파키스탄", "en", "112", police = "15", ambulance = "1122", fire = "16"),
        EmergencyNumbers("CL", "칠레", "es-419", "131", police = "133", ambulance = "131", fire = "132"),
        EmergencyNumbers("CO", "콜롬비아", "es-419", "123", police = "123", ambulance = "123", fire = "123"),
        EmergencyNumbers("PE", "페루", "es-419", "105", police = "105", ambulance = "106", fire = "116"),
        EmergencyNumbers("CU", "쿠바", "es-419", "106", police = "106", ambulance = "104", fire = "105")
    )

    private val byCode: Map<String, EmergencyNumbers> = COUNTRIES.associateBy { it.code }

    private val LANG_DEFAULT_COUNTRY: Map<String, String> = mapOf(
        "ko" to "KR", "en" to "US", "en-gb" to "GB", "ja" to "JP", "zh" to "CN", "zh-tw" to "TW", "yue" to "HK",
        "th" to "TH", "vi" to "VN", "ms" to "MY", "id" to "ID", "fr" to "FR", "de" to "DE", "es" to "ES",
        "es-419" to "MX", "it" to "IT", "pt" to "PT", "pt-br" to "BR", "ru" to "RU", "hi" to "IN", "nl" to "NL",
        // v1.7.2: ar → 사우디 고정 해제(국가 선택 필수) · 변이·추가 언어 매핑
        "nl-be" to "BE", "fr-be" to "BE", "de-be" to "BE",
        "en-ie" to "IE", "fi" to "FI", "tr" to "TR", "pl" to "PL", "sv" to "SE", "no" to "NO", "da" to "DK",
        "uk" to "UA", "he" to "IL", "ar-eg" to "EG", "ar-ma" to "MA", "ar-sa" to "SA", "ar-ae" to "AE"
    )

    /** 국가 선택 목록 — 응급 카드가 고른 국가의 번호를 보여 준다 */
    fun countries(): List<EmergencyNumbers> = COUNTRIES

    /** v1.7.2: 응급 카드 국가 선택/지역 감지 — 국가 코드가 있으면 그 나라, 없으면 언어 기반 */
    fun resolve(lang: String?, countryCode: String? = null): EmergencyNumbers {
        val cc = countryCode?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (cc.isNotBlank()) byCode[cc]?.let { return it }
        return forLang(lang)
    }

    /** 대상 언어로 그 나라를 찾는다 — 모르면 미국(911) 대신 국제 통합 응급(112) 안내 */
    fun forLang(lang: String?): EmergencyNumbers {
        val raw = lang?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-').orEmpty()
        val code = LANG_DEFAULT_COUNTRY[raw]
            ?: LANG_DEFAULT_COUNTRY[LangRegistry.baseCode(raw).lowercase(Locale.ROOT)]
            ?: return EmergencyNumbers("INTL", "국제", raw.ifBlank { "en" }, "112", note = "대부분의 국가에서 112 가 통합 응급번호입니다")
        return byCode[code] ?: EmergencyNumbers("INTL", "국제", raw.ifBlank { "en" }, "112")
    }

    fun forCountry(code: String): EmergencyNumbers? = byCode[code.trim().uppercase(Locale.ROOT)]

    fun formatNumbers(n: EmergencyNumbers): String =
        n.dials().joinToString(" · ") { "${it.first} ${it.second}" }

    // ── 의료 카드 저장(로컬) ──────────────────────────────────────────

    fun encodeMedical(card: MedicalCard): String {
        val sb = StringBuilder(256)
        sb.append('{')
        sb.append("\"blood\":").append(MiniJson.quote(card.bloodType)).append(',')
        sb.append("\"allergy\":").append(MiniJson.quote(card.allergies)).append(',')
        sb.append("\"meds\":").append(MiniJson.quote(card.medications)).append(',')
        sb.append("\"cond\":").append(MiniJson.quote(card.conditions)).append(',')
        sb.append("\"ins\":").append(MiniJson.quote(card.insurance)).append(',')
        sb.append("\"contact\":").append(MiniJson.quote(card.emergencyContact))
        sb.append('}')
        return sb.toString()
    }

    fun decodeMedical(json: String?): MedicalCard {
        if (json.isNullOrBlank()) return MedicalCard()
        val m = runCatching { MiniJson.parseObject(json) }.getOrNull() ?: return MedicalCard()
        return MedicalCard(
            bloodType = m["blood"].let { (it as? String).orEmpty() }.take(10),
            allergies = m["allergy"].let { (it as? String).orEmpty() }.take(120),
            medications = m["meds"].let { (it as? String).orEmpty() }.take(120),
            conditions = m["cond"].let { (it as? String).orEmpty() }.take(120),
            insurance = m["ins"].let { (it as? String).orEmpty() }.take(120),
            emergencyContact = m["contact"].let { (it as? String).orEmpty() }.take(60)
        )
    }

    fun medicalCardText(card: MedicalCard, lang: String? = null): String = card.lines(lang).joinToString("\n")

    /** 원탭 다이얼 인텐트 주소 — `tel:` URI */
    fun dialUri(number: String): String = "tel:" + number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
}
