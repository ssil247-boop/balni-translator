package com.balni.translator.shared.hud

/**
 * v1.7-PHONE-BATTERY-DISPLAY-01 — 폰 화면에 **폰 배터리(%) 와 안경 배터리(%)** 를 상시 표시하는 문구 규칙.
 *
 * · 폰 배터리: Android `ACTION_BATTERY_CHANGED` 의 `level`/`scale` → % (모르면 `--%`).
 * · 안경 배터리: 안경 → 폰 `battery` 메시지의 잔량(연결돼 있고 5분 안에 보고된 값만) → %,
 *   미연결·미수신·오래된 값이면 `--%`.
 * · 두 값 모두 항상 한 줄에 보여 준다 — 안경이 없어도 폰 배터리는 그대로 보인다.
 */
object BatteryDisplayPolicy {

    const val LABEL_PHONE = "폰"
    const val LABEL_GLASSES = "안경"
    const val PLACEHOLDER = "--%"

    /** level/scale 을 퍼센트로 — 잘못된 값이면 -1 */
    fun percentFrom(level: Int, scale: Int = 100): Int {
        if (level < 0 || scale <= 0) return -1
        return (level * 100 / scale).coerceIn(0, 100)
    }

    fun phoneText(percent: Int): String = "$LABEL_PHONE " + if (percent in 0..100) "$percent%" else PLACEHOLDER

    fun glassesText(percent: Int, connected: Boolean): String =
        "$LABEL_GLASSES " + if (connected && percent in 0..100) "$percent%" else PLACEHOLDER

    /** 상시 표시용 — `🔋 폰 87% · 안경 64%` (안경 미연결/미수신이면 `안경 --%`) */
    fun line(phonePercent: Int, glassesPercent: Int, glassesConnected: Boolean): String =
        "🔋 " + phoneText(phonePercent) + " · " + glassesText(glassesPercent, glassesConnected)

    /** 헤더 상태줄에 덧붙이는 짧은 꼬리 — 예: ` · 폰 87% · 안경 64%` */
    fun statusSuffix(phonePercent: Int, glassesPercent: Int, glassesConnected: Boolean): String =
        " · " + phoneText(phonePercent) + " · " + glassesText(glassesPercent, glassesConnected)

    /** 20% 이하 경고 표시가 필요한가 */
    fun isLow(percent: Int): Boolean = percent in 0..20
}
