package com.balni.translator.glasses

import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage

/**
 * 안경 HUD 상태 — 폰이 보낸 마지막 `subtitle`·`status` 와 연결 상태, 안경 자신의 배터리.
 *
 * · `subtitle` 은 `durationMs` 동안 보이다가 사라진다(폰이 40초 무음이면 `clear` 를 보낸다).
 * · 하단 키 스트립은 **확인(1탭)할 때까지** 유지된다 — 자막이 지워져도 스트립은 남긴다.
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
    val retainedStrip: String = ""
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

    fun withStatusText(text: String): HudState = copy(statusText = text)

    fun withNotice(text: String): HudState = copy(notice = text)

    fun withBattery(percent: Int): HudState = copy(batteryPercent = percent)

    fun withMicStreaming(on: Boolean): HudState = copy(micStreaming = on)

    /** 폰의 `clear` 또는 유지 시간 만료 — 자막만 지우고 키 스트립은 남긴다 */
    fun cleared(): HudState = copy(subtitle = null, statusText = "", notice = "")

    /** 사용자가 1탭으로 스트립을 확인했을 때 */
    fun confirmStrip(): HudState = copy(retainedStrip = "")

    val subtitleDurationMs: Long get() = subtitle?.durationMs?.takeIf { it > 0 } ?: 0L

    /** 화면에 넘길 하단 스트립 — 현재 자막의 스트립 우선, 없으면 유지 중인 스트립 */
    fun stripForHud(): String = subtitle?.strip?.takeIf { it.isNotBlank() } ?: retainedStrip

    /** 자막이 없을 때 대신 보여 줄 안내 한 줄 */
    fun noticeForHud(): String = when {
        subtitle != null -> ""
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
