package com.balni.translator.glasses

import com.balni.translator.shared.protocol.ReplyMessage
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage

/**
 * 안경 HUD 상태 — 폰이 보낸 마지막 `subtitle`·`status`·`reply` 와 연결 상태, 안경 자신의 배터리.
 *
 * · `subtitle` 은 `durationMs` 동안 보이다가 사라진다(폰이 40초 무음이면 `clear` 를 보낸다).
 * · 하단 키 스트립은 **확인(1탭)할 때까지** 유지된다 — 자막이 지워져도 스트립은 남긴다.
 * · v1.1: 2지선다 답장 제안(`replyMessage`, 최대 2개 · 25px×2행) · 선택 강조(`replySelected`) ·
 *   터치 잠금(`touchLocked`, 길게 두 번) · 야간 저휘도(`status.night`) · 저전력 경고.
 */
data class HudState(
    val subtitle: SubtitleMessage? = null,
    val status: StatusMessage? = null,
    val statusText: String = "",
    val btConnected: Boolean = false,
    val batteryPercent: Int = -1,
    val notice: String = "",
    val closingMessage: String = "",
    val micStreaming: Boolean = false,
    /** 확인 전까지 유지하는 하단 스트립 */
    val retainedStrip: String = "",
    /** 2지선다 답장 제안 메시지 */
    val replyMessage: ReplyMessage? = null,
    /** 강조된 답장 번호(0-based) */
    val replySelected: Int = 0,
    /** 길게 두 번으로 켜는 터치 잠금 */
    val touchLocked: Boolean = false,
    /** v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01: 대기 화면 구석에 표시할 실제 설치 버전 — 예: `v1.7.4 · b12` */
    val appVersionLabel: String = "",
    /** v1.7.4: 마지막 자막을 받은 시각(elapsedRealtime) — 세션 중 조기 clear 레이스 가드용 */
    val subtitleShownAtElapsed: Long = 0L
) {
    val hasSubtitle: Boolean get() = subtitle != null

    fun withSubtitle(message: SubtitleMessage, nowElapsed: Long = 0L): HudState {
        // v1.7-REPLY-WAIT-PAGE-KEEP-01: 답장 대기 중 같은 턴의 다음 페이지(page>1)로 넘어가면 답장 제안을 유지한다
        //  (새 턴 자막이 오면 이전 답장 제안은 지운다 — 새 답장은 바로 뒤 `reply` 메시지로 온다)
        val sameTurnPage = replyMessage != null && message.page > 1 &&
            replyMessage.id == "reply-" + message.id.substringBefore("-p")
        return copy(
            subtitle = message,
            retainedStrip = if (message.strip.isNotBlank()) message.strip else retainedStrip,
            replyMessage = if (sameTurnPage) replyMessage else null,
            replySelected = if (sameTurnPage) replySelected else 0,
            subtitleShownAtElapsed = if (nowElapsed > 0L) nowElapsed else subtitleShownAtElapsed
        )
    }

    fun withStatus(message: StatusMessage): HudState = copy(
        status = message,
        btConnected = message.connected,
        statusText = message.text
    )

    fun withReply(message: ReplyMessage?): HudState = if (message == null || message.options.isEmpty()) {
        copy(replyMessage = null, replySelected = 0)
    } else {
        copy(replyMessage = message, replySelected = message.selected.coerceIn(0, message.options.size - 1))
    }

    fun withReplySelected(index: Int): HudState {
        val n = replyOptions().size
        if (n == 0) return this
        return copy(replySelected = index.coerceIn(0, n - 1))
    }

    fun withTouchLocked(locked: Boolean): HudState = copy(touchLocked = locked)

    fun withStatusText(text: String): HudState = copy(statusText = text)

    fun withNotice(text: String): HudState = copy(notice = text)

    fun withBattery(percent: Int): HudState = copy(batteryPercent = percent)

    fun withMicStreaming(on: Boolean): HudState = copy(micStreaming = on)

    /** 폰의 `clear` 또는 유지 시간 만료 — 자막·답장을 지우고 키 스트립은 남긴다 */
    fun cleared(): HudState = copy(subtitle = null, statusText = "", notice = "", replyMessage = null, replySelected = 0)

    /** 사용자가 1탭으로 스트립을 확인했을 때 — 자막에 붙은 스트립도 함께 지운다(P2-08) */
    fun confirmStrip(): HudState = copy(retainedStrip = "", subtitle = subtitle?.copy(strip = ""))

    val subtitleDurationMs: Long get() = subtitle?.durationMs?.takeIf { it > 0 } ?: 0L

    /** 화면에 넘길 하단 스트립 — 현재 자막의 스트립 우선, 없으면 유지 중인 스트립 */
    fun stripForHud(): String = subtitle?.strip?.takeIf { it.isNotBlank() } ?: retainedStrip

    fun replyOptions(): List<ReplyOption> = replyMessage?.options.orEmpty().take(3)

    /** v1.3: 선택 완료된 항목 인덱스 (-1 = 없음) */
    fun replyPicked(): Int = replyMessage?.picked ?: -1

    /** v1.3: `[직접 말하기]` 항목이 붙어 있는가 */
    fun hasCustomReply(): Boolean = replyOptions().any { it.isCustom }

    /** v1.3: 답장 항목만 추천 답변 기준으로 센다(1탭 순환용) */
    fun replyCount(): Int = replyOptions().size

    fun nightModeForHud(): Boolean = status?.night == true

    /** v1.4 #22: 배터리 절약 + 눈 피로 방지 모드 */
    fun ecoModeForHud(): Boolean = status?.eco == true

    /** v1.5: 화자별 아바타 + 꼬리 말풍선 렌더러 ON (기본 ON — 예전 폰 메시지에도 버블로 표시) */
    fun avatarBubbleForHud(): Boolean = status?.bubble ?: true

    /** v1.5-BRIGHT-OUTDOOR-01: 야외·햇빛 프리셋(밝기 1.0 · 슬립 30초) */
    fun outdoorModeForHud(): Boolean = status?.outdoor == true

    /** v1.5-QUIET-MODE-01: 조용한 곳 모드 */
    fun quietModeForHud(): Boolean = status?.quiet == true

    /** v1.4 #21: 무음 자동 일시정지(대기) 중 */
    fun idlePausedForHud(): Boolean = status?.idlePaused == true

    /** v1.7.4: 폰이 통역 세션 진행 중이라고 보고했는가(구버전 폰 메시지에는 없음 → true) */
    fun sessionActiveForHud(): Boolean = status?.sessionActive ?: true

    /** v1.8.7 ④: 안경 녹색 사각형 원인 비교용 진단 모드 — off(기본) / info / bitmap / dense */
    fun diagModeForHud(): String = status?.diagMode ?: "off"

    /** v1.6-AUTO-TURN-HANDOFF-10S-01: 답장 대기 남은 시간(초, 10→0). 0이면 표시하지 않는다 */
    fun countdownForHud(): Int = (status?.count ?: 0).coerceIn(0, 10)

    /** v1.6-REPLY-SPEAKER-TTS-01: 답장 스피커 버튼을 누를 수 있는 상태인가 */
    fun canSpeakReply(): Boolean = replyOptions().isNotEmpty() && replyPicked() < 0

    /** v1.4 #22: 20분 휴식 배지 1회 */
    fun restBadgeDue(): Boolean = status?.rest == true

    /** 안내 한 줄 — 자막이 있어도 보여 준다(P1-08). 터치 잠금이 가장 먼저 */
    fun noticeForHud(): String = when {
        touchLocked -> "🔒 터치 잠금 — 길게 두 번으로 해제"
        notice.isNotBlank() -> notice
        statusText.isNotBlank() -> statusText
        else -> ""
    }

    /** 폰이 알려 준 턴/마이크/잠금 상태를 합친 [StatusMessage] */
    fun effectiveStatus(): StatusMessage? {
        val s = status ?: return null
        return s.copy(connected = btConnected, micOn = s.micOn && btConnected, batteryPercent = batteryPercent.takeIf { it in 0..100 } ?: s.batteryPercent)
    }
}
