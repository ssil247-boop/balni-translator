package com.balni.translator.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.7 (`versionCode 20`) 소스 계약 감사 —
 *  ① Live 자동 언어 감지가 `autoDetectedLang` 을 갱신하고 `me` 턴 전환 시 재연결로 이어진다
 *  ② 전 언어 순수 한글 발음(즉시 변환 + 경량 보강 + 필터) · 안경 1줄_균형 2줄
 *  ③ 배속 1.0~1.65(기본 1.35) · 50ms 청크 기본 ON · 16ms 스로틀 · ~42ms 버퍼 · 즉각 동시통역 지시문
 *  ④ 안경 진단 모드(설정 칩 → 상태 메시지 → 안경 HudView/HudActivity)
 */
class V187PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    @Test fun `v1_8_7 완결성 - 버전 1_8_7 code 20 · User-Agent 1_8_7 · v187 정책 파일`() {
        val p = projectFile("phone", "build.gradle.kts").readText()
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(p.contains("versionCode = 21"))
        assertTrue(p.contains("versionName = \"1.8.8\""))
        assertTrue(g.contains("versionCode = 21"))
        assertTrue(g.contains("versionName = \"1.8.8\""))
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue(lp.contains("const val USER_AGENT = \"BalniTranslator/1.8.8\""))
        assertTrue(projectFile("shared/src/main/java/com/balni/translator/shared/v187/V187Policy.kt").exists())
        assertTrue("같은 debug 서명", p.contains("signingConfig = signingConfigs.getByName(\"debug\")") && g.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
    }

