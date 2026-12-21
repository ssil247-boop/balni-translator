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
    val touchLocked: Boolean = false
) {
    val hasSubtitle: Boolean get() = subtitle != null

    fun withSubtitle(message: SubtitleMessage): HudState = copy(
        subtitle = message,
        statusText = "",
        notice = "",
        retainedStrip = if (message.strip.isNotBlank()) message.strip else retainedStrip
    )

    fun withStatus(message: StatusMessage): HudState = copy(
        status = message,
        btConnected = message.connected,
        statusText = message.text,
        notice = "",
        retainedStrip = if (message.text.isBlank()) retainedStrip else retainedStrip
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

    /** 사용자가 1탭으로 스트립을 확인했을 때 */
    fun confirmStrip(): HudState = copy(retainedStrip = "")

    val subtitleDurationMs: Long get() = subtitle?.durationMs?.takeIf { it > 0 } ?: 0L

    /** 화면에 넘길 하단 스트립 — 현재 자막의 스트립 우선, 없으면 유지 중인 스트립 */
    fun stripForHud(): String = subtitle?.strip?.takeIf { it.isNotBlank() } ?: retainedStrip

    fun replyOptions(): List<ReplyOption> = replyMessage?.options.orEmpty().take(2)

    fun nightModeForHud(): Boolean = status?.night == true

    /** 자막이 없을 때 대신 보여 줄 안내 한 줄 */
    fun noticeForHud(): String = when {
        subtitle != null -> ""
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
