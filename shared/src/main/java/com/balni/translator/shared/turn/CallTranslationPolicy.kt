package com.balni.translator.shared.turn

/**
 * v1.5-CALL-MODE-01 — **전화 통역 모드**(명시적 옵트인).
 *
 *  · 기본은 v1.4 와 똑같이 **통화 중 마이크·TTS 차단**(`EchoGuard.callActive` → `micBlockReason`).
 *  · 사용자가 설정에서 `전화 통역 모드`를 켠 **그 세션에서만** 통화 중에도 턴 통역을 허용한다(스피커폰·이어피스).
 *  · 통화가 끝나면(`MODE_IN_CALL` 해제) 자동으로 꺼진다 — 다음 통화는 다시 명시적으로 켜야 한다.
 *  · 통화 중에는 에코 가드가 읽기 잠금·TTS 게이트를 그대로 적용하고, 한 번에 한 사람씩 턴으로만 듣는다.
 *  · 실기기 통화 음성 품질·에코·스피커폰 경로는 미확인(실기기 QA 필요).
 */
object CallTranslationPolicy {

    const val NAME = "전화 통역 모드"
    const val LABEL_ON = "☎ 전화 통역 모드 ON (이번 통화만)"
    const val LABEL_OFF = "☎ 전화 통역 모드 OFF (기본 차단)"
    const val NOTICE =
        "⚠ 전화 통역 모드 — 이번 세션에서만 통화 중에도 마이크·읽어 주기를 허용합니다. 통화가 끝나면 자동으로 꺼집니다. " +
            "상대에게 통역 앱을 통한 통화임을 미리 알려 주세요."
    const val SETTING_NOTE =
        "기본은 통화 중 마이크·읽어 주기 차단입니다. 이 스위치를 직접 켠 세션에서만 스피커폰·이어폰 통화를 턴으로 통역합니다. " +
        "통화가 끝나면 자동으로 꺼집니다. 실기기 통화 음질·에코는 미확인입니다."
    const val ENDED_NOTICE = "통화가 끝나 전화 통역 모드를 자동으로 껐습니다"

    /** 통화가 끝났으면 자동 해제 */
    fun shouldAutoOff(callEnded: Boolean, wasCallActive: Boolean): Boolean = callEnded && wasCallActive

    /**
     * v1.7.1-CALL-MODE-AUTO-OFF-FIX-01: 통화 활성을 처음 감지하면 "통화를 봤다" 표시(sawCall)를 세운다.
     * 통화 전에 미리 켜 둔 모드는 sawCall 이 서기 전까지 절대 자동 OFF 되지 않는다.
     */
    fun armOnCall(callActive: Boolean, callModeOn: Boolean, sawCall: Boolean): Boolean =
        if (callActive && callModeOn) true else sawCall

    /** 통화 활성을 한 번이라도 본 뒤 비활성으로 넘어간 전이에서만 자동 OFF */
    fun shouldAutoOffNow(callActive: Boolean, callModeOn: Boolean, sawCall: Boolean): Boolean =
        !callActive && callModeOn && sawCall

    fun toggleLabel(on: Boolean): String = if (on) LABEL_ON else LABEL_OFF
}
