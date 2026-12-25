package com.balni.translator.shared.hud

/**
 * v1.4 #22 — **배터리 절약 + 눈 피로 방지 모드** (ON/OFF 토글, 기본 ON).
 * 내비앱과 같은 이름·문구를 쓴다. 0원·API 0회.
 *
 *  ① 무음 자동 슬립 — 8~10초 발화가 없으면 최저 밝기로 잠들고, 새 자막·음성·안경 1탭에 즉시 원래 화면·밝기로 복귀.
 *     TTS 재생 중·번역 대기 중·안내 중에는 슬립 금지. 기존 40초 무음 지움과 충돌하지 않게 "9초 슬립 → 40초 지움" 순서.
 *  ② 눈부심 방지 — 채움(배경 박스) 제거 → 얇은 1px 테두리화 + 밝기 하향 + 넉넉한 여백(좌우 20px).
 *     단색 녹색 #00FF66 텍스트·가독성 기준(30px/최소 24px)은 유지하고 기존 야간 DIM(`#00A344`)과 별도 토글.
 *  ③ 20분 연속 사용 휴식 알림 — 20분마다 짧은 배지 1회(`20분 사용 · 눈 쉬기`, 2.5초) 후 자동으로 사라진다. 세션은 유지.
 *
 * 우선순위: 저전력 15% > 이 모드 > 야간 DIM.
 * 한계: 실기기 배터리 % 절감폭은 미확인, 0DoF 고정 화면 흔들림은 하드웨어 한계로 이 모드로 해결되지 않는다.
 */
object EcoModePolicy {

    const val MODE_NAME = "배터리 절약 + 눈 피로 방지"
    const val SETTING_NOTE = "무음 9초 뒤 최저 밝기로 잠들고 말·1탭에 바로 돌아옵니다. 채움 박스는 얇은 테두리로 바꾸고 여백을 넓힙니다. 20분마다 `20분 사용 · 눈 쉬기` 배지를 한 번 보여 줍니다."

    /** 8~10초 범위 — 9초 */
    const val SLEEP_AFTER_MS = 9_000L
    const val REST_INTERVAL_MS = 20 * 60_000L
    const val REST_BADGE_MS = 2_500L
    const val REST_BADGE_TEXT = "20분 사용 · 눈 쉬기"
    /** HUD 전용(단색 모노 폰트에서 깨지지 않는 ASCII 기호) */
    const val REST_BADGE_LINE = "|| 20분 사용 · 눈 쉬기"

    /** 화면 밝기 — 저전력 15% 0.2 > 이 모드 0.5 > 야간 DIM(텍스트 색만) */
    const val BRIGHTNESS_LOW_BATTERY = 0.2f
    const val BRIGHTNESS_ECO = 0.5f
    const val BRIGHTNESS_SLEEP = 0.02f

    /** v1.5-BRIGHT-OUTDOOR-01: 야외/햇빛 프리셋 — eco 0.5 와 별도로 밝기 1.0 · 슬립 30초 */
    const val BRIGHTNESS_OUTDOOR = 1.0f
    const val SLEEP_AFTER_OUTDOOR_MS = 30_000L
    const val OUTDOOR_NAME = "야외 · 햇빛 모드"
    const val OUTDOOR_NOTE = "밝기 100% · 슬립 30초 · eco 0.5 위의 별도 프리셋 (야간 DIM 과도 분리)"

    const val ECO_PADDING = 20f
    const val ECO_SLEEPING_LINE = "화면 절전 — 말하거나 1탭하면 다시 켜집니다"

    fun normalize(on: Boolean?): Boolean = on ?: true

    /**
     * 지금 잠들어도 되는가 — 자막·답장·안내·잠금(TTS/통역 대기)·종료 안내 중에는 잠들지 않는다.
     * v1.5: [outdoor] 프리셋이면 슬립 기준 30초(밝기 1.0 유지 시간이 길다).
     */
    fun canSleep(
        ecoOn: Boolean,
        idleMs: Long,
        hasSubtitle: Boolean,
        hasReply: Boolean,
        hasNotice: Boolean,
        locked: Boolean,
        closing: Boolean,
        outdoor: Boolean = false
    ): Boolean {
        if (!ecoOn && !outdoor) return false
        if (hasSubtitle || hasReply || hasNotice || locked || closing) return false
        return idleMs >= sleepAfterMs(outdoor)
    }

    /** v1.5: 슬립 기준 — 야외 프리셋은 30초, 기본은 9초 */
    fun sleepAfterMs(outdoor: Boolean = false): Long = if (outdoor) SLEEP_AFTER_OUTDOOR_MS else SLEEP_AFTER_MS

    /** 20분 연속 사용 — 20분마다 한 번씩만 배지 */
    fun shouldShowRest(continuousMs: Long, alreadyShownCount: Int): Boolean {
        if (continuousMs < REST_INTERVAL_MS) return false
        return continuousMs / REST_INTERVAL_MS > alreadyShownCount
    }

    fun restCountDue(continuousMs: Long): Int = (continuousMs / REST_INTERVAL_MS).toInt()

    /** 현재 밝기 — 저전력(≤15%)이 가장 우선, 그 다음 야외 프리셋(잠들면 최저), 이 모드(잠들면 최저), 아니면 기본(-1) */
    fun screenBrightness(ecoOn: Boolean, sleeping: Boolean, lowBattery: Boolean, outdoor: Boolean = false): Float = when {
        lowBattery -> BRIGHTNESS_LOW_BATTERY
        outdoor && sleeping -> BRIGHTNESS_SLEEP
        outdoor -> BRIGHTNESS_OUTDOOR
        ecoOn && sleeping -> BRIGHTNESS_SLEEP
        ecoOn -> BRIGHTNESS_ECO
        else -> -1f
    }
}
