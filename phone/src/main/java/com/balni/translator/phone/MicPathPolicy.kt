package com.balni.translator.phone

/**
 * 마이크 경로 3종 — 설정에서 전환한다(기본: 폰 마이크 = 안전값).
 *
 *  · **안경 앱 직접 녹음**(GLASSES): 안경 앱이 `AudioRecord` 16kHz 모노 PCM 을 SPP 로 보낸다.
 *    HFP 빔포밍·A2DP 중단을 피하지만 **실기기 미확인**(안경 마이크 권한·배터리 210mAh).
 *  · **폰 마이크**(PHONE): 지연 0·최고 음질. 폰을 테이블에 두고 상대 쪽으로 향하게 한다. 기본값.
 *  · **HFP/SCO 폴백**(HFP): 블루투스 HFP 마이크는 착용자 목소리로 빔포밍되어 상대 말이 −15~−25dB로 줄고
 *    A2DP 고음질 출력이 끊긴다 — '내 말' 전용 폴백. 상대 말 수집에는 권하지 않는다(경고 표시).
 */
enum class MicPath(
    val key: String,
    val label: String,
    /** 안경 하단 스트립에 2글자로 보이는 이름 */
    val short: String,
    val chip: String
) {
    GLASSES("glasses", "안경 앱 직접 녹음", "안경", "안경 직접 녹음"),
    PHONE("phone", "폰 마이크", "폰", "폰 마이크"),
    HFP("hfp", "HFP/SCO 폴백", "HFP", "HFP/SCO");

    /** HFP/SCO 경로에서 보여 주는 경고 */
    val warning: String
        get() = if (this == HFP) "⚠ HFP/SCO 는 착용자 목소리로 빔포밍되어 상대 말이 아주 작게 들리고 A2DP(고음질 출력)가 끊깁니다." else ""

    val note: String
        get() = when (this) {
            GLASSES -> "안경 앱이 16kHz 모노 PCM 을 직접 녹음해 블루투스 SPP 로 보냅니다. HFP 빔포밍·A2DP 중단을 피하지만 **실기기 미확인**(안경 마이크 권한·배터리) — 문제가 있으면 '폰 마이크'로 바꾸세요."
            PHONE -> "폰 마이크로 소리를 듣습니다(기본 안전값). 폰을 테이블에 두고 상대 쪽으로 향하게 하세요. 통화 품질 마이크 소스(AEC·NS)를 씁니다."
            HFP -> "블루투스 HFP/SCO 로 안경 마이크를 씁니다. 착용자 목소리로 빔포밍되어 상대 말이 아주 작게 들릴 수 있고 A2DP 가 끊깁니다 — 내 말 전용 폴백."
        }

    /** 이 경로는 안경 앱이 직접 녹음하는가(폰이 `mic_req` 를 보낸다) */
    val usesGlassesMic: Boolean get() = this == GLASSES

    /** 상대 말 수집에 쓸 수 있는가 — HFP 는 내 말 전용 */
    fun usableForOtherSpeech(): Boolean = this != HFP

    companion object {
        fun fromKey(key: String?): MicPath = entries.firstOrNull { it.key == key } ?: PHONE
        fun all(): List<MicPath> = entries.toList()
        fun byKey(key: String?): MicPath = fromKey(key)
    }
}
