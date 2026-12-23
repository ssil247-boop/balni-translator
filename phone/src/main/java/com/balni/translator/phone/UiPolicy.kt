package com.balni.translator.phone

import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.TonePolicy

/**
 * Balni 양방향 통역 — 심플 메인 + ⚙️ 드롭다운 공식(내비·부동산·오토플랜·유튜브영상번역과 동일).
 *
 *  · 메인 우측 상단 ⚙ → 둥근 흰색 드롭다운 팝업 4줄:
 *      ⚙️ 통역 설정 · 🔑 API 입력 · 🔄 펌업 (업데이트) · ☕ 후원하기
 *  · 메인에는 언어 쌍(한↔영/일/중 + 🌐 더) · 시작/종료 · 나/상대 턴 버튼 · 핵심 결과(대화 카드) · 상대 보여주기 카드 · 무료 한도/비용 배지만 둔다.
 *  · API 입력·세부 조건(마이크 경로·글자 크기·TTS·모델 ID·톤·프라이버시·세션 기록)·펌업·후원은 모두 ⚙️ 안으로.
 */
object UiPolicy {

    const val PANEL_CAPTION = "caption"
    const val PANEL_PHRASES = "phrases"
    const val PANEL_API = "api"
    const val PANEL_UPDATE = "update"
    const val PANEL_SUPPORT = "support"

    const val APP_TITLE = "Balni 양방향 통역"
    const val GLASSES_APP_NAME = "Balni 통역 HUD"

    data class MenuRow(val panel: String, val emoji: String, val label: String) {
        val text: String get() = "$emoji $label"
    }

    val MENU: List<MenuRow> = listOf(
        MenuRow(PANEL_CAPTION, "⚙️", "통역 설정"),
        MenuRow(PANEL_PHRASES, "⭐", "자주 쓰는 문장"),
        MenuRow(PANEL_API, "🔑", "API 입력"),
        MenuRow(PANEL_UPDATE, "🔄", "펌업 (업데이트)"),
        MenuRow(PANEL_SUPPORT, "☕", "후원하기")
    )

    val MENU_ORDER: List<String> = MENU.map { it.panel }
    val POPUP_ROW_IDS: List<String> = listOf("menuCaption", "menuPhrases", "menuApi", "menuUpdate", "menuSupport")

    const val POPUP_WIDTH_DP = 240
    const val POPUP_ROW_HEIGHT_DP = 50
    const val POPUP_CORNER_RADIUS_DP = 16
    const val POPUP_Y_OFFSET_DP = 6
    val POPUP_ROW_COUNT: Int get() = MENU.size

    fun popupXOffset(buttonWidthPx: Int, popupWidthPx: Int): Int = buttonWidthPx - popupWidthPx
    fun menuRow(panel: String): MenuRow? = MENU.firstOrNull { it.panel == panel }
    fun panelTitle(panel: String): String = menuRow(panel)?.label ?: "설정"

    // ── 언어 (v1.1 여행 언어 확장 + 번체 분리) ──────────────────────

    /** 메인에 바로 보이는 3개 + 🌐 더보기 */
    val QUICK_LANGS: List<String> = listOf("en", "ja", "zh")
    val LANG_CHIPS: List<String> = Prefs.SUPPORTED_TARGET_LANGS

    fun langLabel(code: String): String = when (code.lowercase()) {
        "en" -> "영어"
        "ja" -> "일본어"
        "zh" -> "중국어(간체)"
        "zh-tw" -> "중국어(번체·대만)"
        "th" -> "태국어"
        "vi" -> "베트남어"
        "id" -> "인도네시아어"
        "fr" -> "프랑스어"
        "de" -> "독일어"
        "es" -> "스페인어"
        "it" -> "이탈리아어"
        "pt" -> "포르투갈어"
        "ru" -> "러시아어"
        "hi" -> "힌디어"
        else -> code
    }

    fun langPairText(targetLang: String): String = "한국어 ↔ ${langLabel(targetLang)}"

