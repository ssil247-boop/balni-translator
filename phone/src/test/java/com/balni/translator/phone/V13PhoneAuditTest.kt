package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Balni 양방향 통역 v1.3 폰 앱 정적 감사 —
 * ① 음성 발음 매칭 · ② [직접 말하기] · ③ 탄력 레이아웃 연결 · ④ 1탭 수동 턴 전환·자동 OFF ·
 * ⑤ [직접 말하기] 순서 · ⑥ 자주 쓰는 문장 · ⑦ 세션 요약 · ⑧ 글자 크기 3단계 ·
 * 자체 최적화(자연스러운 문구 · 화면 · 중복 호출 방지 · 리소스 해제).
 */
class V13PhoneAuditTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone/$name").readText()

    // ── ① 음성 발음 매칭 선택 ─────────────────────────────────────────

    @Test fun `v1_3 ① 답장 대기 마이크 열림 · STT 전사 → 발음 매칭 자동 선택 · ✓ 선택 완료 피드백`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue("ReplyVoiceMatcher 사용", rt.contains("ReplyVoiceMatcher.judgeReply("))
        assertTrue("기기 음성인식(한국어) 전사", rt.contains("OfflineSpeechRecognizer.recognize(appContext, \"ko\", timeoutMs = remainMs)"))
        assertTrue("매칭 확정 → 같은 선택 경로", rt.contains("pickReplyWith(verdict.index, byVoice = true)"))
        assertTrue("애매하면 대기", rt.contains("ReplyVoiceMatcher.ReplyVerdict.Ambiguous"))
        assertTrue("임계치 미만 대기", rt.contains("ReplyVoiceMatcher.ReplyVerdict.NoMatch"))
        assertTrue("답장 대기 중 음성 처리 진입", rt.contains("pendingReplies != null && isReplyVoiceListening()"))
        assertTrue("v1.6: REPLY_WAIT 10초 무음 타임아웃", rt.contains("REPLY_WAIT_MS = 10_000L"))
        assertTrue("타임아웃 시 안전 복귀", rt.contains("scheduleReplyTimeout(REPLY_WAIT_MS)"))
        assertTrue("음성 선택 안내", rt.contains("발음으로 선택했어요"))
        // ✓ 선택 완료 피드백 — picked 를 담은 reply 를 먼저 보내고 잠깐 뒤 자막
        assertTrue(rt.contains("rm.copy(selected = index, picked = index)"))
        assertTrue(rt.contains("PICK_FEEDBACK_MS = 650L"))
        assertTrue(rt.contains("lastResult !== r || turnMachine.state != TurnState.SHOW_MINE"))
        // 중복 선택 방지(이미 picked 면 무시)
        assertTrue(rt.contains("if (rm.picked >= 0) return"))
        // 3초 자동 이어듣기·TTS 게이트와 충돌 방지 — 마이크는 echoGuard.canOpenMic 로만 열림(기존)
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("rt.echoGuard.canOpenMic(now)"))
    }

    // ── ② [직접 말하기] ─────────────────────────────────────────────────

    @Test fun `v1_3 ② 선택지 없을 때 한국어 음성 답변 → 3번째 직접 말하기 칸 → 발음 따라 읽으면 완료`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue("한국어 발화 판별", rt.contains("looksKorean(heard)"))
        assertTrue("한국어 직접 답변 번역(텍스트)", rt.contains("submitCustomReplyText(heard)"))
        assertTrue("음성인식 불가 시 소리 그대로 번역", rt.contains("submitCustomReplyAudio(pcm, sampleRate)"))
        assertTrue("커스텀 옵션 kind", rt.contains("kind = ReplyOption.KIND_CUSTOM"))
        assertTrue("추천 2 + 직접 말하기 1", rt.contains("val options = recs + custom"))
        assertTrue("상태 전이", rt.contains("TurnEvent.CUSTOM_REPLY_SHOW"))
        assertTrue("발음 완료 매칭", rt.contains("ReplyVoiceMatcher.matchesCustomCompletion(heard, custom)"))
        assertTrue("CUSTOM_READ 단계", rt.contains("ReplyVoiceStage.CUSTOM_READ"))
        assertTrue("재시도 대기(v1.6: 스피커 버튼 안내)", rt.contains("다시 읽거나 스피커 버튼으로 들려주세요"))
        assertTrue("v1.6: 직접 말하기 10초 타임아웃", rt.contains("CUSTOM_REPLY_WAIT_MS = 10_000L"))
        assertTrue("안경 1탭 수동 완료(같은 pickReply 경로)", rt.contains("TapMessage.KIND_PICK -> {"))
    }

    // ── ④ 수동 1탭 턴 전환 · 자동 OFF ───────────────────────────────────

    @Test fun `v1_3 ④ 안경 1탭 나↔상대 · 답장 중 길게 = 내 턴 직접 말하기 · 자동 턴 전환 기본 OFF`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("TapMessage.KIND_TOGGLE -> {"))
        assertTrue(rt.contains("TapMessage.KIND_ME -> {"))
        assertTrue(rt.contains("TapMessage.KIND_OTHER -> {"))
        assertTrue("전환 시 키 스트립 확인", rt.contains("confirmStripSilently()"))
        assertTrue("듣기 중 탭 = 토글", rt.contains("turnMachine.state == TurnState.LISTEN_ME || turnMachine.state == TurnState.LISTEN_OTHER"))
        assertTrue("답장 표시 중 [내 차례] 열기", rt.contains("directReplyMode = true"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue("기본값 OFF", prefs.contains("const val DEFAULT_AUTO_CONTINUE_3S = false"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("3초 자동 이어듣기 · 자동 턴 전환 (기본 OFF)"))
    }

    // ── ⑤ [직접 말하기] 순서 ────────────────────────────────────────────

    @Test fun `v1_3 ⑤ 직접 말하기 칸 - 한국어→현지어→한글 발음 순서 · 라벨 구분`() {
        val engine = projectFile("shared", "src/main/java/com/balni/translator/shared/hud/HudLayoutEngine.kt").readText()
        assertTrue(engine.contains("// [직접 말하기] 순서 — 한국어(인식 원문) → 현지어(번역) → 한글 발음"))
        assertTrue(engine.contains("\"[직접 말하기] ✓ 완료\""))
        assertTrue(engine.contains("[추천 답변] ✓ 선택 완료"))
        assertTrue(engine.contains("✓ 선택 완료 · \${i + 1}. "))
        assertTrue(engine.contains("✓ 완료 · \${i + 1}. "))
        // 폰 카드도 [직접 말하기] 를 함께 표시
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("직접 말한 답변 — 한글 발음을 읽거나 이 줄을 탭해 완료"))
        assertTrue(main.contains("TranslatorRuntime.pickReply(idx)"))
    }

    // ── ⑥ 자주 쓰는 문장 ────────────────────────────────────────────────

    @Test fun `v1_3 ⑥ 자주 쓰는 문장 - 결과 카드 저장 · 패널 목록 · 원탭 보내기(같은 언어 API 0회)`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("fun addFavoriteFromLast()"))
        assertTrue(rt.contains("fun removeFavorite(id: String)"))
        assertTrue(rt.contains("fun moveFavorite(from: Int, delta: Int)"))
        assertTrue(rt.contains("fun sendFavorite(id: String)"))
        assertTrue("로컬 저장", rt.contains("prefs.favoritePhrasesJson = FavoritePhraseStore.encode(favorites)"))
        assertTrue("앱 시작 시 복원", rt.contains("favorites = FavoritePhraseStore.decode(prefs.favoritePhrasesJson)"))
        assertTrue("같은 언어쌍 — 저장된 번역 그대로(API 호출 0)", rt.contains("phrase.targetLang == prefs.targetLang && phrase.foreignText.isNotBlank()"))
        assertTrue("다른 언어쌍 — 다시 번역", rt.contains("textInput = source"))
        assertTrue("사용 횟수 기록", rt.contains("FavoritePhraseStore.withUseCount(favorites, id)"))
        assertTrue("저장 안내", rt.contains("자주 쓰는 문장에 저장했어요"))
        assertTrue("저장 시 앱·API 호출 없음 — addFavoriteFromLast 에 repository.translate 없음", !rt.substring(rt.indexOf("fun addFavoriteFromLast()"), rt.indexOf("fun removeFavorite(")).contains("repository.translate"))

        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("\"favorite_phrases_json\""))
        assertTrue(prefs.contains("var favoritePhrasesJson"))

        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("PANEL_PHRASES -> bindPhrasesPanel()"))
        assertTrue(settings.contains("private fun bindPhrasesPanel()"))
        assertTrue(settings.contains("private fun refreshPhrases()"))
        assertTrue(settings.contains("etFavSearch"))
        assertTrue(settings.contains("이 문장 보내기"))
        assertTrue(settings.contains("TranslatorRuntime.moveFavorite(idx, -1)"))
        assertTrue(settings.contains("TranslatorRuntime.removeFavorite(phrase.id)"))
        assertTrue(settings.contains("FavoritePhraseStore.search(all, favQuery)"))

        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("btnSaveFav"))
        assertTrue(main.contains("TranslatorRuntime.addFavoriteFromLast()"))
        assertTrue(main.contains("TranslatorRuntime.sendFavorite(phrase.id)"))
        assertTrue(main.contains("R.id.menuPhrases"))

        val policy = phoneSrc("UiPolicy.kt")
        assertTrue(policy.contains("MenuRow(PANEL_PHRASES, \"⭐\", \"자주 쓰는 문장\")"))
        val layout = projectFile("phone", "src/main/res/layout/popup_settings_menu.xml").readText()
        assertTrue(layout.contains("@+id/menuPhrases"))
    }

    // ── ⑦ 세션 대화 요약 카드 ────────────────────────────────────────────

    @Test fun `v1_3 ⑦ 세션 요약 - 옵트인 기록일 때만 · 키 · 오프라인 폴백 · 1콜 · 사용량 · 기록 지우면 요약도 삭제`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("fun generateSessionSummary()"))
        assertTrue(rt.contains("if (!prefs.sessionLogOn)"))
        assertTrue(rt.contains("세션 기록을 켜야 요약할 수 있어요"))
        assertTrue(rt.contains("if (apiKey.isBlank())"))
        assertTrue(rt.contains("if (!repository.isOnline())"))
        assertTrue(rt.contains("인터넷이 없어 요약을 건너뛰었어요 — 기록은 그대로 남아 있어요"))
        assertTrue(rt.contains("SessionSummarizer.buildTranscript(entries)"))
        assertTrue(rt.contains("SessionSummarizer.buildBody(transcript, model)"))
        assertTrue("Gemini 텍스트 1콜", rt.contains("callRaw(SessionSummarizer.buildBody(transcript, model), readTimeoutMs = 20_000)"))
        assertTrue(rt.contains("SessionSummarizer.parseResponse(call.text, now, model)"))
        assertTrue("기기 저장", rt.contains("prefs.sessionSummaryJson = SessionSummarizer.encode(summary)"))
        assertTrue("사용량 미터 1회 추가", rt.contains("usageTracker.record(now, model, UsageMeter.estimateInputTokens(0.0,"))
        assertTrue("기록 지우면 요약도 삭제", rt.contains("sessionSummary = null"))
        assertTrue(rt.contains("prefs.clearSessionSummary()"))
        assertTrue("앱 시작 시 복원", rt.contains("sessionSummary = SessionSummarizer.decode(prefs.sessionSummaryJson)"))
        assertTrue("키 없을 때는 API 호출 없음", rt.indexOf("if (apiKey.isBlank())") < rt.indexOf("callRaw(SessionSummarizer.buildBody"))

        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("\"session_summary_json\""))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("btnSummarize"))
        assertTrue(settings.contains("TranslatorRuntime.generateSessionSummary()"))
        assertTrue(settings.contains("tvSummarySetting"))
        assertTrue(settings.contains("SessionSummarizer.formatCard(summary)"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("cardSummary"))
        assertTrue(main.contains("tvSummary"))
        assertTrue(main.contains("SessionSummarizer.formatCard(summary)"))
        assertTrue(main.contains("TranslatorRuntime.generateSessionSummary()"))
        assertTrue(main.contains("TranslatorRuntime.clearSessionSummary()"))
    }

    // ── ⑧ 안경 글자 크기 3단계 ──────────────────────────────────────────

    @Test fun `v1_3 ⑧ 글자 크기 3단계 저장 · hello 복원 전송 · 바꾸면 지금 자막 다시 보냄`() {
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("const val DEFAULT_FONT_SIZE_KEY = \"auto\""))
        assertTrue(prefs.contains("\"auto\", \"small\", \"medium\", \"large\" -> key!!"))
        assertTrue(prefs.contains("fun linesForFontKey"))
        assertTrue(prefs.contains("fun wrapFontPx"))

        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("val fontKey = prefs.fontSizeKey"))
        assertTrue(rt.contains("val lineCount = Prefs.linesForFontKey(fontKey)"))
        assertTrue(rt.contains("fontSize = fontKey"))
        assertTrue("hello 복원에도 설정 글자 크기", rt.contains("maxLines = Prefs.linesForFontKey(prefs.fontSizeKey)"))
        assertTrue(rt.contains("fun onFontSettingChanged()"))
        assertTrue(rt.contains("glassesLink?.broadcast(TranslatorCodec.encodeSubtitle(updated))"))

        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("R.id.fontChipAuto"))
        assertTrue(settings.contains("R.id.fontChipLarge"))
        assertTrue(settings.contains("UiPolicy.fontChipLabel(key)"))
        assertTrue(settings.contains("TranslatorRuntime.onFontSettingChanged()"))
        assertTrue(settings.contains("수동 선택이 우선"))
    }

    // ── 자체 최적화·고도화 (자연스러움 · 화면 · 성능/안정성) ─────────────

    @Test fun `최적화 - 자연스러운 문구 · 화면 매끄러움 · 중복 호출 방지 · 리소스 해제`() {
        // 자연스러운 문구 (기계적 표현 정리)
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("읽는 중 · 마이크 꺼짐 — 1탭으로 계속"))
        assertTrue(rt.contains("이제 내 차례예요"))
        assertTrue(rt.contains("답장을 고르거나 발음해 보세요"))
        assertTrue(rt.contains("답장 선택 · 읽는 중 — 1탭 = 다음"))
        assertFalse("어색한 ‘안경 1탭 = 재개’ 문구 정리", rt.contains("안경 1탭 = 재개"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("읽는 동안 마이크가 잠겼어요 — 1탭 또는 '우리말/외국어' 버튼으로 계속"))

        // 프롬프트 자연스러움 (공통)
        val protocol = projectFile("shared", "src/main/java/com/balni/translator/shared/engine/GeminiProtocol.kt").readText()
        assertTrue(protocol.contains("Sound like a person, not a dictionary"))
        assertTrue(protocol.contains("never word-for-word"))

        // 화면 구성 매끄러움 — 키보드 포커스 시 입력칸 보이게 부드러운 스크롤 · 카드/버튼 위계
        assertTrue(main.contains("smoothScrollTo"))
        assertTrue(main.contains("etDirectInput.setOnFocusChangeListener"))
        assertTrue(main.contains("tvFavTitle.visibility"))
        assertTrue("설정·API·펌업·복사는 ⚙️ 안에 유지", main.contains("showSettingsPopup()"))
        assertFalse("메인에 API 키 입력칸을 다시 두지 않는다", main.contains("etApiKey"))

        // 성능·안정성 — 중복 요청 방지, 리스너 해제, 수신기 해제
        assertTrue(rt.contains("if (pendingRequest) return"))
        assertTrue(main.contains("TranslatorRuntime.removeListener(runtimeListener)"))
        assertTrue(main.contains("popup?.dismiss()"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("TranslatorRuntime.removeListener(liveListener)") || main.contains("TranslatorRuntime.removeListener(liveListener)"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("override fun onTimeout"))
        assertTrue(svc.contains("cleanupAudio()"))
        assertTrue(svc.contains("abandonAudioFocus()"))
        // 짝이 있는 setOnCheckedChangeListener(null) 유지
        assertTrue(settings.contains("setOnCheckedChangeListener(null)"))
        // API 키 하드코딩 0
        for (name in listOf("TranslatorRuntime.kt", "GeminiClient.kt", "SettingsActivity.kt", "MainActivity.kt")) {
            assertFalse("$name 에 API 키 하드코딩 금지", Regex("AIza[0-9A-Za-z_-]{20,}").containsMatchIn(phoneSrc(name)))
        }
    }
}
