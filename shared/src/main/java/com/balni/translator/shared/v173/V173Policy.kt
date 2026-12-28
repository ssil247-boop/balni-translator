package com.balni.translator.shared.v173

/**
 * v1.7.3 (`versionCode 11`) 정책 — 순수 Kotlin/JVM.
 *
 * ① [HudPureBlackPolicy] — `v1.7.3-HUD-FORCE-PURE-BLACK-01`: 안경 HUD 바탕은 불투명 순수 검정 `#000000`(0xFF000000).
 *    단색 녹색 MicroLED 안경에서 RGB `#000000`(LED OFF)은 사람 눈에 투명하고, Android `Color.TRANSPARENT` 는
 *    OS/합성 레이어가 비쳐 옅은 녹색 잔광이 생긴다(v1.7 투명화 원복).
 * ② [ReplyHintDeferPolicy] — `v1.7.3-CONTINUOUS-TRANSLATE-DEFER-REPLY-01`: 상대방이 연속으로 말하는 동안에는
 *    답변힌트(`REPLY_WAIT`)를 억제하고 실시간 한국어 번역만 이어가다, 발화가 완전히 끝난
 *    (중간 조각 아님 + 대기열 0 + 상대 침묵) 뒤에 1회만 답변힌트를 표시한다.
 */
object HudPureBlackPolicy {
    /** 0xFF000000 — 알파 255 · RGB 0,0,0 */
    const val PURE_BLACK_ARGB: Int = 0xFF000000.toInt()
    const val HEX: String = "#000000"

    fun isPureBlack(argb: Int): Boolean = argb == PURE_BLACK_ARGB
    fun isOpaque(argb: Int): Boolean = (argb ushr 24) == 0xFF
}

/**
 * 연속 발화 중 답변힌트 지연 정책.
 *
 *  - **억제 조건(shouldDefer)**: ① 지금 처리 중인 요청이 분할 chunk(중간 조각)이거나
 *    ② `UtteranceQueue` 에 다음 조각/발화가 남아 있거나 ③ 상대가 아직 말하는 중(VAD speaking)일 때.
 *  - **보류 후보**: 억제된 결과에 답변 후보가 있으면 마지막까지 보관해 두었다가, 마지막 결과에 후보가 없으면
 *    그 후보를 1회만 사용한다(가능하면 누적 문맥 기준의 마지막 결과를 우선).
 */
object ReplyHintDeferPolicy {
    enum class Action {
        /** 이번 결과의 답변 후보를 지금 표시(REPLY_WAIT) */
        SHOW_CURRENT,
        /** 보관해 둔(앞 조각에서 나온) 답변 후보를 지금 1회 표시 */
        SHOW_DEFERRED,
        /** 아직 말이 이어지는 중 — 답변힌트를 보류하고 후보만 보관 */
        HOLD,
        /** 표시할 답변 후보 없음 */
        NONE
    }

    fun shouldDefer(partIntermediate: Boolean, queuePending: Boolean, otherSpeaking: Boolean): Boolean =
        partIntermediate || queuePending || otherSpeaking

    fun decide(hasCurrentOptions: Boolean, defer: Boolean, hasDeferred: Boolean): Action = when {
        defer -> if (hasCurrentOptions || hasDeferred) Action.HOLD else Action.NONE
        hasCurrentOptions -> Action.SHOW_CURRENT
        hasDeferred -> Action.SHOW_DEFERRED
        else -> Action.NONE
    }
}