    fun langChipText(targetLang: String): String = when (targetLang.lowercase()) {
        "en" -> "한↔영"
        "ja" -> "한↔일"
        "zh" -> "한↔중"
        "zh-tw" -> "한↔번체"
        "th" -> "한↔태"
        "vi" -> "한↔베"
        "id" -> "한↔인"
        "fr" -> "한↔프"
        "de" -> "한↔독"
        "es" -> "한↔스"
        "it" -> "한↔이"
        "pt" -> "한↔포"
        "ru" -> "한↔러"
        "hi" -> "한↔힌"
        else -> "한↔영"
    }

    fun langCodeUpper(targetLang: String): String = when (targetLang.lowercase()) {
        "zh-tw" -> "ZH-TW"
        else -> targetLang.uppercase().take(2)
    }

    /** 상대 말 번역 뱃지 — `[EN → KO] 상대 말` */
    fun otherBadge(targetLang: String): String = "[${langCodeUpper(targetLang)} → KO] 상대 말"

    /** 내 말 발음 뱃지 — `[KO → EN] 내 말 · 한글 발음` */
    fun myBadge(targetLang: String): String = "[KO → ${langCodeUpper(targetLang)}] 내 말 · 한글 발음"

    /** 톤 칩 라벨 — 자동/격식/반말/친밀 */
    fun toneChipLabel(mode: String): String = TonePolicy.label(mode)
    fun toneLabel(mode: String): String = TonePolicy.label(mode)

    /** 방향별 안내 — 지금 누구 차례인지 */
    fun turnLabel(turn: String): String = if (turn == "me") "내 차례" else "상대 차례"

    fun turnEmoji(turn: String): String = if (turn == "me") "🙋" else "👂"

    fun meButtonText(active: Boolean): String = if (active) "● 우리말 말하기 (듣는 중)" else "🎤 우리말 말하기"

    fun otherButtonText(active: Boolean): String = if (active) "● 외국어 듣기 (듣는 중)" else "👂 외국어 듣기"

    const val TURN_HINT = "한 번 누르면 우리말 · 꾹 누르면 외국어 · 버튼으로 직접 전환"

    // ── 헤더 · 메인 상태 ────────────────────────────────────────────

    fun headerStatus(sessionActive: Boolean, linkOn: Boolean, connected: Int, turn: String, glassesBattery: Int = -1): String {
        val state = if (sessionActive) "● 통역 중 (녹음 중)" else "● 대기 중"
        val battery = if (glassesBattery in 0..100) " · 배터리 ${glassesBattery}%" else if (connected > 0) " · 배터리 --%" else ""
        val link = when {
            linkOn && connected > 0 -> "안경 연결됨$battery"
            linkOn -> "안경 연결 대기"
            else -> "안경 미연결"
        }
        return "$state · ${turnLabel(turn)} · $link"
    }

    fun mainButtonText(sessionActive: Boolean): String = if (sessionActive) "■ 통역 종료" else "▶ 통역 시작"

    /** 상대 보여주기 카드 버튼 */
    const val PARTNER_CARD_BUTTON = "🔄 상대에게 보여주기 카드"
    const val PARTNER_CARD_TITLE = "상대에게 보여주기"
    const val PARTNER_ROTATE_BUTTON = "🔄 180° 회전"
    const val PARTNER_SPLIT_BUTTON = "◫ 좌/우 분할"

    fun partnerCardNote(): String =
        "폰을 테이블에 두고 상대에게 보여 주세요. 180° 회전을 누르면 상대가 읽기 좋게 뒤집힙니다. 통역·녹음 전에 상대에게 미리 알려 주세요."

