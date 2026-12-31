package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.8 (`versionCode 21`) 소스 계약 감사 —
 *  ① `v1.8.8-KEEP-AUTODETECT-ACROSS-RESTART-01`: startSession 에서 자동 감지 모드면 autoDetectedLang 유지
 *     (onTargetLangChanged 에서만 리셋) · 재시작 뒤 me 턴은 activeTargetLang()(예 es) 그대로 · 듣는 중 보조 판별 가드
 *  ② `v1.8.8-SPEECH-RATE-DEFAULT-135-01`: 배속 기본 1.35× 고정 · 설정 라벨/안내에 (씹힘 주의)
 *  ③ `v1.8.8-GLASSES-GREEN-RECT-FW-LEVEL-01`: 진단 모드 기본 off 유지(추측 수정 없음)
 */
class V188PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    @Test fun `v1_8_8 완결성 - 버전 1_8_8 code 21 · User-Agent 1_8_8 · v188 정책 파일`() {
        val p = projectFile("phone", "build.gradle.kts").readText()
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(p.contains("versionCode = 21"))
        assertTrue(p.contains("versionName = \"1.8.8\""))
        assertTrue(g.contains("versionCode = 21"))
        assertTrue(g.contains("versionName = \"1.8.8\""))
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue(lp.contains("const val USER_AGENT = \"BalniTranslator/1.8.8\""))
        assertTrue(projectFile("shared/src/main/java/com/balni/translator/shared/v188/V188Policy.kt").exists())
        assertTrue("같은 debug 서명", p.contains("signingConfig = signingConfigs.getByName(\"debug\")") && g.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
    }

