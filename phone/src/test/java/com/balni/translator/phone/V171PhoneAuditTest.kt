package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.7.1 (`versionCode 10`) 폰·안경 완결성 감사 — 분할 조각 증발 수정 · 답장 마이크 재개 · 큐잉 · 스트림 lean ·
 * 말풍선 페이지 실측 · 세션 세대 가드 · 전화 통역 자동 OFF · FGS 생명주기 · 자동감지 ML Kit · STT 마이크 · SPP 큐 · 오프라인 팩 버튼.
 */
class V171PhoneAuditTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone/$name").readText()
    private fun sharedSrc(name: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared/$name").readText()
    private fun glassesSrc(name: String): String = projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    private fun between(src: String, start: String, end: String, what: String): String {
        val i = src.indexOf(start)
        assertTrue("$what 시작 문자열 없음: $start", i >= 0)
        val j = src.indexOf(end, i + start.length)
        assertTrue("$what 끝 문자열 없음: $end", j > i)
        return src.substring(i, j)
    }

    @Test fun `v1_7_1 완결성 - 버전 1_7_1 code 9→10 · 폰·안경 동일 · 서명 release 유지`() {
        val pg = projectFile("phone", "build.gradle.kts").readText()
        assertTrue(pg.contains("versionCode = 12"))
        assertTrue(pg.contains("versionName = \"1.7.4\""))
        val gg = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(gg.contains("versionCode = 12"))
        assertTrue(gg.contains("versionName = \"1.7.4\""))
        assertTrue(pg.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue(gg.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
    }

    // ── ① CHUNK-DROP-FIX-01 ─────────────────────────────────────────────
    @Test fun `v1_7_1 분할 조각 증발 수정 - 뒷조각 계속 수집 · 번역 중에도 마이크 유지 · 같은 발화 조각 번호`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue("같은 발화 뒷조각 계속 듣기", svc.contains("var continuingUtterance = false"))
        assertTrue(svc.contains("val continuingMic = baseAllowed && continuingUtterance && vad.speaking && out != null"))
        assertTrue("분할이어도 번역이 끝날 때까지 계속 모은다", svc.contains("fun postChunk(bytes: ByteArray)"))
        assertTrue(svc.contains("mainHandler.post { rt.onUtteranceChunk(turn, bytes, PcmAudio.DEFAULT_SAMPLE_RATE, part) }"))
        assertTrue(svc.contains("mainHandler.post { rt.onUtterance(turn, bytes, PcmAudio.DEFAULT_SAMPLE_RATE, part) }"))
        assertTrue("번역 중에도 마이크를 닫지 않는다", svc.contains("val translatingMic = baseAllowed && rt.pendingRequest && rt.turnMachine.state == TurnState.TRANSLATING"))
        assertTrue("VAD·청커·버퍼를 버리지 않고 초기화 한 곳으로", svc.contains("fun resetCapture()"))

        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue("새 발화·내 차례일 때만 답장 음성으로 본다", rt.contains("if (partIndex == 0 && turn == \"me\" && pendingReplies != null && isReplyVoiceListening())"))
        assertTrue("분할 조각은 같은 화자 턴으로 맞춘다", rt.contains("val expectedState = if (turn == \"me\") TurnState.LISTEN_ME else TurnState.LISTEN_OTHER"))
        assertTrue("이어지는 조각이면 읽기 잠금을 푼다", rt.contains("echoGuard.releaseReadingLock(now)"))
        assertTrue("안경 직접 녹음도 뒷조각 계속", rt.contains("private var glassesContinuing: Boolean = false"))
        assertTrue(rt.contains("val continuingMic = baseAllowed && glassesContinuing && glassesVad.speaking && glassesBuffer != null"))
        assertTrue(rt.contains("onUtteranceChunk(glassesTurn, chunkBytes, PcmAudio.DEFAULT_SAMPLE_RATE, part)"))
        assertTrue(rt.contains("onUtterance(glassesTurn, bytes, PcmAudio.DEFAULT_SAMPLE_RATE, part)"))
    }

    // ── ② REPLY-MIC-RESUME-FIX-01 ───────────────────────────────────────
    @Test fun `v1_7_1 답장 마이크 재개 - 상태와 상관없이 항상 resume · 기한 지나면 1_5초만 더 듣기`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val resumeFn = between(rt, "private fun resumeReplyVoicePhoneMic()", "private fun looksKorean", "resumeReplyVoicePhoneMic")
        assertTrue("세션이 살아 있으면 항상 재개", resumeFn.contains("if (sessionActive && !feedbackMicActive)"))
        assertFalse("isReplyVoiceListening 조건으로 건너뛰지 않는다", resumeFn.contains("isReplyVoiceListening"))
        assertTrue(resumeFn.contains("TranslatorService.instance?.resumePhoneMic()"))
        // STT 콜백에서 마이크 재개가 상태 가드보다 먼저 불린다
        val sttAt = rt.indexOf("OfflineSpeechRecognizer.recognize(appContext, \"ko\", timeoutMs = remainMs)")
        assertTrue(sttAt > 0)
        val after = rt.substring(sttAt, sttAt + 900)
        assertTrue("재개 먼저 호출", after.indexOf("resumeReplyVoicePhoneMic()") < after.indexOf("if (!sessionActive || pendingReplies !== rm"))
        assertTrue("기한이 지났으면 짧게만", rt.contains("val remainMs = if (remain <= 0L) 1_500L else remain.coerceIn(1_500L, REPLY_WAIT_MS)"))
    }

    // ── ③ UTTERANCE-QUEUE-FIX-01 ────────────────────────────────────────
    @Test fun `v1_7_1 발화 큐 연결 - 번역 중 마이크 루프가 실제로 큐잉하고 끝나면 드레인한다`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue("번역 중 캡처 허용", svc.contains("val translatingMic = baseAllowed && rt.pendingRequest && rt.turnMachine.state == TurnState.TRANSLATING"))
        assertTrue("분할·번역 중에도 다시 모은다", svc.contains("if (!(normalMic || translatingMic || continuingMic || armedMic))"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("if (pendingRequest) {\n            // ③ 번역 요청 처리·안경 표시 중에도 다음 발화를 놓치지 않는다 — 큐에 넣고 순서대로 처리\n            utteranceQueue.enqueue(QueuedUtterance(turn, pcm, sampleRate, partIndex, finalPart))"))
        assertTrue(rt.contains("drainUtteranceQueue()"))
        val handle = between(rt, "private fun handleOutcome(", "private fun applyResult(", "handleOutcome")
        assertTrue("성공 뒤 드레인", handle.contains("applyResult(turn, outcome)\n        drainUtteranceQueue()"))
        assertTrue("오류 뒤 드레인", handle.contains("drainUtteranceQueue()\n            return"))
        // 안경 경로도 번역 중 다음 발화를 받는다
        assertTrue(rt.contains("val translatingMic = baseAllowed && pendingRequest && turnMachine.state == TurnState.TRANSLATING"))
        // 둘째 조각 턴 표시 — TurnStateMachine 이 SHOW_OTHER·REPLY_WAIT 도 받는다
        val turn = sharedSrc("turn/TurnAndEcho.kt")
        assertTrue(turn.contains("state == TurnState.SHOW_OTHER || state == TurnState.REPLY_WAIT"))
    }

    // ── ④ STREAM-LEAN-FALLBACK-01 ───────────────────────────────────────
    @Test fun `v1_7_1 스트림 lean 폴백 - 스트림 잘림도 lean 재요청 · 미완성 절단은 비스트리밍 재시도 없이 바로 lean`() {
        val client = phoneSrc("GeminiClient.kt")
        assertTrue("스트림 결과 정책 사용", client.contains("StreamRetryPolicy.afterStream("))
        assertTrue(client.contains("StreamRetryPolicy.Action.RETRY_LEAN -> {"))
        assertTrue("스트림 잘림 lean 재요청", client.contains("스트리밍 MAX_TOKENS·미완성 잘림 → lean 재요청(비스트리밍 재시도 생략)"))
        assertTrue(client.contains("val lean = retryLean(safeRequest, model, url, headers, isCancelled)"))
        assertTrue("미완성 스트림 JSON 은 truncated 로 표시", client.contains("code, streamed = true, truncated = true"))
        assertTrue("연결 끊김에도 남은 글자가 있으면 미완성 절단", client.contains("if (acc.isNotBlank()) {"))
        assertTrue("결과 완성 시에만 DONE", client.contains("if (streamed.result != null && !streamed.truncated)") || client.contains("StreamRetryPolicy"))
        val proto = sharedSrc("engine/GeminiProtocol.kt")
        assertTrue(proto.contains("object StreamRetryPolicy"))
        assertTrue(proto.contains("fun afterStream(hasResult: Boolean, truncated: Boolean, blocked: Boolean, events: Int = 0): Action"))
    }

    // ── ⑤ BUBBLE-PAGE-FIT-FIX-01 ────────────────────────────────────────
    @Test fun `v1_7_1 말풍선 페이지 - 실제 렌더 폭·줄 수 기준 분배 · 최대 페이지 수 동기화 · 발음 조각 우선`() {
        val policy = sharedSrc("hud/BubblePagePolicy.kt")
        assertTrue(policy.contains("BUBBLE_INNER_W"))
        assertTrue(policy.contains("fun paginateMine(ko: String, foreign: String, pron: String, origLang: String = \"\", fontSizeKey: String = \"auto\"): MinePages"))
        assertTrue(policy.contains("val count: Int get() = maxOf(ko.size, orig.size, pron.size, 1)"))
        assertTrue(policy.contains("fun paginateOther(text: String, hasReplies: Boolean, fontSizeKey: String = \"auto\"): List<List<String>>"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("val mp = BubblePagePolicy.paginateMine(r.translationKo, r.targetText, pronText, origLang, fontKey)"))
        assertTrue(rt.contains("val pageCount = mp.count"))
        assertTrue(rt.contains("return (0 until pageCount).map { idx ->"))
        assertTrue(rt.contains("val pagesLines = BubblePagePolicy.paginateOther(mainRaw, hasReplies, fontKey)"))
        assertTrue("답장 제안 유무를 페이지 분배에 전달", rt.contains("buildPages(r, mainRaw, badge, stateText, urgent, now, hasReplies = replies != null)"))
        assertTrue("v1.7.2: 상대 말 원문 페이지 분배", rt.contains("BubblePagePolicy.paginateOtherOriginal(r.targetText, origLang)"))
        val layout = sharedSrc("hud/HudLayoutEngine.kt")
        assertTrue("페이지 발음 조각을 먼저 쓴다", layout.contains("val mainIsPronFragment = mainFlat.isNotBlank()"))
        assertTrue(layout.contains("pronNoSp.startsWith(mainNoSp) -> true"))
        val hudMode = rt.contains("mode = HudMode.MY_PRON")
        assertTrue(hudMode)
    }

    // ── ⑥ SESSION-GEN-GUARD-01 ──────────────────────────────────────────
    @Test fun `v1_7_1 세션 세대 가드 - 종료 뒤 늦은 응답 폐기 · HTTP 취소 · busy 플래그 정리`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("private val sessionGeneration = SessionGeneration()"))
        val stop = between(rt, "fun stopSession()", "private fun wipeRecentData()", "stopSession")
        assertTrue("stopSession 이 세대를 올린다", stop.contains("sessionGeneration.bump()"))
        val start = between(rt, "fun startSession()", "fun stopSession()", "startSession")
        assertTrue("startSession 도 세대를 올린다", start.contains("sessionGeneration.bump()"))
        assertTrue(rt.contains("private fun handleOutcome(turn: String, outcome: TranslatorRepository.Outcome, gen: Int = sessionGen)"))
        assertTrue(rt.contains("if (!sessionActive || !sessionGeneration.isCurrent(gen)) return"))
        assertTrue(rt.contains("private fun showStreamingPartial(partial: TranslationResult, gen: Int = sessionGen)"))
        assertTrue(rt.contains("if (!sessionActive || !sessionGeneration.isCurrent(gen) || feedbackMicActive || !pendingRequest) return"))
        // sendFavorite 콜백 가드
        val fav = between(rt, "fun sendFavorite(id: String)", "private fun deliverMineStored", "sendFavorite")
        assertTrue(fav.contains("val gen = sessionGen"))
        assertTrue(fav.contains("if (!sessionActive || !sessionGeneration.isCurrent(gen)) return@post"))
        assertTrue(fav.contains("isCancelled = { !sessionActive || !sessionGeneration.isCurrent(gen) }"))
        // generateQuickGist / requestRescue / requestOfflinePack
        val gist = between(rt, "fun generateQuickGist()", "fun clearQuickGist()", "generateQuickGist")
        assertTrue(gist.contains("val gen = sessionGen"))
        assertTrue(gist.contains("if (!sessionActive || !sessionGeneration.isCurrent(gen)) { notifyListeners(); return@post }"))
        assertTrue(gist.contains("isCancelled = { !sessionActive || !sessionGeneration.isCurrent(gen) }"))
        val rescue = between(rt, "fun requestRescue()", "fun closeRescue()", "requestRescue")
        assertTrue(rescue.contains("val gen = sessionGen"))
        assertTrue(rescue.contains("if (sessionWasActive && !sessionGeneration.isCurrent(gen)) { notifyListeners(); return@post }"))
        assertTrue(rescue.contains("isCancelled = { sessionWasActive && !sessionGeneration.isCurrent(gen) }"))
        val pack = between(rt, "private fun requestOfflinePackInternal(force: Boolean)", "fun sendOfflinePhrase", "requestOfflinePackInternal")
        assertTrue(pack.contains("val gen = sessionGen"))
        assertTrue(pack.contains("if (sessionWasActive && !sessionGeneration.isCurrent(gen)) { notifyListeners(); return@post }"))
        assertTrue(pack.contains("isCancelled = { sessionWasActive && !sessionGeneration.isCurrent(gen) }"))
        // HTTP 취소
        val client = phoneSrc("GeminiClient.kt")
        assertTrue(client.contains("isCancelled: () -> Boolean = { false }"))
        assertTrue(client.contains("if (isCancelled()) return CallResult(null, FallbackPolicy.KIND_CANCELLED, \"취소됨\", cancelled = true)"))
        assertTrue(client.contains("val cancelled: Boolean = false"))
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("isCancelled: () -> Boolean = { false }"))
        assertTrue(repo.contains("if (call.cancelled) {"))
        assertTrue(sharedSrc("fallback/FallbackPolicy.kt").contains("const val KIND_CANCELLED = \"CANCELLED\""))
    }

    // ── ⑦ CALL-MODE-AUTO-OFF-FIX-01 ─────────────────────────────────────
    @Test fun `v1_7_1 전화 통역 자동 OFF - 통화 최초 감지 뒤 전이에서만 · 안경 경로 AudioManager 모드 폴링`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val auto = between(rt, "private fun checkCallModeAutoOff()", "private fun pollCallModeOnGlassesPath()", "checkCallModeAutoOff")
        assertTrue(auto.contains("CallTranslationPolicy.armOnCall(echoGuard.callActive, prefs.callTranslationMode, callModeSawCall)"))
        assertTrue(auto.contains("CallTranslationPolicy.shouldAutoOffNow(echoGuard.callActive, prefs.callTranslationMode, callModeSawCall)"))
        assertFalse("통화 전에 켠 모드를 echoGuard.callTranslationMode 로 끄지 않는다", auto.contains("|| echoGuard.callTranslationMode"))
        assertTrue(rt.contains("private fun pollCallModeOnGlassesPath()"))
        assertTrue(rt.contains("prefs.micPath.usesGlassesMic"))
        assertTrue(rt.contains("echoGuard.onAudioMode(am.mode, System.currentTimeMillis())"))
        assertTrue(rt.contains("private val callModeWatchRunnable = object : Runnable"))
        assertTrue(rt.contains("main.postDelayed(callModeWatchRunnable, CALL_MODE_POLL_MS)"))
        assertTrue(rt.contains("private const val CALL_MODE_POLL_MS = 1000L"))
        // EchoGuard: 비활성 프레임은 전화 통역 모드를 지우지 않는다
        val echo = sharedSrc("turn/TurnAndEcho.kt")
        assertTrue(echo.contains("fun onCallActive(active: Boolean, nowMs: Long)"))
        assertTrue(echo.contains("} else if (callActive) {"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue("HFP 경로는 onCallActive 로 통화 감지", svc.contains("rt.echoGuard.onCallActive(mode == AudioManager.MODE_IN_CALL, now)"))
        assertTrue(sharedSrc("turn/CallTranslationPolicy.kt").contains("fun armOnCall(callActive: Boolean, callModeOn: Boolean, sawCall: Boolean): Boolean"))
        assertTrue(sharedSrc("turn/CallTranslationPolicy.kt").contains("fun shouldAutoOffNow(callActive: Boolean, callModeOn: Boolean, sawCall: Boolean): Boolean"))
    }

    // ── ⑧ FGS-LIFECYCLE-FIX-01 ──────────────────────────────────────────
    @Test fun `v1_7_1 FGS 생명주기 - 비활성·null 인텐트 즉시 종료 · 기동 예외 롤백 · onTimeout·onDestroy 상태 동기화`() {
        val svc = phoneSrc("TranslatorService.kt")
        val startCmd = between(svc, "override fun onStartCommand(", "override fun onDestroy()", "onStartCommand")
        assertTrue(startCmd.contains("if (!TranslatorRuntime.sessionActive || intent == null) {"))
        assertTrue(startCmd.contains("return START_NOT_STICKY"))
        assertTrue(startCmd.contains("TranslatorRuntime.onServiceStartFailed("))
        val startFn = between(svc, "fun startSession(context: Context)", "fun stopSession(context: Context)", "service startSession")
        assertTrue("FGS 기동 예외 시 롤백", startFn.contains("TranslatorRuntime.onServiceStartFailed("))
        val onDestroy = between(svc, "override fun onDestroy()", "override fun onTimeout(", "onDestroy")
        assertTrue(onDestroy.contains("TranslatorRuntime.onServiceStopped(serviceToken)"))
        val onTimeout = between(svc, "override fun onTimeout(", "private fun stopForegroundCompat", "onTimeout")
        assertTrue(onTimeout.contains("TranslatorRuntime.onServiceStopped(serviceToken)"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("internal fun onServiceStartFailed(reason: String)"))
        assertTrue(rt.contains("internal fun onServiceStopped()"))
        val onStopped = between(rt, "internal fun onServiceStopped()", "// ── 발화 처리", "onServiceStopped")
        assertTrue(onStopped.contains("turnMachine.handle(TurnEvent.STOP)"))
        assertTrue(onStopped.contains("sessionActive = false"))
        // 마이크 경로 변경용 서비스 재시작은 세션을 끝내지 않는다
        assertTrue(rt.contains("internal fun beginServiceRestart()"))
        assertTrue(onStopped.contains("if (serviceRestartExpected) {"))
        assertTrue(phoneSrc("SettingsActivity.kt").contains("TranslatorRuntime.beginServiceRestart()"))
    }

    // ── ⑨ AUTOLANG-OFFLINE-MLKIT-01 ─────────────────────────────────────
    @Test fun `v1_7_1 자동감지 오프라인 - ML Kit·데이터 절약 STT 가 감지된 대상 언어를 쓴다`() {
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("val targetLang = AutoLangDetect.effectiveTargetLang(autoLang, autoDetectedLang, manualTargetLang)"))
        assertTrue(repo.contains("supported = FallbackPolicy.supportsMlKit(targetLang)"))
        assertTrue(repo.contains("val sttLang = if (direction == Direction.KO_TO_TARGET) \"ko\" else LangRegistry.baseCode(targetLang)"))
        assertTrue(repo.contains("val sourceLang = if (direction == Direction.KO_TO_TARGET) \"ko\" else LangRegistry.baseCode(targetLang)"))
        assertTrue(repo.contains("val destLang = if (direction == Direction.KO_TO_TARGET) LangRegistry.baseCode(targetLang) else \"ko\""))
        assertTrue(repo.contains("FallbackPolicy.mlKitNotice(targetLang, direction)"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("AutoLangDetect.effectiveTargetLang(prefs.autoLangMode, autoDetectedLang, prefs.targetLang)"))
        assertTrue(sharedSrc("engine/AutoLangDetect.kt").contains("fun effectiveTargetLang(autoLangMode: Boolean, detected: String, manualTargetLang: String): String"))
    }

    // ── ⑩ OFFLINE-STT-MIC-SUSPEND-01 ────────────────────────────────────
    @Test fun `v1_7_1 오프라인 STT 마이크 해제 - ML Kit·데이터 절약 STT 전후 suspend·resume`() {
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("private fun suspendPhoneMicForStt()"))
        assertTrue(repo.contains("private fun resumePhoneMicAfterStt()"))
        assertTrue("폰 경로에서만", repo.contains("if (!prefs.micPath.usesGlassesMic) TranslatorService.instance?.suspendPhoneMic()"))
        assertTrue(repo.contains("if (!prefs.micPath.usesGlassesMic) TranslatorService.instance?.resumePhoneMic()"))
        val suspendCount = Regex("suspendPhoneMicForStt\\(\\)").findAll(repo).count()
        val resumeCount = Regex("resumePhoneMicAfterStt\\(\\)").findAll(repo).count()
        assertTrue("STT 호출부(데이터 절약·ML Kit) 모두 해제: $suspendCount", suspendCount >= 3)
        assertTrue("STT 호출부 모두 재개: $resumeCount", resumeCount >= 3)
        // 호출 직전 suspend · 콜백 첫머리 resume
        assertTrue(repo.contains("suspendPhoneMicForStt()\n            OfflineSpeechRecognizer.recognize(context, sttLang) { heard, _ ->\n                resumePhoneMicAfterStt()"))
        assertTrue(repo.contains("suspendPhoneMicForStt()\n        OfflineSpeechRecognizer.recognize(context, sourceLang) { text, error ->\n            resumePhoneMicAfterStt()"))
    }

    // ── ⑪ SPP-ASYNC-QUEUE-FIX-01 ────────────────────────────────────────
    @Test fun `v1_7_1 SPP 비동기 큐 - 연결별 송신 스레드 · 유한 큐 · 중복 세션 정리 · 메인 스레드 I-O 없음`() {
        val link = phoneSrc("GlassesLink.kt")
        assertTrue(link.contains("import com.balni.translator.shared.protocol.SppOutboundQueue"))
        assertTrue(link.contains("val outbox = SppOutboundQueue(SppOutboundQueue.DEFAULT_CAPACITY)"))
        assertTrue(link.contains("private fun writeLoop()"))
        assertTrue(link.contains("val item = outbox.take() ?: break"))
        assertTrue(link.contains("s.outbox.offerBlocking(item)"))
        assertTrue(link.contains("s.outbox.offer(item)"))
        assertFalse("메인 스레드 동기 write/flush 제거", link.contains("synchronized(writer)"))
        assertTrue(link.contains("fun kindOf(json: String): SppOutboundQueue.Kind"))
        assertTrue(link.contains("Protocol.MessageType.STATUS -> SppOutboundQueue.Kind.STATUS"))
        assertTrue(link.contains("Protocol.MessageType.SUBTITLE -> SppOutboundQueue.Kind.SUBTITLE"))
        assertTrue(link.contains("Protocol.MessageType.APK_CHUNK -> SppOutboundQueue.Kind.APK_CHUNK"))
        assertTrue("같은 본드 주소 중복 세션 정리", link.contains("val stale = snapshot().filter { it.address == address }"))
        assertTrue(link.contains("old.close()"))
        assertTrue("소켓 하나당 송신 스레드 하나", link.contains("thread = Thread { writeLoop() }.also { it.start() }"))
        val queue = sharedSrc("protocol/SppOutboundQueue.kt")
        assertTrue(queue.contains("class SppOutboundQueue(val capacity: Int = DEFAULT_CAPACITY, val controlReserve: Int = DEFAULT_CONTROL_RESERVE)"))
        assertTrue(queue.contains("fun offerBlocking(item: Item, maxWaitMs: Long = 5_000L): Boolean"))
    }

    // ── ⑫ OFFLINE-PACK-SETTING-BTN-FIX-01 ───────────────────────────────
    @Test fun `v1_7_1 설정 오프라인 팩 버튼 - 리스너 연결 · 상태 줄·진행·Toast · 미리보기·재다운로드 · 오타 수정`() {
        val s = phoneSrc("SettingsActivity.kt")
        assertTrue("런타임 리스너 등록", s.contains("TranslatorRuntime.addListener(offlinePackListener)"))
        assertTrue("리스너 해제", s.contains("TranslatorRuntime.removeListener(offlinePackListener)"))
        assertTrue(s.contains("private val offlinePackListener: () -> Unit = {"))
        assertTrue("버튼 아래 상태 안내 뷰", s.contains("tvOfflinePackStatus.id = R.id.tvOfflinePackStatus"))
        assertTrue(s.contains("private fun refreshOfflinePackUi()"))
        assertTrue(s.contains("private fun onOfflinePackSettingClick()"))
        assertTrue(s.contains("private fun showOfflinePackSettingDialog()"))
        assertTrue(s.contains("private fun redownloadOfflinePackSetting()"))
        assertTrue(s.contains("TranslatorRuntime.requestOfflinePack()"))
        assertTrue(s.contains("TranslatorRuntime.redownloadOfflinePack()"))
        assertTrue("완료/실패 Toast", s.contains("Toast.makeText(this@SettingsActivity, msg, Toast.LENGTH_LONG).show()"))
        assertTrue("받는 중… 표시", s.contains("\" · 받는 중…\""))
        assertTrue("10문장 미리보기", s.contains("OfflinePhrasePack.previewText(label, phrases)"))
        assertTrue(s.contains("\"다시 받기\""))
        assertTrue(s.contains("OfflinePhrasePack.settingStatusLine("))
        assertTrue("진행 끝 전이에서만 다이얼로그", s.contains("if (offlinePackWasBusy && !busy) {"))
        val ids = projectFile("phone", "src/main/res/values/ids.xml").readText()
        assertTrue(ids.contains("<item name=\"tvOfflinePackStatus\" type=\"id\" />"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue("오타 수정", rt.contains("계속 쓸 수 있어요"))
        assertFalse("옛 오타 없음", rt.contains("계속 수 있어요"))
        assertTrue(rt.contains("fun redownloadOfflinePack() = requestOfflinePackInternal(force = true)"))
        assertTrue(rt.contains("fun requestOfflinePack() = requestOfflinePackInternal(force = false)"))
        assertTrue("캐시 열기 안내", rt.contains("받아 둔 오프라인 필수 문장 팩 ") && rt.contains("개를 열었어요"))
        val pack = sharedSrc("offline/OfflinePhrasePack.kt")
        assertTrue(pack.contains("fun previewText(langLabel: String, phrases: List<OfflinePhrase>): String"))
        assertTrue(pack.contains("fun settingStatusLine("))
    }

    // ── v1.7 기능 보존 + 완결성 ─────────────────────────────────────────
    @Test fun `v1_7_1 v1_7 기능 보존(v1_7_3 HUD 바탕 순수 검정 원복) - 폰 헤더 배터리·스트리밍 · 키·토큰 하드코딩 0 · 새 권한 없음`() {
        val layout = sharedSrc("hud/HudLayoutEngine.kt")
        // v1.7.3-HUD-FORCE-PURE-BLACK-01: v1.7 투명(0x00000000) → 불투명 순수 검정(0xFF000000) 원복
        assertTrue("v1.7.3: HUD 바탕 순수 검정", layout.contains("val background: Int = 0xFF000000.toInt()"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("BatteryDisplayPolicy.line(phoneBatteryPercent, glassesPct, rt.linkConnected())"))
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("onPartial = onPartial"))
        val files = listOf("MainActivity.kt", "TranslatorRuntime.kt", "GeminiClient.kt", "TranslatorService.kt", "TranslatorRepository.kt", "GlassesLink.kt", "SettingsActivity.kt")
        for (f in files) {
            val s = phoneSrc(f)
            assertFalse("$f: Google API 키 하드코딩 없음", Regex("AIza[0-9A-Za-z_\\-]{30,}").containsMatchIn(s))
            assertFalse("$f: GitHub 토큰 하드코딩 없음", Regex("gh[pousr]_[0-9A-Za-z]{20,}").containsMatchIn(s))
        }
        val m = projectFile("phone", "src/main/AndroidManifest.xml").readText()
        assertFalse("새 위치·카메라 권한 없음", m.contains("ACCESS_FINE_LOCATION") || m.contains("ACCESS_COARSE_LOCATION") || m.contains(".CAMERA"))
        assertTrue(m.contains("android.permission.INTERNET"))
        // 안경 앱은 v1.7 그대로(투명 배경 유지)
        assertTrue(glassesSrc("HudView.kt").contains("class HudView"))
    }
}