    /** 첫 실행 고지 3종 (다이얼로그 본문) */
    val ONBOARDING_TITLE = "시작하기 전에 꼭 확인하세요"
    /** v1.2 P1-07: 첫 실행은 3줄 요약으로 — 자세한 고지는 ‘자세히 보기’ */
    val ONBOARDING_SUMMARY: String = listOf(
        "① 말한 내용은 번역을 위해 Google 서버(미국)로 보내요.",
        "② 무료 API 키는 대화가 학습에 쓰일 수 있어요. 사적인 대화는 유료 키를 권해요.",
        "③ 통역 전에 상대에게 녹음·번역한다고 알려 주세요."
    ).joinToString("\n")
    val ONBOARDING_NOTICES: List<String> = listOf(
        "① 해외 서버 전송 — 음성(녹음)과 번역할 문장은 번역을 위해 Google 서버(미국)로 전송됩니다. 오프라인일 때만 기기 안의 ML Kit 번역을 씁니다.",
        "② 무료 API 키 주의 — 본인이 발급한 Gemini 무료 API 키는 입력·출력이 Google 제품 개선(학습)에 사용될 수 있습니다. 사적인 대화는 유료 키를 권합니다. 키는 이 휴대폰 Keystore 에만 암호화 저장됩니다.",
        "③ 상대방에게 미리 알리세요 — 대화 상대의 말을 녹음·번역합니다. 통역 전에 상대에게 이 앱으로 통역·녹음한다는 점을 알려 주세요(국가·지역에 따라 녹음 동의 법이 다릅니다)."
    )
    const val ONBOARDING_LATER = "나중에 (⚙️ 안내에서 다시 보기)"
    const val ONBOARDING_ACCEPT = "확인 — 동의하고 시작"

    /** v1.3: 안경 글자 크기 설정 칩 라벨 — 자동(탄력) · 작게 24px·4줄 · 보통 30px·3줄 · 크게 36px·2줄 */
    fun fontChipLabel(key: String): String = when (key) {
        "small" -> "작게 24px·4줄"
        "medium" -> "보통 30px·3줄"
        "large" -> "크게 36px·2줄"
        else -> "자동"
    }

    /** v1.3: 답장 음성 선택 안내 */
    fun voiceReplyNote(): String =
        "답장이 뜨면 안경의 한글 발음이나 1번·2번을 소리내어 말해 골라도 됩니다. 원하는 답이 없으면 그냥 한국어로 답을 말해 보세요 — 세 번째 [직접 말하기] 칸에 번역이 떠오르고, 그 한글 발음을 읽으면 완료됩니다."

    /** 설정 화면 안내 문구 */
    fun privacyNote(): String =
        "대화 원문·음성은 저장하지 않습니다. 최근 번역 1건과 사용량 합계(횟수·토큰)만 이 기기에 남고, 통역을 끝내면 최근 번역과 문맥을 바로 지웁니다. 세션 대화 기록은 직접 켰을 때만 저장되며 로그에 원문·키를 남기지 않습니다."

    fun hudNote(): String =
        "안경 480×640 · #00FF66 녹색: 위쪽에 한국어 번역/한글 발음(자동 30px 3줄 · 작게 24px 4줄 · 보통 30px 3줄 · 크게 36px 2줄), 상대 말 아래 추천 답변 2건(외국어 원문→한글 발음→해석)과 [직접 말하기] 칸, 상단 우측 배터리 %, 아래 스트립에 숫자·금액·시간·게이트와 상태."

    /** 🔄 펌업 화면의 자동 펌업 스위치 안내 */
    fun autoPushNote(on: Boolean): String = if (on) {
        "자동 펌업 켜짐 (기본값 ON) — 안경이 연결되면 이미 받아 둔 안경 APK 를 자동으로 보냅니다"
    } else {
        "자동 펌업 꺼짐 — 안경 앱은 🔄 펌업의 `지금 안경 펌업 보내기`로 직접 보냅니다"
    }

    fun directionOf(turn: String): Direction = if (turn == "me") Direction.KO_TO_TARGET else Direction.TARGET_TO_KO

    /** 웹앱·기존앱 벤치마킹 출처 문구 */
    fun benchmarkNote(): String =
        "참고한 공개 패턴: Even Realities G2(글래스 반대 방향은 폰에), RayNeo iO(폰=상대 보여주기), Rokid 공식(언어쌍 고정 vs 자동감지 분리), MentraOS LiveTranslation(신뢰도 필터·40초 무음 지움), Android HFP 문서(HFP 빔포밍·A2DP 중단), Thominho even-g1-translator(2지선다 답장 제안). 코드 복제 없음."

    /** 대화 카드 빈 상태 문구 */
    fun emptyConversationText(micPath: MicPath): String =
        "통역을 시작하고 말하면 여기에 원문·한국어 번역·한글 발음이 표시됩니다 · 마이크: ${micPath.label}"
}
