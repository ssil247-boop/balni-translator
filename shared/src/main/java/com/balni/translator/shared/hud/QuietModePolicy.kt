package com.balni.translator.shared.hud

/**
 * v1.5-QUIET-MODE-01 — **조용한 곳 모드**(전철·병원·시청) 원탭.
 *
 *  · 1탭으로: TTS OFF + 이어폰 전용 + 알림·진동 없음(FGS `setSilent(true)` 유지) + 무음 슬립 9초(eco ON) 로 묶는다.
 *  · 통역 세션은 유지 — 나중에 끄면 이전 TTS 설정으로 돌아온다.
 *  · 이어폰이 없으면 스피커로 읽지 않고 화면(안경 HUD)만 표시한다.
 */
object QuietModePolicy {

    const val NAME = "조용한 곳 모드"
    const val ONE_TOUCH = "🤫 조용한 곳 모드"
    const val DESCRIPTION = "1탭 ON: 무음 · 이어폰 전용 · TTS OFF · 진동 없음 · 슬립 9초"
    const val NOTE = "전철·병원·시청에서 1탭 전환 · 통역 세션은 유지"
    const val ON_NOTICE = "조용한 곳 모드 켜짐 — 소리 없이 이어폰/화면으로만 표시합니다"
    const val OFF_NOTICE = "조용한 곳 모드 꺼짐 — 이전 읽어 주기 설정으로 돌아왔습니다"

    data class State(
        val quietOn: Boolean,
        val ttsOn: Boolean,
        val earbudOnly: Boolean,
        val ecoOn: Boolean,
        val silentNotifications: Boolean = true
    )

    /** 조용한 곳 모드 ON 상태 값 — TTS OFF · 이어폰 전용 · eco ON(9초 슬립) */
    fun applyOn(): State = State(quietOn = true, ttsOn = false, earbudOnly = true, ecoOn = true, silentNotifications = true)

    /** 끄면 돌아갈 값 — 호출자가 보관해 둔 이전 TTS/이어폰 설정을 넘긴다 */
    fun applyOff(prevTtsOn: Boolean, prevEarbudOnly: Boolean, prevEcoOn: Boolean): State =
        State(quietOn = false, ttsOn = prevTtsOn, earbudOnly = prevEarbudOnly, ecoOn = prevEcoOn, silentNotifications = true)

    fun sleepMs(quietOn: Boolean): Long = if (quietOn) EcoModePolicy.SLEEP_AFTER_MS else EcoModePolicy.SLEEP_AFTER_MS

    fun statusLabel(quietOn: Boolean): String = if (quietOn) "🤫 조용한 곳" else ""
}
