package com.balni.translator.shared.hud

/**
 * v1.8 (`versionCode 13`) `#16 v1.7.5-GLASSES-BG-PARITY-WITH-NAVI-01` — **안경 시스템(기본) 밝기 연동 정책** — 순수 Kotlin/JVM.
 *
 * `Balni 내비`(rokid-maps)의 `BrightnessSyncPolicy` 와 같은 구조로 안경 앱 창 밝기를 맞춘다.
 *  · 안경 기본 밝기 `Settings.System.SCREEN_BRIGHTNESS`(0..255)를 읽어 0..1 창 밝기 비율로 쓴다.
 *  · 시스템 밝기를 못 읽을 때만 `EcoModePolicy.screenBrightness`(배터리 절약·야외) 폴백을 쓴다.
 *  · 그 위에 이 앱의 프리셋 배율을 얹는다 — 절전(잠듦) 0.02 하한 · 저전력 0.2 상한 · 야외 1.0.
 *    단색 녹색 MicroLED 안경에서 밝기가 높을수록 도파관 잔광(옅은 녹색)이 보이므로 절전·저전력에서는 더 낮춘다.
 */
object BrightnessSyncPolicy {

    /** Android `Settings.System.SCREEN_BRIGHTNESS` 최대값 */
    const val SYSTEM_MAX = 255
    const val MIN_LEVEL = 1
    const val MAX_LEVEL = 10
    /** 창 밝기 최소값 — 0(완전 꺼짐)으로 내려가지 않게 */
    const val MIN_WINDOW_FRACTION = 0.05f
    /** 기본 밝기와 현재 창 밝기가 같다고 볼 허용 오차 */
    const val MATCH_TOLERANCE = 0.02f
    /** 절전(잠듦) 밝기 — v1.8.5 부터 쓰지 않는다(상수만 보존: H1 가설 0.02 재발 방지 검사용) */
    const val SLEEP_BRIGHTNESS = 0.02f
    /** 저전력(≤15%) 상한 */
    const val LOW_BATTERY_BRIGHTNESS = 0.2f
    /** 배터리 절약 모드 상한 */
    const val ECO_BRIGHTNESS = 0.5f
    /** 야외 프리셋 */
    const val OUTDOOR_BRIGHTNESS = 1.0f

    /** 시스템 밝기 원값(0..255)이 유효한가 — 0 이하는 "모름" */
    fun hasSystemBrightness(raw: Int, max: Int = SYSTEM_MAX): Boolean = raw > 0 && max > 0 && raw <= max

    /** 시스템 밝기 원값 → 0..1 창 밝기 비율. 유효하지 않으면 -1(모름) */
    fun fractionFromSystem(raw: Int, max: Int = SYSTEM_MAX): Float {
        if (!hasSystemBrightness(raw, max)) return -1f
        return (raw.toFloat() / max.toFloat()).coerceIn(MIN_WINDOW_FRACTION, 1f)
    }

    /** 0..1 비율 → 안경 밝기 단계(1~10) */
    fun levelOf(fraction: Float): Int {
        if (!fraction.isFinite() || fraction <= 0f) return MIN_LEVEL
        return kotlin.math.round(fraction.coerceIn(0f, 1f) * MAX_LEVEL).toInt().coerceIn(MIN_LEVEL, MAX_LEVEL)
    }

    /** 시스템 밝기 원값 → 안경 밝기 단계(1~10). 모르면 -1 */
    fun levelFromSystem(raw: Int, max: Int = SYSTEM_MAX): Int {
        val f = fractionFromSystem(raw, max)
        return if (f < 0f) -1 else levelOf(f)
    }

    /** 안경 밝기 단계(1~10) → 0..1 창 밝기 비율 */
    fun fractionFromLevel(level: Int): Float =
        (level.coerceIn(MIN_LEVEL, MAX_LEVEL).toFloat() / MAX_LEVEL.toFloat()).coerceIn(MIN_WINDOW_FRACTION, 1f)

