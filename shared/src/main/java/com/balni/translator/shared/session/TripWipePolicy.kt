package com.balni.translator.shared.session

/**
 * v1.5-TRIP-WIPE-01 — **여행 전 / 국경 통과 한 번에 비우기** + 보존 기간 자동 삭제.
 *
 *  · 최근 번역·문맥 · 세션 기록 · 세션 요약 · 대화 말풍선 · 자주 쓰는 문장 · 복구 문장 캐시 · 준비 메모 ·
 *    최근 요점 · 오프라인 필수 문장 팩 · 대화 기록함 · 의료 카드 · 활성 프로필을 한 버튼으로 지운다.
 *  · 되돌릴 수 없으므로 확인 대화상자를 먼저 띄운다.
 *  · 보존 기간(30/90/180일)이 지난 기록함 날짜 파일은 세션 시작·앱 시작 때 자동 삭제한다.
 */
object TripWipePolicy {

    const val BUTTON_TEXT = "🧳 여행 전 · 국경 통과 일괄 비우기 (전체 삭제)"
    const val CONFIRM_TITLE = "기기에 남은 기록을 모두 비울까요?"
    const val CONFIRM_BODY =
        "대화 기록함 · 세션 기록 · 요약 · 말풍선 · 즐겨찾기 · 복구 문장 캐시 · 준비 메모 · 오프라인 팩 · 의료 카드 · 프로필이 모두 지워집니다. 되돌릴 수 없어요."
    const val DONE_MESSAGE = "기기에 남은 대화·메모·카드를 모두 비웠습니다"

    val WIPE_ITEMS: List<String> = listOf(
        "최근 번역·문맥", "세션 기록", "세션 요약", "대화 말풍선", "자주 쓰는 문장", "복구 문장 캐시",
        "준비 메모", "최근 요점", "오프라인 필수 문장 팩", "대화 기록함", "의료 카드", "활성 프로필"
    )

    /** 날짜별 파일 자동 삭제 판정 — [ConversationArchivePolicy.isExpired] 위임 */
    fun shouldAutoCleanup(entryDayKey: String, todayKey: String, retentionDays: Int?): Boolean =
        ConversationArchivePolicy.isExpired(entryDayKey, todayKey, retentionDays)

    fun summary(): String = "일괄 비우기 항목 ${WIPE_ITEMS.size}개: " + WIPE_ITEMS.joinToString(" · ")
}
