package com.balni.translator.shared

import com.balni.translator.shared.v186.LiveSpeechRatePolicy
import com.balni.translator.shared.v188.AutoDetectRestartV188
import com.balni.translator.shared.v188.LiveAutoRefineV188
import com.balni.translator.shared.v188.SpeechRateHintV188
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.8.8 (`versionCode 21`) 정책 — 순수 Kotlin/JVM.
 *  ① `v1.8.8-KEEP-AUTODETECT-ACROSS-RESTART-01`: 정지→재시작(startSession) 때 자동 감지 언어(예 es) 유지,
 *     대상 언어를 직접 바꾸거나(onTargetLangChanged) 자동 감지 모드를 끌 때만 리셋.
 *  ② 보강: 듣는 중(final=false)에도 needsRefine + 충분한 길이면 경량 판별 1회(성장량·쿨다운 중복 방지).
 *  ③ `v1.8.8-SPEECH-RATE-DEFAULT-135-01`: 배속 기본 1.35× 고정 · 1.5×/1.65× `(씹힘 주의)` 라벨(값은 유지).
 */
class V188SharedFeatureTest {

    // ── ① 재시작 시 자동 감지 언어 유지 ─────────────────────────────

    @Test fun `v1_8_8 ① startSession - 자동 감지 모드면 autoDetectedLang 유지, 아니면 리셋`() {
        assertFalse("자동 감지 모드에서는 지우지 않는다", AutoDetectRestartV188.shouldResetOnStart(true))
        assertTrue("자동 감지 모드가 꺼져 있으면 지운다", AutoDetectRestartV188.shouldResetOnStart(false))
        // 스페인어 감지 → 정지 → 재시작: 그대로 es
        assertEquals("es", AutoDetectRestartV188.carried(true, "es"))
        assertEquals("es", AutoDetectRestartV188.carried(true, " ES "))
        assertEquals("", AutoDetectRestartV188.carried(false, "es"))
        assertEquals("", AutoDetectRestartV188.carried(true, ""))
        // 사용자가 대상 언어를 직접 바꾸거나 자동 감지 모드를 끌 때만 리셋
        assertEquals("", AutoDetectRestartV188.resetOnManualChange())
    }

    @Test fun `v1_8_8 ① 재시작 후 me 턴 대상 언어 - 감지 언어 es 유지 · 수동 변경 뒤에만 ja 로 돌아간다`() {
        // 감지 → 재시작 → 내 말: 기본값 ja 가 아니라 방금 감지한 es 그대로
        val afterRestart = AutoDetectRestartV188.carried(true, "es")
        assertEquals("es", afterRestart)
        assertEquals("es", AutoDetectRestartV188.activeTargetAfterRestart(true, afterRestart, "ja"))
        assertEquals("de", AutoDetectRestartV188.activeTargetAfterRestart(true, "de", "ja"))
        // 대상 언어를 직접 바꾸면(onTargetLangChanged) 리셋 → 기본값 ja
        val afterManual = AutoDetectRestartV188.resetOnManualChange()
        assertEquals("ja", AutoDetectRestartV188.activeTargetAfterRestart(true, afterManual, "ja"))
        // 자동 감지 모드를 끄면 리셋 → 기본값 ja
        assertEquals("ja", AutoDetectRestartV188.activeTargetAfterRestart(false, "es", "ja"))
        // ko(한국어)는 대상 언어로 쓰지 않는다
        assertEquals("ja", AutoDetectRestartV188.activeTargetAfterRestart(true, "ko", "ja"))
        assertEquals("ja", AutoDetectRestartV188.activeTargetAfterRestart(true, "  ", "ja"))
    }

    // ── ② 듣는 중 보조 판별 가드 ────────────────────────────────────