    /**
     * 내비와 같은 연동 해석 — 시스템 밝기가 유효하면 그 비율, 아니면 종전 폴백(자동 커브·EcoModePolicy) 값.
     * 둘 다 없으면 -1(밝기를 바꾸지 않음).
     */
    fun resolve(systemRaw: Int, fallback: Float, max: Int = SYSTEM_MAX): Float {
        val base = fractionFromSystem(systemRaw, max)
        if (base >= 0f) return base
        if (fallback.isFinite() && fallback > 0f) return fallback.coerceIn(MIN_WINDOW_FRACTION, 1f)
        return -1f
    }

    /** 실행 중 기본 밝기 원값이 바뀌었는가 — 처음 읽음(prev ≤0 → 유효 값)도 변경으로 본다 */
    fun changed(prevRaw: Int, newRaw: Int): Boolean = prevRaw != newRaw

    /** 지금 창 밝기가 목표와 같은 단계인가 — 다르면 다시 맞춘다 */
    fun needsApply(currentWindowBrightness: Float, target: Float): Boolean {
        if (!target.isFinite() || target <= 0f) return false
        if (!currentWindowBrightness.isFinite() || currentWindowBrightness < 0f) return true
        return kotlin.math.abs(currentWindowBrightness - target) > MATCH_TOLERANCE
    }

    /**
     * 최종 창 밝기 — 시스템 밝기 연동값(base)에 이 앱의 프리셋 배율을 얹는다.
     *  ① 저전력(≤15%) → base 와 무관하게 0.2 상한 (더 낮게)
     *  ② 야외 → 1.0
     *  ③ 그 외(수면·배터리 절약 포함) → base 그대로 (안경 기본 밝기와 1:1)
     *
     * v1.8.5 `v1.8.5-GLASSES-GREEN-NOISE-NEXT-CHECK-01` (가설 H1): v1.8.4 까지 있던 `sleeping -> minOf(base, SLEEP_BRIGHTNESS)`
     * (무음 9초 뒤 창 밝기 0.02)를 **제거**했다. 내비에는 없는 유일한 밝기 격차였고 저휘도 구간에서 옅은 녹색 지글지글이 보일 수 있다.
     * `sleeping` 인자는 기존 호출부 호환용으로 남긴다(밝기를 바꾸지 않는다).
     */
    fun applyPresets(base: Float, ecoOn: Boolean, sleeping: Boolean, lowBattery: Boolean, outdoor: Boolean): Float {
        if (base <= 0f || !base.isFinite()) return base
        return when {
            lowBattery -> minOf(base, LOW_BATTERY_BRIGHTNESS)
            outdoor -> OUTDOOR_BRIGHTNESS
            else -> base
        }
    }

    /**
     * 밝기 계산 한 번에 — 시스템 원값·폴백·프리셋 상태를 받아 최종 창 밝기(-1 = 변경 없음).
     *
     * v1.8.1 `GLASSES-SIGNAL-NOISE-PARITY-01`: 기본(야외·절전 옵션 OFF)에서는 `Balni 내비` 와 1:1 로
     * **`resolve` 값(시스템 기본 밝기 그대로)을 덮어쓰지 않는다**. 프리셋(저전력 0.2 · 야외 1.0)은
     * 야외·저전력일 때만 얹는다 — 배터리 절약 모드(eco)만 켜져 있고 깨어 있을 때는 0.5 상한을 걸지 않는다.
     * v1.8.5 H1: **수면(잠듦)도 밝기를 더 낮추지 않는다** — 0.02 암흑 밝기 제거, 시스템 밝기 그대로.
     */
    fun target(
        systemRaw: Int,
        fallback: Float,
        ecoOn: Boolean,
        sleeping: Boolean,
        lowBattery: Boolean,
        outdoor: Boolean,
        max: Int = SYSTEM_MAX
    ): Float {
        val base = resolve(systemRaw, fallback, max)
        if (base < 0f) return -1f
        if (!com.balni.translator.shared.v181.GlassesNaviParityPolicy.shouldApplyPresets(sleeping, lowBattery, outdoor)) {
            return base
        }
        // 야외·저전력일 때만 프리셋 — eco 0.5 상한·수면 0.02 는 쓰지 않는다(기본 밝기 유지)
        return applyPresets(base, ecoOn = false, sleeping = sleeping, lowBattery = lowBattery, outdoor = outdoor)
    }
}
