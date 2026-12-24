package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Balni 양방향 통역 v1.2 폰 앱 정적 감사 —
 * 언어칩 4개+14개 그리드 · 가독성/터치 타깃 · P0-04/05 · P1-08/09/10 · P2 묶음 ·
 * 3초 자동 이어듣기 · 블루투스 이어폰 TTS · API 사용량(추정치) · 제목/상태줄.
 */
class V12PhoneAuditTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone/$name").readText()

    @Test fun `v1_2 1 - 언어칩 4개(QUICK_LANGS) · 14개 2열 그리드 · 칩 48dp·한줄`() {
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("for ((i, code) in UiPolicy.QUICK_LANGS.withIndex())"))
        assertFalse("메인 루프가 14개 LANG_CHIPS 를 그대로 쓰면 안 된다", main.contains("for ((i, code) in UiPolicy.LANG_CHIPS.withIndex())"))
        assertTrue(main.contains("btnLangMore"))
        // 그리드 다이얼로그(2열)
        val dlg = main.substring(main.indexOf("private fun showLanguageDialog()"), main.indexOf("private fun showSettingsPopup()"))
        assertTrue(dlg.contains("if (i % 2 == 0)"))
        assertTrue(dlg.contains("minHeight = dp(56)"))
        assertTrue(dlg.contains("Prefs.SUPPORTED_TARGET_LANGS"))
        // 칩 스타일: 한 줄, 말줄임 없음, 48dp 이상, 충분한 패딩
        val chip = main.substring(main.indexOf("private fun chipButton"), main.indexOf("private fun turnButton"))
        assertTrue(chip.contains("maxLines = 1"))
        assertTrue(chip.contains("ellipsize = null"))
        assertTrue(chip.contains("minHeight = dp(48)"))
        assertTrue(Regex("textSize = 1[5-9]f").containsMatchIn(chip))
    }

    @Test fun `v1_2 2 - 가독성 상향(15sp 미만 본문 없음) · 터치 타깃 48dp · 타이틀·버튼`() {
        val main = phoneSrc("MainActivity.kt")
        assertFalse("11.5sp 잔존", main.contains("11.5f"))
        assertFalse("hudNote 메인 노출 제거(P0-07)", main.contains("UiPolicy.hudNote()"))
        assertTrue("⚙ 48dp", main.contains("LinearLayout.LayoutParams(dp(48), dp(48))"))
        assertTrue("보여주기 56dp", main.contains("LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56))"))
        assertTrue("턴 버튼 64dp", main.contains("dp(64)"))
        assertTrue("본문 16sp", main.contains("tvOriginal = textView(\"\", 16f"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue("설정 뒤로 48dp", settings.contains("LinearLayout.LayoutParams(dp(48), dp(48))"))
        assertTrue("설정 칩 48dp", settings.contains("minHeight = dp(48)"))
    }

    @Test fun `v1_2 P1_10 - 설정 Switch 라벨 중복 제거(9개)`() {
        val settings = phoneSrc("SettingsActivity.kt")
        assertFalse(
            "newSwitch(...).apply { text = ... } 가 남아 있으면 라벨이 두 번 표시된다",
            Regex("newSwitch\\(R\\.id\\.\\w+\\)\\.apply \\{ text =").containsMatchIn(settings)
        )
        for (id in listOf("swTts", "swAutoDetect", "swGlassesLink", "swAutoPush", "swOnDeviceOnly", "swSecureFlag", "swNightMode", "swSessionLog", "swUpdateAutoPush")) {
            assertTrue("$id 는 newSwitch($id 로 생성", settings.contains("newSwitch(R.id.$id)"))
        }
    }

    @Test fun `v1_2 P0_05 - 권한 허용 후 SPP 서버 재기동 · 첫 설치 순서 · onResume 재기동`() {
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("TranslatorRuntime.ensureLinkRunning()"))
        assertFalse(main.contains("!TranslatorRuntime.linkServiceActive) TranslatorRuntime.startLink()"))
        assertTrue("첫 설치에는 권한 확인 뒤 startLink", main.contains("if (TranslatorRuntime.prefs.glassesLinkOn && missingRuntimePermissions().isEmpty()) TranslatorRuntime.startLink()"))
        // onResume 에서 재기동(P2-13)
        val resume = main.substring(main.indexOf("override fun onResume()"), main.indexOf("private fun applySecureFlag()"))
        assertTrue(resume.contains("TranslatorRuntime.ensureLinkRunning()"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        val ensure = rt.substring(rt.indexOf("fun ensureLinkRunning()"), rt.indexOf("fun stopLink()"))
        assertTrue(ensure.contains("link?.start()"))
        assertTrue(ensure.contains("GlassesLinkService.start(appContext)"))
        val svc = phoneSrc("GlassesLinkService.kt")
        assertTrue(svc.contains("TranslatorRuntime.ensureLinkRunning()"))
    }

    @Test fun `v1_2 P1_08 P1_09 P2_09 - notice·오류 안내 유지 · replay 중복 제거 · 언어 변경 초기화`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val outcome = rt.substring(rt.indexOf("private fun handleOutcome("), rt.indexOf("private fun applyResult("))
        assertTrue("오류·SAFETY 안내를 안경에도 보낸다", outcome.contains("sendStatus(lastError.take(44))"))
        val lang = rt.substring(rt.indexOf("fun onTargetLangChanged()"), rt.indexOf("fun clearRecentTranslations()"))
        assertTrue("언어 변경 시 이전 결과 삭제", lang.contains("lastResult = null"))
        assertTrue("언어 변경 시 replayJson 정리", lang.contains("glassesLink?.replayJson = null"))
        assertTrue(lang.contains("prefs.clearRecentTranslations()"))
        val link = phoneSrc("GlassesLink.kt")
        assertFalse(link.contains("replayJson?.let { sendTo(writer, it); replayJson = null }"))
        // HudState/레이아웃(공통)에서 notice 표시 — HudView 가 noticeForHud 를 그대로 넘긴다
        assertTrue(projectFile("glasses", "src/main/java/com/balni/translator/glasses/HudView.kt").readText().contains("notice = state.noticeForHud()"))
    }

    @Test fun `v1_2 3 - 폰 상태줄에 안경 배터리 % · battery 수신 · 5분 오래됨`() {
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("rt.glassesBatteryFresh(now)"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("Protocol.MessageType.BATTERY"))
        assertTrue(rt.contains("TranslatorCodec.decodeBattery(line)"))
        assertTrue(rt.contains("GLASSES_BATTERY_STALE_MS = 300_000L"))
        assertTrue(rt.contains("batteryPercent = glassesBatteryFresh()"))
        val policy = phoneSrc("UiPolicy.kt")
        assertTrue(policy.contains("배터리 --%"))
        assertTrue(policy.contains("배터리 \${glassesBattery}%"))
    }

    @Test fun `v1_2 5-1 - 3초 자동 이어듣기 토글 · 대기 · 타임아웃`() {
        val prefs = phoneSrc("Prefs.kt")
        // v1.3 ④: 자동 턴 전환 기본 OFF (수동 1탭 전환 기본)
        assertTrue(prefs.contains("const val DEFAULT_AUTO_CONTINUE_3S = false"))
        assertTrue(prefs.contains("var autoContinue3s"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("private const val AUTO_CONTINUE_MS = 3_000L"))
        assertTrue(rt.contains("armAutoContinue()"))
        assertTrue(rt.contains("cancelAutoContinue()"))
        assertTrue(rt.contains("TurnEvent.AUTO_CONTINUE_TIMEOUT"))
        assertTrue(rt.contains("prefs.autoContinue3s"))
        assertTrue(rt.contains("autoContinue = autoContinueArmed"))
        // 60대 턴 연장: 6초/8초
        assertTrue(rt.contains("scheduleDisplayDone(if (pages.size > 1) 8_000L else 6_000L)"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("swAutoContinue"))
        assertTrue(settings.contains("TranslatorRuntime.prefs.autoContinue3s = checked"))
    }

    @Test fun `v1_2 5-2 - 블루투스 이어폰 TTS · 이어폰 전용 · 포커스 반납 · 속도`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("fun speak(") && svc.contains("rate: Float = 1.0f") && svc.contains("lang: String = \"ko\""))
        assertTrue(svc.contains("hasBluetoothAudioOutput()"))
        assertTrue(svc.contains("TYPE_BLUETOOTH_A2DP"))
        assertTrue(svc.contains("prefs.earbudOnly"))
        assertTrue(svc.contains("releaseTtsAudioFocus()"))
        assertTrue(svc.contains("engine.setSpeechRate("))
        assertTrue(svc.contains("setUsage(android.media.AudioAttributes.USAGE_MEDIA)"))
        // TTS 재생 중 마이크 자동 일시정지(기존 TTS_START → LOCKED + echoGuard.ttsPlaying)
        assertTrue(svc.contains("rt.echoGuard.onTtsStart(now)"))
        assertTrue(svc.contains("TurnEvent.TTS_START"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("swEarbudOnly"))
        assertTrue(settings.contains("TranslatorRuntime.prefs.earbudOnly = checked"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("var earbudOnly"))
        assertTrue(projectFile("glasses", "src/main/java/com/balni/translator/glasses/HudActivity.kt").readText().contains("sendBattery"))
    }

    @Test fun `v1_2 5-3 - API 사용량 확인(추정치 명시) · 월간 누적 저장`() {
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("tvUsageReport"))
        assertTrue(settings.contains("usageReportText"))
        assertTrue(settings.contains("사용량 (추정치)"))
        val prefs = phoneSrc("Prefs.kt")
        for (k in listOf("usage_month", "usage_month_requests", "usage_month_input_tokens", "usage_month_output_tokens")) {
            assertTrue("월간 사용량 키 누락: $k", prefs.contains(k))
        }
        val usage = projectFile("shared", "src/main/java/com/balni/translator/shared/usage/UsageMeter.kt").readText()
        assertTrue("추정치 명시", usage.contains("(추정치 — 실제 청구액과 다를 수 있음)"))
        assertTrue(usage.contains("이번 달 호출"))
        // 메인 배지는 평문(P0-07)
        assertTrue(usage.contains("오늘 \${u.requests}번 사용 (\${lim}번까지)"))
        val main = phoneSrc("MainActivity.kt")
        assertFalse("메인에서 모델명·비용을 상시 노출하지 않는다", main.contains("usageTracker.badgeText(now, prefs.modelId) + \" · \" + GeminiModelLabel.of"))
    }

    @Test fun `v1_2 P2 묶음 - 용어집 줄바꿈 · 회전 복원 · 배경 notifyListeners 메인 · 방향 복원 · 답장 개수·잠금 12초`() {
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("singleLine = false"))
        assertTrue(settings.contains("TYPE_TEXT_FLAG_MULTI_LINE"))
        assertTrue(settings.contains("override fun onSaveInstanceState"))
        assertTrue(settings.contains("restoreUnsavedInputs(savedInstanceState)"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("fun notifyListenersMain()"))
        assertTrue(phoneSrc("TranslatorService.kt").contains("rt.notifyListenersMain()"))
        assertTrue(rt.contains("prefs.lastDirection"))
        assertTrue(rt.contains("prefs.lastDirection = r.direction.key"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue("답장 제안 개수 동적 표기", main.contains("답장 제안 \${replyOpts.size}개"))
        assertTrue("읽기 잠금 12초 안내", projectFile("shared", "src/main/java/com/balni/translator/shared/text/HangulPronunciation.kt").readText().contains("READ_LOCK_MAX_MS = 12_000L"))
        assertTrue("다시 듣기", main.contains("btnReplay") && rt.contains("fun replayLastSpeech()"))
        assertTrue(main.contains("TranslatorService.speak(appContext, text, rate = 0.75f)") || rt.contains("TranslatorService.speak(appContext, text, rate = 0.75f)"))
    }

    @Test fun `v1_2 P1_07 P0_11 P1_04 - 첫 실행 3줄 요약 · 오류 원터치 복구 · 화면 꺼짐 방지`() {
        val main = phoneSrc("MainActivity.kt")
        val onboarding = main.substring(main.indexOf("private fun showOnboardingDialog()"), main.indexOf("private fun showFullNoticesDialog()"))
        assertTrue(onboarding.contains("UiPolicy.ONBOARDING_SUMMARY"))
        assertFalse("첫 다이얼로그에 벤치마킹 출처를 넣지 않는다", onboarding.contains("benchmarkNote()"))
        assertTrue(onboarding.contains("자세히 보기"))
        assertTrue(main.contains("btnRetry"))
        assertTrue(main.contains("ACTION_APPLICATION_DETAILS_SETTINGS"))
        assertTrue(main.contains("FLAG_KEEP_SCREEN_ON"))
        assertTrue(phoneSrc("UiPolicy.kt").contains("ONBOARDING_SUMMARY"))
        // 평문화(P0-07 일부): REC·ML Kit 문구 메인 제거
        val policy = phoneSrc("UiPolicy.kt")
        assertFalse(policy.contains("🔴 REC"))
        assertFalse(main.contains("오프라인 ML Kit"))
        assertFalse(main.contains("문맥 없음"))
    }
}