    @Test fun `v1_8_7 ① Live 자동 언어 감지 - inputTranscription·확정 원문에서 갱신 · autoLangMode 일 때만 · ko 세션만 · 경량 보강`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("import com.balni.translator.shared.v187.LiveAutoLangV187"))
        val input = rt.substringAfter("private fun onLiveInputText(text: String)").substringBefore("private fun onLiveInterrupted()")
        assertTrue("부분 inputTranscription 에서 즉시 감지", input.contains("maybeAutoDetectLiveLang(acc.toString(), final = false)"))
        val detect = rt.substringAfter("private fun maybeAutoDetectLiveLang(text: String, final: Boolean)").substringBefore("private fun requestLiveLangRefine")
        assertTrue("autoLangMode 일 때만", detect.contains("if (!prefs.autoLangMode) return"))
        assertTrue("상대(ko) 세션 입력만 본다", detect.contains("if (liveSetupTarget != LiveTurnPolicy.KO) return"))
        assertTrue("스크립트+어휘 판별", detect.contains("LiveAutoLangV187.detect(clean)"))
        assertTrue("autoDetectedLang 갱신", detect.contains("autoDetectedLang = det.code"))
        assertTrue("변경 시 상태·알림", detect.contains("sendStatus()") && detect.contains("notifyListeners()"))
        assertTrue("근거 부족 시 경량 보강(v1.8.8: 듣는 중 보조 호출 가드)", detect.contains("LiveAutoRefineV188.shouldRefine(final, det.needsRefine, clean.length, liveLangRefineLen, now - liveLangRefineAtMs)"))
        val fin = rt.substringAfter("private fun finalizeLiveResult(text: String)").substringBefore("private fun liveHangulReading")
        assertTrue("확정 원문에서도 갱신(me 턴 아님)", fin.contains("if (!mine && prefs.autoLangMode) maybeAutoDetectLiveLang(inputText.ifBlank { text }, final = true)"))
        assertTrue("판별 뒤 lang = activeTargetLang()", fin.indexOf("maybeAutoDetectLiveLang(inputText.ifBlank") < fin.indexOf("val lang = activeTargetLang()"))
        val refine = rt.substringAfter("private fun requestLiveLangRefine(text: String)").substringBefore("private fun onLiveInterrupted()")
        assertTrue("경량 판별 요청", refine.contains("LiveAutoLangV187.buildRefineRequestJson(text)"))
        assertTrue("경량 판별 파싱", refine.contains("LiveAutoLangV187.parseRefineCode(res.text)"))
        assertTrue("세대 가드", refine.contains("seq == liveLangRefineSeq && gen == liveGeneration"))
        // me 턴 전환 시 syncLiveTargetWithTurn → desired = activeTargetLang() → 새 setup 재연결 경로 유지
        val sync = rt.substringAfter("private fun syncLiveTargetWithTurn()").substringBefore("private fun reconnectLiveForTurn")
        assertTrue(sync.contains("LiveTurnPolicy.targetForTurn(turnMachine.turn, activeTargetLang())"))
        assertTrue(rt.contains("LiveTurnPolicy.needsNewSession(liveSetupTarget, desired)"))
        assertTrue("turnSwitchNotice 로 연결", rt.contains("LiveTurnPolicy.turnSwitchNotice(desired, UiPolicy.langLabel(liveSetupTarget))"))
    }

    @Test fun `v1_8_7 ② 전 언어 순수 한글 발음 - 즉시 가나 + 전 언어 경량 보강 + 필터 · 안경 발음 줄 필터_축소_균형2줄`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("import com.balni.translator.shared.v187.PronHangulV187"))
        val reading = rt.substringAfter("private fun liveHangulReading(text: String)").substringBefore("private fun requestKanjiReadingIfNeeded")
        assertTrue("전 언어 즉시 변환(ja 가나)", reading.contains("PronHangulV187.instantReading(text, activeTargetLang())"))
        assertTrue("표시 전 순수 한글 필터", reading.contains("PronHangulV187.pureHangul(converted)"))
        val req = rt.substringAfter("private fun requestKanjiReadingIfNeeded(japaneseText: String, lang: String)").substringBefore("private fun applyLiveReadingHint")
        assertTrue("전 언어 보강 필요 판정", req.contains("PronHangulV187.needsHint(japaneseText, lang)"))
        assertTrue("전 언어 보강 요청", req.contains("PronHangulV187.buildPronRequestJson(japaneseText, lang)"))
        assertTrue("보강 응답 순수 한글 파싱", req.contains("PronHangulV187.parsePronResponse(res.text)"))
        val apply = rt.substringAfter("private fun applyLiveReadingHint(japaneseText: String, reading: String)").substringBefore("fun liveLatencyLine()")
        assertTrue("보강 결과도 필터", apply.contains("val pure = PronHangulV187.pureHangul(reading)"))
        assertTrue("한글 없으면 버림", apply.contains("if (pure.isBlank()) return"))
        // 안경 레이아웃 — 발음 줄 필터 + PronHangulV187.layout
        val engine = sharedSrc("hud/HudLayoutEngine.kt")
        assertTrue(engine.contains("PronHangulV187.pureHangul(pronRaw0)"))
        assertTrue(engine.contains("PronHangulV187.layout(pronRaw, pronMaxW, pronFont, BUBBLE_FONT_PRON_MIN * scale)"))
        assertTrue(engine.contains("BUBBLE_FONT_PRON_MIN * scale"))
        assertTrue(engine.contains("pronFontUsed"))
        // 페이지 분할도 가독 하한 20px · 2줄 기준
        val page = sharedSrc("hud/BubblePagePolicy.kt")
        assertTrue(page.contains("MINE_PRON_FONT_MIN"))
        assertTrue(page.contains("const val MINE_PRON_LINES = 2"))
        assertTrue(page.contains("TextCut.paginate(pron, pronWidth(), MINE_PRON_FONT_MIN, pronLines,"))
    }

    @Test fun `v1_8_7 ③ 빠른 음성·글자 - 16ms 스로틀 · 50ms 기본 ON · 버퍼 ~42ms · 배속 1_65 · TTS 2_0 클램프`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("import com.balni.translator.shared.v187.LiveSubtitleThrottleV187"))
        val block = rt.substringAfter("private val streamingThrottle = com.balni.translator.shared.turn.HudSendThrottle(").substringBefore(")")
        assertTrue("16ms 스로틀", block.contains("LiveSubtitleThrottleV187.SUBTITLE_THROTTLE_MS"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue("50ms 청크 기본 ON", prefs.contains("com.balni.translator.shared.v187.LiveFastChunkV187.DEFAULT_ON"))
        assertTrue("배속 정규화(기본 1.35)", prefs.contains("LiveSpeechRatePolicy.normalize(sp.getString(\"live_speech_rate\""))
        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue(client.contains("import com.balni.translator.shared.v187.LiveOutputBufferV187"))
        assertTrue("재생 시작 버퍼 최소화", client.contains(".setBufferSizeInBytes(LiveOutputBufferV187.outputBufferBytes(rate, minBuf))"))
        assertTrue("음높이 유지 배속", client.contains("PlaybackParams().setSpeed(req).setPitch(1.0f)"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue("TTS 1.65× 전달", svc.contains("engine.setSpeechRate(rate.coerceIn(0.5f, 2.0f))"))
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue("즉각 동시통역 지시문", lp.contains("LiveInterpreterToneV187.instruction("))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue("설정 기본 1.35 안내", settings.contains("기본 1.35×"))
        assertTrue("50ms 기본 ON 라벨", settings.contains("초저지연 50ms 오디오 청크 (기본 ON"))
    }

    @Test fun `v1_8_7 ④ 안경 녹색 사각형 진단 - 설정 칩 · Prefs · 상태 메시지 · 안경 반영`() {
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("hudDiagButtons"))
        assertTrue(settings.contains("HudDiagV187.MODES"))
        assertTrue(settings.contains("TranslatorRuntime.prefs.hudDiagMode = dm"))
        assertTrue(settings.contains("TranslatorRuntime.sendStatus()"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("var hudDiagMode: String"))
        assertTrue(prefs.contains("hud_diag_mode"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        val status = rt.substringAfter("private fun buildStatusMessage").substringBefore("fun sendStatus")
        assertTrue("상태 메시지에 diagMode", status.contains("diagMode = prefs.hudDiagMode"))
        val codec = sharedSrc("protocol/TranslatorCodec.kt")
        assertTrue(codec.contains("const val DIAG = \"diag\""))
        assertTrue(codec.contains("val diagMode: String = \"off\""))
        assertTrue(codec.contains("Protocol.DIAG"))
        val hv = projectFile("glasses", "src/main/java/com/balni/translator/glasses/HudView.kt").readText()
        assertTrue(hv.contains("drawBlackBitmapOverlay"))
        assertTrue(hv.contains("drawDensePatternOverlay"))
        assertTrue(hv.contains("HudDiagV187.showInfo(diag)"))
        val ha = projectFile("glasses", "src/main/java/com/balni/translator/glasses/HudActivity.kt").readText()
        assertTrue(ha.contains("updateDiagLine()"))
        assertTrue(ha.contains("HudDiagV187.formatLine("))
        val hs = projectFile("glasses", "src/main/java/com/balni/translator/glasses/HudState.kt").readText()
        assertTrue(hs.contains("fun diagModeForHud(): String"))
        // 기본 끄기 — 진단 코드는 평소 경로를 바꾸지 않는다
        assertFalse(hv.contains("if (true)"))
    }
}
