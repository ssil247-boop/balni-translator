package com.balni.translator.glasses

import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.v174.SubtitleWaitingPolicy
import com.balni.translator.shared.v184.HudPeriodicRedrawPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.4 (`versionCode 17`) 안경 계약 —
 *  · `v1.8.4-GLASSES-PERIODIC-REDRAW-01`: HudView 가 attach~detach 동안, 잠들지 않았을 때만
 *    700ms(500~1000ms) 간격으로 `postInvalidate()` · detach·잠듦·onStop·onDestroy 에서 콜백 제거
 *  · 대기 화면 버전 표기 `v1.8.6 · b19` · 배경 0xFF000000 · 겹침 0건
 */
class V184GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `v1_8_4 ② HudView - attach~detach 동안 700ms postInvalidate · detach 시 removeCallbacks`() {
        val hv = glassesSrc("HudView.kt")
        assertTrue("정책 import", hv.contains("import com.balni.translator.shared.v184.HudPeriodicRedrawPolicy"))
        assertTrue("periodicRedrawAllowed 상태", hv.contains("@Volatile var periodicRedrawAllowed: Boolean = true"))
        assertTrue("attachedToWindow 상태", hv.contains("@Volatile private var attachedToWindow = false"))
        assertTrue("주기 Runnable", hv.contains("private val periodicRedraw = object : Runnable"))
        assertTrue("정책 shouldRedraw 가드", hv.contains("HudPeriodicRedrawPolicy.shouldRedraw(attachedToWindow, periodicRedrawAllowed)"))
        assertTrue("postInvalidate 호출", hv.contains("postInvalidate()"))
        assertTrue("정책 간격으로 재예약", hv.contains("postDelayed(this, HudPeriodicRedrawPolicy.nextDelayMs())"))

        val attached = hv.substringAfter("override fun onAttachedToWindow()").substringBefore("override fun onDetachedFromWindow()")
        assertTrue("onAttachedToWindow super 먼저", attached.indexOf("super.onAttachedToWindow()") in 0 until attached.indexOf("attachedToWindow = true"))
        assertTrue("attachedToWindow = true", attached.contains("attachedToWindow = true"))
        assertTrue("attach 시 예약", attached.contains("schedulePeriodicRedraw()"))

        val detached = hv.substringAfter("override fun onDetachedFromWindow()").substringBefore("var onSingleTap")
        assertTrue("detach 시 attachedToWindow = false", detached.contains("attachedToWindow = false"))
        assertTrue("detach 시 removeCallbacks(periodicRedraw)", detached.contains("removeCallbacks(periodicRedraw)"))
        assertTrue("detach 는 removeCallbacks 뒤 super", detached.indexOf("removeCallbacks(periodicRedraw)") < detached.indexOf("super.onDetachedFromWindow()"))

        val setter = hv.substringAfter("set(value) {").substringBefore("private val periodicRedraw")
        assertTrue("허용되면 예약", setter.contains("if (value) schedulePeriodicRedraw() else removeCallbacks(periodicRedraw)"))

        val schedule = hv.substringAfter("private fun schedulePeriodicRedraw()").substringBefore("override fun onAttachedToWindow()")
        assertTrue("예약 전 기존 콜백 제거", schedule.contains("removeCallbacks(periodicRedraw)"))
        assertTrue("정책 통과 시 postDelayed", schedule.contains("postDelayed(periodicRedraw, HudPeriodicRedrawPolicy.nextDelayMs())"))
    }

    @Test fun `v1_8_4 ② HudActivity - 잠들면 중지_깨면 재개 · onStart_onStop_onDestroy 에서 동기화`() {
        val ha = glassesSrc("HudActivity.kt")
        val sleepBlock = ha.substringAfter("if (can && !sleeping) {").substringBefore("private val batteryStaleCheck")
        assertTrue("잠들 때 periodicRedrawAllowed = false", sleepBlock.contains("sleeping = true") && sleepBlock.contains("hudView.periodicRedrawAllowed = false"))
        val touch = ha.substringAfter("private fun touchHudActivity()").substringBefore("private fun scheduleSleep()")
        assertTrue("깰 때 periodicRedrawAllowed = true", touch.contains("sleeping = false") && touch.contains("hudView.periodicRedrawAllowed = true"))
        val onStart = ha.substringAfter("override fun onStart()").substringBefore("override fun onStop()")
        assertTrue("onStart 에서 !sleeping 으로 동기화", onStart.contains("hudView.periodicRedrawAllowed = !sleeping"))
        val onStop = ha.substringAfter("override fun onStop()").substringBefore("private fun shutdown(")
        assertTrue("onStop 에서 중지", onStop.contains("hudView.periodicRedrawAllowed = false"))
        val onDestroy = ha.substringAfter("override fun onDestroy()").substringBefore("super.onDestroy()")
        assertTrue("onDestroy 에서 중지", onDestroy.contains("hudView.periodicRedrawAllowed = false"))
    }

    @Test fun `v1_8_4 ② 주기 정책 - 700ms 은 500~1000ms 범위(v1_8_5 기본 꺼짐) · 대기 화면 v1_8_5 b18 · 배경 0xFF000000 · 겹침 0건`() {
        assertTrue(HudPeriodicRedrawPolicy.INTERVAL_MS in 500L..1000L)
        assertEquals(700L, HudPeriodicRedrawPolicy.INTERVAL_MS)
        // v1.8.5 계약 변경(의도적): 잔광 증상 변화 0 → 내비와 1:1 로 주기 갱신 기본 끔(ENABLED=false)
        assertFalse(HudPeriodicRedrawPolicy.ENABLED)
        assertFalse(HudPeriodicRedrawPolicy.shouldRedraw(true, true))
        assertFalse(HudPeriodicRedrawPolicy.shouldRedraw(true, false))
        assertFalse(HudPeriodicRedrawPolicy.shouldRedraw(false, true))

        val label = SubtitleWaitingPolicy.versionLabel("1.8.6", 19)
        assertEquals("v1.8.6 · b19", label)
        val waiting = HudLayoutEngine.build(
            null,
            StatusMessage(connected = true, batteryPercent = 72, turn = "other", sessionActive = true),
            connected = true,
            versionLabel = label
        )
        assertEquals(0xFF000000.toInt(), waiting.background)
        assertNotNull("대기 화면 버전 표기 v1.8.6 · b19", waiting.texts.firstOrNull { it.text == "v1.8.6 · b19" })
        assertTrue("대기 화면 글자 모두 불투명", waiting.texts.all { (it.shade.argb ushr 24) == 0xFF })
        assertTrue("채움 박스 0건", waiting.boxes.none { it.filled })
        assertTrue("겹침 0건: ${HudOverlapChecker.check(waiting)}", HudOverlapChecker.check(waiting).isEmpty())
    }
}
