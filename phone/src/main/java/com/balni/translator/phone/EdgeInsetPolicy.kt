package com.balni.translator.phone

/**
 * v1.2 — edge-to-edge 상태바·내비게이션 바 인셋 정책.
 *
 * Android 15/16(`targetSdk 36`)은 앱 화면을 시스템 바 뒤까지 그리게 강제한다.
 * 상태바·컷아웃·내비게이션 바·키보드(IME) 인셋만큼 콘텐츠 패딩을 줘서
 * 헤더(`Balni 양방향 통역` · `⚙️`)와 설정 뒤로가기·하단 버튼이 가리지 않게 한다.
 */
object EdgeInsetPolicy {

    data class Padding(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /** 컨텐츠 패딩 — 위는 상태바(+컷아웃), 아래는 내비게이션 바와 키보드 중 큰 쪽 */
    fun padding(
        statusBarsTop: Int,
        navigationBarsBottom: Int,
        left: Int,
        right: Int,
        imeBottom: Int = 0
    ): Padding = Padding(
        left = left.coerceAtLeast(0),
        top = statusBarsTop.coerceAtLeast(0),
        right = right.coerceAtLeast(0),
        bottom = maxOf(navigationBarsBottom.coerceAtLeast(0), imeBottom.coerceAtLeast(0))
    )

    /** 인셋이 0이어도 최소 상태바 여백은 남긴다(일부 기기에서 인셋 보고가 늦을 때) */
    fun topWithFallback(statusBarsTop: Int, fallbackTopPx: Int): Int =
        if (statusBarsTop > 0) statusBarsTop else fallbackTopPx.coerceAtLeast(0)
}
