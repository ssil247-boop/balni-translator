package com.balni.translator.shared.turn

/**
 * v1.4 #21 — 무음 자동 일시정지(대기) — 배터리·무료 한도 절약.
 *
 *  · 설정 `무음 대기: 끄기 / 1분 / 3분` (기본 3분).
 *  · 대화 무음이 이어지면 마이크 녹음·번역 대기만 멈추고 **전경 서비스는 유지**한다.
 *    알림/상태줄 문구: `대기 중 — 안경 1탭 또는 말 걸면 재개`.
 *  · 통화·TTS 재생 중·번역 대기 중·읽기 잠금 중·답장 대기 중에는 대기로 들어가지 않는다.
 *  · 안경 1탭·폰 버튼·소리 감지로 재개한다(재개 지연 1초 이내 목표 — 탭은 즉시).
 *  · 안경 연결 끊김과 혼동하지 않게 상태줄에 `대기 중`을 따로 표시한다.
 */
object IdlePausePolicy {

    const val OFF = "off"
    const val ONE_MIN = "1m"
    const val THREE_MIN = "3m"
    const val DEFAULT = THREE_MIN

    val MODES = listOf(OFF, ONE_MIN, THREE_MIN)

    fun normalize(mode: String?): String = if (mode in MODES) mode!! else DEFAULT

    fun label(mode: String?): String = when (normalize(mode)) {
        OFF -> "끄기"
        ONE_MIN -> "1분"
        else -> "3분"
    }

    fun intervalMs(mode: String?): Long = when (normalize(mode)) {
        OFF -> 0L
        ONE_MIN -> 60_000L
        else -> 180_000L
    }

    const val PAUSED_LINE = "대기 중 — 안경 1탭 또는 말 걸면 재개"
    const val NOTIFICATION_PAUSED = "대기 중 — 안경 1탭 또는 말 걸면 재개"
    const val RESUME_SOUND_RMS = 320.0
    const val RESUME_SOUND_FRAMES = 3

    /** 지금 대기로 들어가도 되는가 — 통화·TTS·번역 중·읽기 잠금·답장 대기·안내 중에는 금지 */
    fun shouldPause(
        mode: String?,
        sessionActive: Boolean,
        idleMs: Long,
        pendingRequest: Boolean = false,
        ttsPlaying: Boolean = false,
        callActive: Boolean = false,
        readingLocked: Boolean = false,
        replyWaiting: Boolean = false,
        noticeShowing: Boolean = false
    ): Boolean {
        val interval = intervalMs(mode)
        if (interval <= 0L || !sessionActive) return false
        if (pendingRequest || ttsPlaying || callActive || readingLocked || replyWaiting || noticeShowing) return false
        return idleMs >= interval
    }

    /** 소리 감지 재개 — 연속 [RESUME_SOUND_FRAMES] 프레임이 [RESUME_SOUND_RMS] 이상이면 재개 */
    fun soundResume(streak: Int, rms: Double): Boolean = streak >= RESUME_SOUND_FRAMES && rms >= RESUME_SOUND_RMS
}
