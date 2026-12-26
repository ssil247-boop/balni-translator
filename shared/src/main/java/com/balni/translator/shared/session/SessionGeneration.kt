package com.balni.translator.shared.session

/**
 * v1.7.1-SESSION-GEN-GUARD-01 — **세션 세대 토큰** (순수 Kotlin/JVM).
 *
 *  · [bump] 는 세션을 시작·종료할 때마다 값을 1 올린다. 요청을 보낼 때 [current] 를 잡아 두고,
 *    응답이 돌아왔을 때 [isCurrent] 로 확인해 **세션이 끝난 뒤 늦게 도착한 응답**을 버린다.
 *  · 이렇게 버리면 초기화된 `lastResult`·대화 기록·`prefs.last*`·안경 자막이 되살아나거나
 *    새 세션을 교란하는 일(프라이버시 위반)을 막는다.
 */
class SessionGeneration {
    @Volatile var value: Int = 0
        private set

    fun current(): Int = value

    fun bump(): Int {
        value = value + 1
        return value
    }

    fun isCurrent(gen: Int): Boolean = gen == value
}