    @Test fun `v1_8_8 ② 듣는 중 보조 판별 - needsRefine 일 때만 · 길이 하한 · 성장량_쿨다운 중복 방지`() {
        // needsRefine 이 아니면 확정이어도 호출하지 않는다
        assertFalse(LiveAutoRefineV188.shouldRefine(final = true, needsRefine = false, textLen = 40, lastRefineLen = 0, sinceLastMs = 0L))
        assertFalse(LiveAutoRefineV188.shouldRefine(final = false, needsRefine = false, textLen = 40, lastRefineLen = 0, sinceLastMs = 9_999L))
        // 확정(final = true)이면 길이와 무관하게 1회 보강
        assertTrue(LiveAutoRefineV188.shouldRefine(final = true, needsRefine = true, textLen = 3, lastRefineLen = 0, sinceLastMs = 0L))
        // 듣는 중: 12자 미만은 보류
        assertFalse(LiveAutoRefineV188.shouldRefine(final = false, needsRefine = true, textLen = 11, lastRefineLen = 0, sinceLastMs = 9_999L))
        // 12자 이상 첫 1회는 호출
        assertTrue(LiveAutoRefineV188.shouldRefine(final = false, needsRefine = true, textLen = 12, lastRefineLen = 0, sinceLastMs = 0L))
        // 같은 글자 수·조금 늘어난 조각에서 반복 호출 금지(성장 < 10 · 쿨다운 < 5초)
        assertFalse(LiveAutoRefineV188.shouldRefine(final = false, needsRefine = true, textLen = 12, lastRefineLen = 12, sinceLastMs = 1_000L))
        assertFalse(LiveAutoRefineV188.shouldRefine(final = false, needsRefine = true, textLen = 21, lastRefineLen = 12, sinceLastMs = 2_000L))
        // 10자 이상 늘어나면 다시 1회
        assertTrue(LiveAutoRefineV188.shouldRefine(final = false, needsRefine = true, textLen = 22, lastRefineLen = 12, sinceLastMs = 2_000L))
        // 5초 쿨다운이 지나면 길이가 그대로여도 다시 1회
        assertTrue(LiveAutoRefineV188.shouldRefine(final = false, needsRefine = true, textLen = 12, lastRefineLen = 12, sinceLastMs = 5_000L))
        assertEquals(12, LiveAutoRefineV188.MIN_MID_CHARS)
        assertEquals(10, LiveAutoRefineV188.MIN_NEW_CHARS)
        assertEquals(5_000L, LiveAutoRefineV188.COOLDOWN_MS)
    }

    // ── ③ 배속 기본 1.35× 고정 + 1.5×/1.65× (씹힘 주의) ─────────────

    @Test fun `v1_8_8 ③ 배속 - 기본 1_35 고정 · 1_5_1_65 씹힘 주의 라벨 · 값 자체는 유지`() {
        assertEquals("1.35", LiveSpeechRatePolicy.DEFAULT_RATE_KEY)
        assertEquals(1.35f, LiveSpeechRatePolicy.rate(null), 0.0001f)
        assertEquals(1.35f, LiveSpeechRatePolicy.rate("알수없음"), 0.0001f)
        // 기존 저장값 1.5× / 1.65× 는 정상 동작(값 유지)
        assertEquals("1.5", LiveSpeechRatePolicy.normalize("1.5"))
        assertEquals("1.65", LiveSpeechRatePolicy.normalize("1.65"))
        assertEquals(1.5f, LiveSpeechRatePolicy.rate("1.5"), 0.0001f)
        assertEquals(1.65f, LiveSpeechRatePolicy.rate("1.65"), 0.0001f)
        // 라벨 — 1.35 만 (권장), 1.5·1.65 는 (씹힘 주의)
        assertEquals("1.35× (권장)", LiveSpeechRatePolicy.label("1.35"))
        assertEquals("1.25×", LiveSpeechRatePolicy.label("1.25"))
        assertEquals("1.0×", LiveSpeechRatePolicy.label("1.0"))
        assertEquals("1.15×", LiveSpeechRatePolicy.label("1.15"))
        assertEquals("1.5× (씹힘 주의)", LiveSpeechRatePolicy.label("1.5"))
        assertEquals("1.65× (씹힘 주의)", LiveSpeechRatePolicy.label("1.65"))
        assertFalse(LiveSpeechRatePolicy.isCautionRate("1.35"))
        assertFalse(LiveSpeechRatePolicy.isCautionRate("1.25"))
        assertTrue(LiveSpeechRatePolicy.isCautionRate("1.5"))
        assertTrue(LiveSpeechRatePolicy.isCautionRate("1.65"))
        // 안내 문구
        assertTrue(SpeechRateHintV188.NOTE.contains("1.35×"))
        assertTrue(SpeechRateHintV188.NOTE.contains("(씹힘 주의)"))
        assertEquals(" (씹힘 주의)", SpeechRateHintV188.CAUTION_SUFFIX)
        assertTrue(SpeechRateHintV188.isCaution("1.5"))
        assertTrue(SpeechRateHintV188.isCaution("1.65"))
        assertFalse(SpeechRateHintV188.isCaution("1.35"))
        assertEquals(" (씹힘 주의)", SpeechRateHintV188.cautionSuffix("1.5"))
        assertEquals("", SpeechRateHintV188.cautionSuffix("1.35"))
    }
}
