package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Balni 양방향 통역 v1.4 폰 앱 정적 감사 —
 * ⑬ 발음 억양 카드 · ⑭ 복구 문장 · ⑮ 되묻기 · ⑯ 최근 요점 · ⑰ 준비 메모 · ⑱ 자동 언어 감지 ·
 * ⑲ 듣기 범위 · ⑳ 상대 안내 카드 · ㉑ 무음 자동 일시정지 · ㉒ 배터리 절약 + 눈 피로 방지 ·
 * ⑤ 현지어 TTS · ④ 대화 기록 말풍선 · 완결성(버전·초기화 순서·오프라인·권한).
 */
class V14PhoneAuditTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone/$name").readText()

    @Test fun `v1_4 ⑬ 발음 억양 카드 - Gemini 1콜 응답 · 첫 페이지에만 · 설정 ON · ML Kit 는 없음`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("pronGuide = if (idx == 0) guideWire else \"\""))
        assertTrue(rt.contains("isMine && prefs.pronGuideOn && guide != null && guide.hasMarkers"))
        assertTrue(rt.contains("guide.encode()"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("DEFAULT_PRON_GUIDE_ON = true"))
        assertTrue(prefs.contains("var pronGuideOn"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("swPronGuide"))
        assertTrue(settings.contains("한글 발음 억양 표시"))
        // ML Kit 결과에는 가이드가 없다(추가 호출 없음)
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("pronunciationHangul = \"\""))
        val protocol = projectFile("shared", "src/main/java/com/balni/translator/shared/engine/GeminiProtocol.kt").readText()
        assertTrue(protocol.contains("PronunciationGuide.fromGemini"))
        assertTrue(protocol.contains("pronunciation_guide"))
    }

    @Test fun `v1_4 ⑭ 복구 문장 - 내장 캐시 우선(API 0회) · 없으면 1콜 · 추천 답변 대기 중 금지 · 1탭 전송`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("fun requestRescue()"))
        assertTrue(rt.contains("RescuePhrasePolicy.lookup(lang, cache)"))
        assertTrue(rt.contains("답장을 고르는 중에는 복구 문장을 열 수 없어요"))
        assertTrue(rt.contains("RescuePhrasePolicy.buildBody(lang, model)"))
        assertTrue(rt.contains("rescueCacheJson = RescuePhrasePolicy.encodeCache(merged)"))
        assertTrue(rt.contains("fun sendRescuePhrase(index: Int)"))
        assertTrue(rt.contains("fun closeRescue()"))
        // 같은 언어 재진입 시 API 0회 — lookup 이 성공하면 callRaw 보다 먼저 return
        assertTrue(rt.indexOf("RescuePhrasePolicy.lookup(lang, cache)") < rt.indexOf("RescuePhrasePolicy.buildBody"))
        assertTrue(rt.contains("복구 문장을 보여 드려요"))
        // 기존 내 말 보내기 경로(HUD·TTS·잠금) 재사용
        assertTrue(rt.substring(rt.indexOf("fun sendRescuePhrase"), rt.indexOf("fun sendFollowUp")).contains("deliverMineStored("))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("btnRescue"))
        assertTrue(main.contains("rescueBox"))
        assertTrue(main.contains("TranslatorRuntime.requestRescue()"))
        assertTrue(main.contains("TranslatorRuntime.sendRescuePhrase(i)"))
        assertTrue(main.contains("rt.pendingReplies == null && rt.turnMachine.state != com.balni.translator.shared.turn.TurnState.REPLY_WAIT"))
        val ids = projectFile("phone", "src/main/res/values/ids.xml").readText()
        for (id in listOf("btnRescue", "rescueBox", "btnRescue1", "btnRescue4")) assertTrue("id $id", ids.contains("name=\"$id\""))
    }

    @Test fun `v1_4 ⑮ 되묻기 - 같은 1콜 응답(follow_ups) · 2개 · 이름 마스킹 · 1탭 전송`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("followUps = if (isMine) buildFollowUps(r) else emptyList()"))
        assertTrue(rt.contains("r.followUps.take(2)"))
        assertTrue(rt.contains("HudLayoutEngine.maskName(it.text.trim(), name)"))
        assertTrue(rt.contains("fun sendFollowUp(index: Int)"))
        assertTrue(rt.contains("되묻기 질문을 보여 드려요"))
        assertTrue(rt.contains("followUps = emptyList()"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("tvFollowTitle"))
        assertTrue(main.contains("btnFollow1"))
        assertTrue(main.contains("TranslatorRuntime.sendFollowUp(0)"))
        // 추가 API 호출 없음 — buildFollowUps 안에 translate/callRaw 없음
        val fn = rt.substring(rt.indexOf("private fun buildFollowUps"), rt.indexOf("private fun buildReplyMessage"))
        assertFalse(fn.contains("repository.translate"))
        assertFalse(fn.contains("callRaw"))
    }

    @Test fun `v1_4 ⑯ 최근 요점 - 메모리 최근 6턴 · Gemini 1콜 · 저장 안 함 · 답장 대기 중 금지`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("fun generateQuickGist()"))
        assertTrue(rt.contains("QuickGistPolicy.buildTranscript(turns)"))
        assertTrue(rt.contains("QuickGistPolicy.buildBody(transcript, model)"))
        assertTrue(rt.contains("QuickGistPolicy.parseResponse(call.text, now, model)"))
        assertTrue(rt.contains("답장을 고르는 중에는 최근 요점을 만들 수 없어요"))
        assertTrue(rt.contains("최근 요점을 정리했어요 — 저장하지 않아요"))
        assertTrue(rt.contains("usageTracker.record("))
        // 저장 안 함 — prefs 에 quickGist/최근 요점을 쓰지 않는다
        val fn = rt.substring(rt.indexOf("fun generateQuickGist()"), rt.indexOf("fun clearQuickGist()"))
        assertFalse("최근 요점은 디스크에 저장하지 않는다", fn.contains("prefs.sessionSummaryJson") || fn.contains("prefs.lastKorean"))
        assertTrue(rt.contains("quickGist = null"))
        // 세션 종료·초기화 때 지워진다
        assertTrue(rt.substring(rt.indexOf("fun stopSession()"), rt.indexOf("private fun wipeRecentData()")).contains("wipeRecentData()"))
        assertTrue(rt.substring(rt.indexOf("private fun wipeRecentData()"), rt.indexOf("fun onTargetLangChanged()")).contains("quickGist = null"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("cardGist"))
        assertTrue(main.contains("QuickGistPolicy.formatCard(gist)"))
        assertTrue(main.contains("TranslatorRuntime.generateQuickGist()"))
        assertTrue(main.contains("TranslatorRuntime.clearQuickGist()"))
    }

    @Test fun `v1_4 ⑰ 준비 메모 - 300자 · 저장 눌렀을 때만 기기 저장 · 세션 종료 시 초기화 · 요청 문맥 전달`() {
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("var prepNote"))
        assertTrue(prefs.contains("var prepNotePersist"))
        assertTrue(prefs.contains("fun clearPrepNote()"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("fun setPrepNote(text: String, save: Boolean)"))
        assertTrue(rt.contains("PrepNotes.normalize(text)"))
        assertTrue(rt.contains("if (save) {"))
        assertTrue(rt.contains("prefs.prepNotePersist = true"))
        assertTrue(rt.contains("} else {\n            prefs.clearPrepNote()\n        }"))
        // init · startSession 복원은 저장 플래그가 있을 때만
        assertTrue(rt.contains("prepNote = if (prefs.prepNotePersist) prefs.prepNote else \"\""))
        // stopSession 에서 초기화
        val stop = rt.substring(rt.indexOf("fun stopSession()"), rt.indexOf("private fun wipeRecentData()"))
        assertTrue(stop.contains("prepNote = \"\""))
        // 요청에 실린다
        assertTrue(rt.contains("prepNote = effectivePrepNote()"))
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("prepNote: String = \"\""))
        assertTrue(repo.contains("prepNote = prepNote"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("etPrepNote"))
        assertTrue(settings.contains("btnPrepSave"))
        assertTrue(settings.contains("TranslatorRuntime.setPrepNote"))
        assertTrue(settings.contains("PrepNotes.PRESETS"))
        assertTrue(settings.contains("PrepNotes.WARNING_KO"))
        val protocol = projectFile("shared", "src/main/java/com/balni/translator/shared/engine/GeminiProtocol.kt").readText()
        assertTrue(protocol.contains("prepNote"))
        assertTrue(protocol.contains("PrepNotes.composeContext"))
    }

    @Test fun `v1_4 ⑱ 자동 언어 감지 - 선택 OFF 기본 · 상대 턴만 auto · 감지 결과로 언어 전환 · 미지원 안내`() {
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("DEFAULT_AUTO_LANG_MODE = false"))
        assertTrue(prefs.contains("var autoLangMode"))
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("autoLang: Boolean = false"))
        assertTrue(repo.contains("autoLang && direction == Direction.TARGET_TO_KO -> \"auto\""))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("if (prefs.autoLangMode && !isMine) {"))
        assertTrue(rt.contains("AutoLangDetect.decide(r.detectedLang, r.confidence, pendingUtteranceMs, fromText = fromText)"))
        assertTrue(rt.contains("is AutoLangDetect.Decision.Switch -> {"))
        assertTrue(rt.contains("is AutoLangDetect.Decision.Unsupported -> {"))
        assertTrue(rt.contains("r = r.copy(replySuggestions = emptyList(), followUps = emptyList())"))
        assertTrue("v1.5: 지원 밖 감지여도 Gemini 한국어 번역 보존", rt.contains("AutoLangDetect.unsupportedNoticeKeptTranslation(d.detected)"))
        assertTrue(rt.contains("autoLang = prefs.autoLangMode,"))
        // 자동 감지 뱃지 중복 금지
        assertTrue(rt.contains("if (prefs.autoDetect && r.detectedLang.isNotBlank() && !prefs.autoLangMode)"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("🌐 자동 감지"))
        assertTrue(main.contains("TranslatorRuntime.prefs.autoLangMode = true"))
        assertTrue(main.contains("TranslatorRuntime.prefs.autoLangMode = false"))
        assertTrue(main.contains("btnLangMore.text = when {"))
        // 자동 턴 전환 아님 — 턴 상태는 기존 그대로
        assertTrue(rt.contains("TurnEvent.RESULT_OTHER"))
    }

    @Test fun `v1_4 ⑲ 듣기 범위 - VAD 파라미터 적용 · 읽기 잠금 30초 상한 · 설정 2택`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("ListenRangePolicy.vadParams(rt.prefs.listeningRange, listenLang)"))
        assertTrue(svc.contains("baseThresholdRms = range.baseThresholdRms"))
        assertTrue(svc.contains("endSilenceMs = range.endSilenceMs"))
        assertTrue(svc.contains("maxUtteranceMs = com.balni.translator.shared.audio.DataSaverPolicy.maxUtteranceMs(rt.prefs.dataSaverOn, range.maxUtteranceMs)"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("ListenRangePolicy.capReadingLockMs(HangulPronunciation.readingLockMs(mainRaw))"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("var listeningRange"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("listenChipOne"))
        assertTrue(settings.contains("listenChipWide"))
        assertTrue(settings.contains("읽기 잠금은 어느 모드에서도 최대 30초로 제한됩니다"))
    }

    @Test fun `v1_4 ⑳ 상대 안내 카드 - 시작 때 1회 · 기록 ON·OFF 문구 분기 · 180도 회전 · 설정 토글`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("partnerNoticePending = prefs.partnerNoticeOn"))
        assertTrue(rt.contains("fun dismissPartnerNotice()"))
        assertTrue(rt.contains("partnerNoticePending = false"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("partnerNoticeCard"))
        assertTrue(main.contains("PartnerNotice.text(noticeLang, prefs.sessionLogOn || prefs.archiveOn)"))
        assertTrue(main.contains("fun showPartnerNoticeDialog()"))
        assertTrue(main.contains("tvText.rotation = if (noticeRotated) 180f else 0f"))
        assertTrue(main.contains("btnPartnerNoticeDismiss"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("DEFAULT_PARTNER_NOTICE_ON = true"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("swPartnerNotice"))
        assertTrue(settings.contains("통역 중 상대 안내 카드 보여주기"))
    }

    @Test fun `v1_4 ㉑ 무음 자동 일시정지 - 1분·3분 · 대기 중 1탭 재개만 · 소리 재개 · 알림 문구`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("var idlePaused: Boolean = false"))
        assertTrue(rt.contains("IdlePausePolicy.shouldPause("))
        assertTrue(rt.contains("private fun enterIdlePause()"))
        assertTrue(rt.contains("fun resumeFromIdle()"))
        assertTrue(rt.contains("if (idlePaused) {\n            resumeFromIdle()\n            return\n        }"))
        assertTrue(rt.contains("if (idlePaused) resumeFromIdle()"))
        assertTrue(rt.contains("idlePaused = false"))
        assertTrue(rt.contains("idlePaused = idlePaused"))
        assertTrue(rt.contains("text = if (idlePaused) IdlePausePolicy.PAUSED_LINE else text"))
        assertTrue(rt.contains("val want = sessionActive && !idlePaused && !feedbackMicActive && prefs.micPath.usesGlassesMic"))
        assertTrue(rt.contains("translator.shared.turn.IdlePausePolicy"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("if (rt.idlePaused) {"))
        assertTrue(svc.contains("IdlePausePolicy.soundResume(idleSoundStreak, rms)"))
        assertTrue(svc.contains("NOTIFICATION_PAUSED"))
        assertTrue(svc.contains("fun refreshNotification()"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("DEFAULT_IDLE_PAUSE = \"3m\""))
        assertTrue(prefs.contains("var idlePauseMode"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("idleChipOff"))
        assertTrue(settings.contains("idleChip1m"))
        assertTrue(settings.contains("idleChip3m"))
    }

    @Test fun `v1_4 ㉒ 배터리 절약 + 눈 피로 방지 - 기본 ON · 20분 휴식 배지 1회 · 상태 전송 · 설정 토글`() {
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("DEFAULT_ECO_MODE = true"))
        assertTrue(prefs.contains("var ecoMode"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("eco = prefs.ecoMode"))
        assertTrue(rt.contains("rest = restBadgeFlip"))
        assertTrue(rt.contains("scheduleRestTimer()"))
        assertTrue(rt.contains("EcoModePolicy.REST_INTERVAL_MS"))
        assertTrue(rt.contains("cancelRestTimer()"))
        assertTrue(rt.contains("fun onEcoSettingChanged()"))
        // 배지 1회만 — restBadgeFlip 을 sendStatus 직전에만 켜고 바로 끈다
        assertTrue(rt.contains("restBadgeFlip = true\n                sendStatus()\n                restBadgeFlip = false"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("swEcoMode"))
        assertTrue(settings.contains("배터리 절약 + 눈 피로 방지"))
        assertTrue(settings.contains("EcoModePolicy.SETTING_NOTE"))
        assertTrue(settings.contains("TranslatorRuntime.onEcoSettingChanged()"))
    }

    @Test fun `v1_4 ⑤ 현지어 TTS - 대상 언어 로케일 · 폴백 · 속도·목소리 설정 · 서비스 setLanguage·setPitch`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("lang: String = \"ko\""))
        assertTrue(svc.contains("pitch: Float = 1.0f"))
        assertTrue(svc.contains("fallbackText: String = \"\""))
        assertTrue(svc.contains("engine.setLanguage(locale)"))
        assertTrue(svc.contains("TextToSpeech.LANG_MISSING_DATA"))
        assertTrue(svc.contains("say = fallbackText"))
        assertTrue(svc.contains("engine.setPitch(pitch.coerceIn(0.5f, 1.6f))"))
        assertTrue(svc.contains("engine.setSpeechRate(rate.coerceIn(0.5f, 1.5f))"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("TtsVoice.textForMine(r.targetText, r.pronunciationHangul)"))
        assertTrue(rt.contains("TtsVoice.speedRate(prefs.ttsSpeed)"))
        assertTrue(rt.contains("TtsVoice.pitch(prefs.ttsVoice)"))
        assertTrue(rt.contains("lang = lang,"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("ttsSpeedSlow"))
        assertTrue(settings.contains("ttsVoiceMale"))
        assertTrue(settings.contains("TtsVoice.note()"))
    }

    @Test fun `v1_4 ④ 대화 기록 말풍선 - 메모리 20턴 · 세션 종료 시 삭제 · 나 초록·상대 회색`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("data class TurnBubble(val speaker: String, val text: String, val translated: String, val atMs: Long)"))
        assertTrue(rt.contains("private const val MAX_BUBBLES = 20"))
        assertTrue(rt.contains("takeLast(MAX_BUBBLES)"))
        assertTrue(rt.contains("addBubble("))
        val wipe = rt.substring(rt.indexOf("private fun wipeRecentData()"), rt.indexOf("fun onTargetLangChanged()"))
        assertTrue(wipe.contains("historyBubbles = emptyList()"))
        assertTrue(rt.contains("historyBubbles = emptyList()"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("showHistoryDialog()"))
        assertTrue(main.contains("rt.historyBubbles"))
        assertTrue(main.contains("(if (mine) \"나\" else \"상대\")"))
        assertTrue(main.contains("최근 20턴"))
    }

    // ── 완결성 가이드라인 (초기화 순서 · 권한 · 오프라인 · 버전) ─────────────

    @Test fun `v1_4 완결성 - 버전 1_4 code 5 · 초기화 순서 · 권한·오프라인 유지 · 키 하드코딩 0`() {
        val pgradle = projectFile("phone", "build.gradle.kts").readText()
        assertTrue(pgradle.contains("versionCode = 12"))
        assertTrue(pgradle.contains("versionName = \"1.7.4\""))
        val ggradle = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(ggradle.contains("versionCode = 12"))
        assertTrue(ggradle.contains("versionName = \"1.7.4\""))

        // 초기화 순서: init → prefs → prepNote 복원은 prefs 초기화 뒤에
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.indexOf("prefs = Prefs(appContext)") < rt.indexOf("prepNote = if (prefs.prepNotePersist) prefs.prepNote else \"\""))
        // SettingsActivity: bindViews() 뒤에만 리스너 연결(기존 순서 유지)
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.indexOf("bindViews()") < settings.indexOf("wireEvents()"))
        assertTrue(settings.contains("setOnCheckedChangeListener(null)"))
        // 권한: 마이크 권한 확인 경로 유지
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("ensureRuntimePermissions"))
        assertTrue(main.contains("abortSessionForPermission"))
        // 오프라인: ML Kit 폴백 그대로 — 새 기능은 모두 API 키·인터넷 확인 뒤에만 호출
        assertTrue(rt.indexOf("if (apiKey.isBlank())") < rt.indexOf("RescuePhrasePolicy.buildBody(lang, model)"))
        assertTrue(rt.indexOf("if (!repository.isOnline())") < rt.indexOf("QuickGistPolicy.buildBody(transcript, model)"))
        // API 키 하드코딩 0
        for (name in listOf("TranslatorRuntime.kt", "SettingsActivity.kt", "MainActivity.kt", "TranslatorService.kt", "TranslatorRepository.kt")) {
            assertFalse("$name API 키 하드코딩 금지", Regex("AIza[0-9A-Za-z_-]{20,}").containsMatchIn(phoneSrc(name)))
        }
        // 하드코딩 유료 API 없음 — 새 요청은 모두 기존 Gemini 무료 키 경로
        assertTrue(rt.contains("GeminiClient(apiKey, model, idempotency).callRaw("))
    }
}