    @Test fun `v1_8_8 ① 정지_재시작 autoDetectedLang 유지 - startSession 은 자동 감지 모드일 때만 유지 · onTargetLangChanged 에서만 리셋`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("import com.balni.translator.shared.v188.AutoDetectRestartV188"))
        assertTrue(rt.contains("import com.balni.translator.shared.v188.LiveAutoRefineV188"))
        val start = rt.substringAfter("fun startSession()").substringBefore("fun stopSession()")
        assertTrue("startSession 은 자동 감지 모드일 때 기존 감지 언어 유지", start.contains("autoDetectedLang = AutoDetectRestartV188.carried(prefs.autoLangMode, autoDetectedLang)"))
        assertFalse("startSession 에서 무조건 지우지 않는다", start.contains("autoDetectedLang = \"\""))
        assertTrue("재시작 뒤 턴별 대상 언어 유지", restOfStartPath(rt))
        val stop = rt.substringAfter("fun stopSession()").substringBefore("private fun wipeRecentData()")
        assertFalse("stopSession 은 감지 언어를 지우지 않는다", stop.contains("autoDetectedLang ="))
        val changed = rt.substringAfter("fun onTargetLangChanged()").substringBefore("fun onMicPolicyChanged()")
        assertTrue("대상 언어를 직접 바꾸면 리셋", changed.contains("autoDetectedLang = \"" + "\""))
        val active = rt.substringAfter("private fun activeTargetLang(): String =").substringBefore("fun requestRescue()")
        assertTrue("activeTargetLang 은 감지 언어 우선", active.contains("AutoLangDetect.effectiveTargetLang(prefs.autoLangMode, autoDetectedLang, prefs.targetLang)"))
        val liveStart = rt.substringAfter("fun startLiveTranslator()").substringBefore("fun stopLiveTranslator()")
        assertTrue("Live 시작도 턴 + activeTargetLang() 기준", liveStart.contains("val desired = LiveTurnPolicy.targetForTurn(turnMachine.turn, activeTargetLang())"))
        val sync = rt.substringAfter("private fun syncLiveTargetWithTurn()").substringBefore("private fun reconnectLiveForTurn")
        assertTrue("me 턴 전환 시 새 setup 재연결", sync.contains("LiveTurnPolicy.targetForTurn(turnMachine.turn, activeTargetLang())"))
    }

    private fun restOfStartPath(rt: String): Boolean =
        rt.substringAfter("private fun startLiveTranslator()").substringBefore("fun stopLiveTranslator()")
            .contains("LiveTurnPolicy.targetForTurn(turnMachine.turn, activeTargetLang())")

    @Test fun `v1_8_8 ① 듣는 중 보조 판별 - LiveAutoRefineV188 가드 · 중복 방지 글자수_시각 기록 · 재시작 시 초기화`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val detect = rt.substringAfter("private fun maybeAutoDetectLiveLang(text: String, final: Boolean)").substringBefore("private fun requestLiveLangRefine")
        assertTrue("보조 판별 가드", detect.contains("LiveAutoRefineV188.shouldRefine(final, det.needsRefine, clean.length, liveLangRefineLen, now - liveLangRefineAtMs)"))
        assertTrue("마지막 호출 글자수 기록", detect.contains("liveLangRefineLen = clean.length"))
        assertTrue("마지막 호출 시각 기록", detect.contains("liveLangRefineAtMs = now"))
        val start = rt.substringAfter("fun startSession()").substringBefore("fun stopSession()")
        assertTrue("세션 시작 시 보조 판별 가드 초기화", start.contains("liveLangRefineLen = 0") && start.contains("liveLangRefineAtMs = 0L"))
        val refine = rt.substringAfter("private fun requestLiveLangRefine(text: String)").substringBefore("private fun onLiveInterrupted()")
        assertTrue("요청 시각 기록", refine.contains("liveLangRefineAtMs = System.currentTimeMillis()"))
    }

    @Test fun `v1_8_8 ② 배속 기본 1_35 고정 - 설정 칩 라벨은 LiveSpeechRatePolicy_label · 안내에 씹힘 주의`() {
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue("칩 라벨은 정책 label 사용(1.5·1.65 → 씹힘 주의)", settings.contains("LiveSpeechRatePolicy.label(r)"))
        assertTrue("안내 문구는 SpeechRateHintV188.NOTE", settings.contains("com.balni.translator.shared.v188.SpeechRateHintV188.NOTE"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue("기본값은 정책 DEFAULT_RATE_KEY(1.35)", prefs.contains("LiveSpeechRatePolicy.DEFAULT_RATE_KEY"))
        assertTrue("저장값도 normalize 로 유지(1.5·1.65 보존)", prefs.contains("LiveSpeechRatePolicy.normalize(sp.getString(\"live_speech_rate\""))
        val v186 = sharedSrc("v186/V186Policy.kt")
        assertTrue("1.5·1.65 라벨에 (씹힘 주의)", v186.contains("SpeechRateHintV188.CAUTION_SUFFIX"))
    }

    @Test fun `v1_8_8 ③ 안경 녹색 사각형 - 추측 수정 없음 · 진단 모드 기본 off 유지`() {
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("HudDiagV187.DEFAULT_MODE"))
        val v187 = sharedSrc("v187/V187Policy.kt")
        assertTrue(v187.contains("object HudDiagV187"))
        assertTrue("기본 모드 off 유지", v187.contains("const val DEFAULT_MODE = MODE_OFF") && v187.contains("const val MODE_OFF = \"off\""))
        val doc = projectFile("docs", "translator-v1-8-7-green-rect-diff.md").readText()
        assertTrue("실측 기록: Br0.07/0.07 f 0", doc.contains("Br0.07/0.07 f 0"))
        assertTrue("실측 기록: 검정 비트맵(D14) 재현", doc.contains("검정 비트맵") && doc.contains("D14"))
        assertTrue("실측 기록: 밝은 패턴(D16) 재현", doc.contains("밝은 패턴") && doc.contains("D16"))
        assertTrue("실측 기록: 밝기 100% 도 녹색 유지", doc.contains("100%"))
    }
}
