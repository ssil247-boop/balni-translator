package com.balni.translator.phone

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import com.balni.translator.shared.audio.AdaptiveVadDetector
import com.balni.translator.shared.audio.PcmAudio
import com.balni.translator.shared.engine.ContextTurn
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.IdempotencyStore
import com.balni.translator.shared.engine.TonePolicy
import com.balni.translator.shared.engine.TranslationResult
import com.balni.translator.shared.extract.KeyInfoExtractor
import com.balni.translator.shared.extract.KeyStrip
import com.balni.translator.shared.extract.KeyStripPolicy
import com.balni.translator.shared.fallback.FallbackPolicy
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.MicChunk
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.ReplyMessage
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TapMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.session.SessionCodec
import com.balni.translator.shared.session.SessionLogEntry
import com.balni.translator.shared.session.SessionState
import com.balni.translator.shared.text.HangulPronunciation
import com.balni.translator.shared.text.SafetyPolicy
import com.balni.translator.shared.text.TextCut
import com.balni.translator.shared.turn.EchoGuard
import com.balni.translator.shared.turn.SilenceClearPolicy
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import com.balni.translator.shared.usage.UsageTracker
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 앱 전체의 중심 상태 — 턴 상태머신 · 에코 가드 · 안경 링크 · 번역 결과 반영 · 세션 복원.
 *
 * · [TurnStateMachine] 으로 지금 누구 차례인지 정하고, [EchoGuard] 로 읽는 동안 마이크를 잠근다.
 * · 안경이 `hello` 로 붙으면 **현재 상태 + 마지막 자막 + 답장 제안**을 다시 보낸다(재연결 복원).
 * · 안경에서 온 `tap`(`resume`/`next`/`confirm`/`pick`) · `longpress` · `toggle` · `mic_chunk` 를 처리한다.
 * · v1.1: 2지선다 답장 제안(REPLY_WAIT) · 톤/관계 프로필 전달 · SAFETY 차단 안내 ·
 *   세션 종료 시 문맥·최근 번역 초기화(프라이버시) · 옵트인 세션 기록 · `mic_req off`(번역 중) ·
 *   `chunk.seq` 검증 · `apk_result` 성공 후에만 `lastPushedVersionCode` 갱신 · 잠금 타임아웃 세대 가드 ·
 *   내 말 차례에는 한국어 원문 TTS 금지.
 */
object TranslatorRuntime {

    private const val TAG = "TranslatorRuntime"
    private const val MAX_LOG_ENTRIES = 500

    lateinit var appContext: Context
        private set
    lateinit var prefs: Prefs
        private set
    lateinit var repository: TranslatorRepository
        private set

    val turnMachine = TurnStateMachine()
    val echoGuard = EchoGuard()
    val usageTracker = UsageTracker()
    val idempotency = IdempotencyStore()

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val recentTurns = ArrayDeque<ContextTurn>()
    private val logEntries = ArrayList<SessionLogEntry>()

    @Volatile private var initialized = false
    @Volatile var glassesLink: GlassesLink? = null
        private set
    @Volatile var linkServiceActive: Boolean = false
        private set

    // ── UI 가 읽는 상태 ──────────────────────────────────────────────
    @Volatile var sessionActive: Boolean = false
        private set
    @Volatile var pendingRequest: Boolean = false
        private set
    @Volatile var lastSubtitle: SubtitleMessage? = null
        private set
    @Volatile var lastStatus: StatusMessage? = null
        private set
    @Volatile var lastResult: TranslationResult? = null
        private set
    @Volatile var lastResultAt: Long = 0L
        private set
    @Volatile var notice: String = ""
        internal set
    @Volatile var lastError: String = ""
        private set
    @Volatile var stripText: String = ""
        private set
    @Volatile var glassesMicRequested: Boolean = false
        internal set
    /** 안경 2지선다 답장 제안 대기 중 메시지 */
    @Volatile var pendingReplies: ReplyMessage? = null
        private set

    /** v1.2: 안경 자체 배터리 보고(안경 → 폰 `battery`) — 5분 지나면 오래된 값 */
    @Volatile var glassesBatteryPercent: Int = -1
        private set
    @Volatile var glassesBatteryAt: Long = 0L
        private set

    /** v1.2: 3초 자동 이어듣기 대기 중 */
    @Volatile var autoContinueArmed: Boolean = false
        private set
    private var autoContinueGen: Int = 0
    private var autoContinueTask: Runnable? = null
    private const val AUTO_CONTINUE_MS = 3_000L
    private const val GLASSES_BATTERY_STALE_MS = 300_000L

    /** 펌업 전송 후 안경 `apk_result` 성공 확인 때까지 버전 코드를 보류한다(v1.1) */
    @Volatile var pendingPushedGlassesVersionCode: Int = 0
        internal set

    private var retainedStrip: KeyStrip = KeyStrip()
    private var pendingPages: List<SubtitleMessage> = emptyList()
    private var pageIndex: Int = 0
    private var lastSpeechAtMs: Long = 0L
    private var lastRequestAtMs: Long = 0L
    private var pendingUtteranceMs: Long = 0L
    private var displayDoneKeepOther: Boolean = false
    private var lastMicRequestSentAt: Long = 0L

    // 안경 직접 녹음 버퍼(VAD)
    private val glassesVad = AdaptiveVadDetector()
    private var glassesBuffer: ByteArrayOutputStream? = null
    private var glassesTurn: String = "other"
    private var glassesSeqActive: Boolean = false
    private var expectedGlassesSeq: Int = 0

    // 잠금 타임아웃·표시 종료 타이머 — 세대(generation) 가드로 옛 콜백이 새 잠금을 풀지 않게 한다
    private var lockTimeoutTask: Runnable? = null
    private var lockTimeoutGen: Int = 0
    private var displayDoneTask: Runnable? = null
    private var displayDoneGen: Int = 0

    private fun cancelLockTimeout() {
        lockTimeoutGen++
        lockTimeoutTask?.let { main.removeCallbacks(it) }
        lockTimeoutTask = null
    }

    /** 읽기 잠금 타임아웃 — TTS·통화 잠금(LOCKED) 중이면 아무것도 하지 않는다(하이워터 가드) */
    private fun scheduleLockTimeout(delayMs: Long) {
        cancelLockTimeout()
        val gen = lockTimeoutGen
        val task = Runnable {
            if (gen != lockTimeoutGen) return@Runnable
            if (turnMachine.state == TurnState.LOCKED) return@Runnable
            if (turnMachine.state == TurnState.SHOW_MINE) {
                echoGuard.releaseReadingLock(System.currentTimeMillis())
                turnMachine.handle(TurnEvent.LOCK_TIMEOUT)
                updateGlassesMicRequest()
                sendStatus()
                notifyListeners()
            }
        }
        lockTimeoutTask = task
        main.postDelayed(task, delayMs)
    }

    private fun cancelDisplayDone() {
        displayDoneGen++
        displayDoneTask?.let { main.removeCallbacks(it) }
        displayDoneTask = null
    }

    /** 상대 말 번역·답장 제안 표시가 끝나면 내 차례로 넘어간다 */
    private fun scheduleDisplayDone(delayMs: Long) {
        cancelDisplayDone()
        val gen = displayDoneGen
        val task = Runnable {
            if (gen != displayDoneGen) return@Runnable
            if (turnMachine.state == TurnState.SHOW_OTHER || turnMachine.state == TurnState.REPLY_WAIT) {
                clearPendingRepliesOnGlasses()
                if (displayDoneKeepOther || prefs.autoContinue3s) {
                    // 긴 사연(≥8초) 뒤 또는 3초 자동 이어듣기(기본 ON) — 상대 말 듣기를 유지하고 3초 안에 이어 말하면 그대로 번역한다
                    turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)
                    if (!displayDoneKeepOther) {
                        turnMachine.armAutoContinue()
                        armAutoContinue()
                    }
                } else {
                    turnMachine.handle(TurnEvent.DISPLAY_DONE)
                }
                updateGlassesMicRequest()
                sendStatus()
                notifyListeners()
            }
        }
        displayDoneTask = task
        main.postDelayed(task, delayMs)
    }

    /** v1.2 3초 자동 이어듣기 — 3초 동안만 상대 말을 계속 듣고, 이어 말이 없으면 내 차례로 넘긴다 */
    private fun armAutoContinue() {
        cancelAutoContinue()
        autoContinueArmed = true
        val gen = autoContinueGen
        var task: Runnable? = null
        task = Runnable {
            if (gen != autoContinueGen) return@Runnable
            autoContinueArmed = false
            autoContinueTask = null
            if (sessionActive && turnMachine.state == TurnState.LISTEN_OTHER && turnMachine.turn == "other") {
                turnMachine.handle(TurnEvent.AUTO_CONTINUE_TIMEOUT)
                updateGlassesMicRequest()
                sendStatus()
                notifyListeners()
            }
        }
        autoContinueTask = task
        main.postDelayed(task, AUTO_CONTINUE_MS)
    }

    private fun cancelAutoContinue() {
        autoContinueGen++
        autoContinueTask?.let { main.removeCallbacks(it) }
        autoContinueTask = null
        autoContinueArmed = false
    }

    private val silenceCheckRunnable = object : Runnable {
        override fun run() {
            if (sessionActive && lastSpeechAtMs > 0L && SilenceClearPolicy.shouldClear(lastSpeechAtMs, System.currentTimeMillis(), pendingRequest)) {
                main.post {
                    lastSubtitle = null
                    clearPendingRepliesOnGlasses()
                    glassesLink?.broadcast(TranslatorCodec.encodeClear())
                    // 한 번 지우면 다시 5초마다 clear 를 반복하지 않는다
                    lastSpeechAtMs = 0L
                    notifyListeners()
                }
            }
            main.postDelayed(this, 5_000L)
        }
    }

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext ?: context
            prefs = Prefs(appContext)
            usageTracker.restore(prefs.loadUsage())
            repository = TranslatorRepository(appContext, prefs, usageTracker, idempotency)
            // sessionJson 을 실제로 읽어 턴을 복원한다(write-only 정리) — 없으면 lastTurn
            val savedSession = SessionCodec.decode(prefs.sessionJson)
            turnMachine.primeTurn(if (savedSession.turn.isNotBlank()) savedSession.turn else prefs.lastTurn)
            // 재시작 복원: 마지막 번역 1건 — v1.2: 저장된 방향 우선(ML Kit ‘내 말’은 발음이 빈 값이라 추정 오류)
            if (prefs.lastKorean.isNotBlank() || prefs.lastOriginal.isNotBlank()) {
                val restoredMine = when (prefs.lastDirection) {
                    "ko_to_target" -> true
                    "target_to_ko" -> false
                    else -> prefs.lastPron.isNotBlank()
                }
                lastResult = TranslationResult(
                    direction = if (restoredMine) Direction.KO_TO_TARGET else Direction.TARGET_TO_KO,
                    translationKo = prefs.lastKorean,
                    targetText = prefs.lastOriginal,
                    pronunciationHangul = prefs.lastPron,
                    engine = prefs.lastEngine.ifBlank { TranslationResult.ENGINE_GEMINI }
                )
                lastResultAt = prefs.lastAt
            }
            initialized = true
            main.postDelayed(silenceCheckRunnable, 5_000L)
        }
    }

    fun addListener(l: () -> Unit) { if (!listeners.contains(l)) listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    fun notifyListeners() {
        for (l in listeners) try { l() } catch (_: Exception) {}
    }

    /** v1.2 P2-10: 배경 스레드에서 온 UI 갱신을 메인 스레드로 옮긴다 */
    fun notifyListenersMain() {
        main.post { notifyListeners() }
    }

    // ── 안경 연결 ─────────────────────────────────────────────────────

    fun linkClientCount(): Int = glassesLink?.clientCount ?: 0
    fun linkConnected(): Boolean = linkClientCount() > 0

    fun onLinkServiceStarted(service: GlassesLinkService) {
        linkServiceActive = true
        if (glassesLink == null) {
            glassesLink = GlassesLink(
                context = appContext,
                onClientChanged = {
                    main.post {
                        updateGlassesMicRequest()
                        sendStatus()
                        notifyListeners()
                    }
                },
                onMessage = { line -> main.post { onGlassesMessage(line) } }
            )
        }
        glassesLink?.start()
        main.post { sendStatus(); notifyListeners() }
    }

    fun onLinkServiceStopped() {
        linkServiceActive = false
        glassesLink?.stop()
        glassesLink = null
        main.post {
            updateGlassesMicRequest()
            notifyListeners()
        }
    }

    fun startLink() {
        if (!prefs.glassesLinkOn) return
        GlassesLinkService.start(appContext)
    }

    /** v1.2 P0-05: 서비스는 살아 있지만 SPP 서버가 안 떠 있으면(권한 허용 전 실패) 다시 기동한다 */
    fun ensureLinkRunning() {
        if (!prefs.glassesLinkOn) return
        val link = glassesLink
        if (linkServiceActive && link != null && link.isRunning) return
        if (!linkServiceActive) {
            GlassesLinkService.start(appContext)
        } else {
            // 서비스는 살아 있음 — 권한 허용 후 SPP 서버만 다시 연다
            link?.start()
            main.post { sendStatus(); notifyListeners() }
        }
    }

    fun stopLink() {
        GlassesLinkService.stop(appContext)
    }

    // ── 세션 시작/종료 ────────────────────────────────────────────────

    fun startSession() {
        if (sessionActive) return
        sessionActive = true
        pendingRequest = false
        notice = ""
        lastError = ""
        pendingReplies = null
        glassesSeqActive = false
        expectedGlassesSeq = 0
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.START)
        TranslatorService.startSession(appContext)
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    /** 세션 종료 + 프라이버시 초기화 — 문맥·최근 번역·스트립·멱등 캐시·세션 JSON 을 모두 지운다(v1.1) */
    fun stopSession() {
        sessionActive = false
        pendingRequest = false
        cancelLockTimeout()
        cancelDisplayDone()
        cancelAutoContinue()
        TranslatorService.stopSession(appContext)
        turnMachine.handle(TurnEvent.STOP)
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        wipeRecentData()
        clearPendingRepliesOnGlasses()
        pendingPages = emptyList()
        pageIndex = 0
        lastSubtitle = null
        lastSpeechAtMs = 0L
        glassesBuffer = null
        glassesVad.reset()
        glassesSeqActive = false
        updateGlassesMicRequest()
        glassesLink?.broadcast(TranslatorCodec.encodeClear())
        sendStatus()
        notifyListeners()
    }

    /** 문맥·최근 번역·스트립·멱등 캐시·저장된 last* 초기화 (프라이버시) */
    private fun wipeRecentData() {
        synchronized(recentTurns) { recentTurns.clear() }
        synchronized(logEntries) { /* 기록은 옵트인 — 별도 [clearSessionLog] 로 지운다 */ }
        pendingReplies = null
        lastResult = null
        lastResultAt = 0L
        retainedStrip = KeyStrip()
        stripText = ""
        idempotency.clear()
        prefs.clearRecentTranslations()
        glassesLink?.replayJson = null
    }

    /** 언어를 바꿨을 때 문맥·스트립·페이지·답장 제안·이전 결과와 replayJson 을 정리한다(v1.1 / v1.2 P1-09·P2-09) */
    fun onTargetLangChanged() {
        synchronized(recentTurns) { recentTurns.clear() }
        pendingPages = emptyList()
        pageIndex = 0
        retainedStrip = KeyStrip()
        stripText = ""
        pendingReplies = null
        lastSubtitle = null
        lastResult = null
        lastResultAt = 0L
        prefs.clearRecentTranslations()
        glassesLink?.replayJson = null
        clearPendingRepliesOnGlasses()
        glassesLink?.broadcast(TranslatorCodec.encodeClear())
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    /** '최근 번역 지우기' 버튼 — 세션은 유지하고 최근 번역·문맥만 지운다 */
    fun clearRecentTranslations() {
        wipeRecentData()
        pendingPages = emptyList()
        pageIndex = 0
        lastSubtitle = null
        clearPendingRepliesOnGlasses()
        glassesLink?.broadcast(TranslatorCodec.encodeClear())
        notifyListeners()
    }

    /** 권한 거부 시 `sessionActive` 동기화 — 세션을 멈추고 안내를 띄운다 */
    fun abortSessionForPermission(reason: String) {
        if (sessionActive) {
            sessionActive = false
            pendingRequest = false
            cancelLockTimeout()
            cancelDisplayDone()
            TranslatorService.stopSession(appContext)
            turnMachine.handle(TurnEvent.STOP)
            lastSubtitle = null
            pendingPages = emptyList()
            pendingReplies = null
            echoGuard.releaseReadingLock(System.currentTimeMillis())
            updateGlassesMicRequest()
            glassesLink?.broadcast(TranslatorCodec.encodeClear())
            clearPendingRepliesOnGlasses()
            sendStatus()
        }
        lastError = reason
        notice = ""
        notifyListeners()
    }

    /** 폰 버튼 — 나 말하기 */
    fun chooseMe() {
        if (!sessionActive) startSession()
        cancelLockTimeout()
        cancelAutoContinue()
        clearPendingRepliesOnGlasses()
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.TAP_ME)
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
    }

    /** 폰 버튼/안경 길게 누르기 — 상대 말하기 */
    fun chooseOther() {
        if (!sessionActive) startSession()
        cancelLockTimeout()
        cancelAutoContinue()
        clearPendingRepliesOnGlasses()
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
    }

    fun toggleTurn() {
        if (!sessionActive) startSession()
        cancelLockTimeout()
        cancelAutoContinue()
        clearPendingRepliesOnGlasses()
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.TOGGLE_TURN)
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
    }

    // ── 발화 처리 ─────────────────────────────────────────────────────

    /** 폰 마이크/HFP 또는 안경 직접 녹음에서 한 발화(16kHz 모노 PCM)가 완성됐을 때 */
    fun onUtterance(turn: String, pcm: ByteArray, sampleRate: Int = 16000) {
        if (!sessionActive || pendingRequest) return
        if (pcm.size < PcmAudio.BYTES_PER_MS * 250) return // 0.25초 미만은 버림
        // v1.2: 3초 이어듣기 대기 중에 말이 들어왔으면 그대로 번역한다
        cancelAutoContinue()
        val now = System.currentTimeMillis()
        lastSpeechAtMs = now
        lastRequestAtMs = now
        pendingUtteranceMs = (pcm.size / (sampleRate * 2.0) * 1000.0).toLong()
        pendingRequest = true
        turnMachine.handle(TurnEvent.VAD_END)
        // 번역 중에는 안경 마이크를 닫는다(mic_req off)
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
        val directionKey = if (turn == "me") Direction.KO_TO_TARGET.key else Direction.TARGET_TO_KO.key
        val audioSec = pcm.size / (sampleRate * 2.0)
        val context = synchronized(recentTurns) { recentTurns.toList().takeLast(GeminiProtocol.MAX_CONTEXT_TURNS) }
        repository.translate(
            directionKey = directionKey,
            audioPcm = pcm,
            audioSec = audioSec,
            contextTurns = context,
            nowMs = now
        ) { outcome -> main.post { handleOutcome(turn, outcome) } }
    }

    /** 직접 입력한 문장(텍스트 모드) — 오프라인/조용한 곳에서도 동작 */
    fun submitText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (pendingRequest) return
        if (!sessionActive) startSession()
        val turn = turnMachine.turn
        val now = System.currentTimeMillis()
        lastSpeechAtMs = now
        lastRequestAtMs = now
        pendingUtteranceMs = 0L
        pendingRequest = true
        turnMachine.handle(TurnEvent.VAD_END)
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
        val directionKey = if (turn == "me") Direction.KO_TO_TARGET.key else Direction.TARGET_TO_KO.key
        val context = synchronized(recentTurns) { recentTurns.toList().takeLast(GeminiProtocol.MAX_CONTEXT_TURNS) }
        repository.translate(
            directionKey = directionKey,
            textInput = clean,
            contextTurns = context,
            nowMs = now
        ) { outcome -> main.post { handleOutcome(turn, outcome) } }
    }

    private fun handleOutcome(turn: String, outcome: TranslatorRepository.Outcome) {
        pendingRequest = false
        if (outcome.result == null) {
            lastError = outcome.notice.ifBlank { "번역하지 못했습니다" }
            turnMachine.handle(TurnEvent.ERROR)
            notice = ""
            pendingReplies = null
            clearPendingRepliesOnGlasses()
            updateGlassesMicRequest()
            // v1.2 P1-08: 오류·SAFETY 안내를 안경에도 보여 준다
            sendStatus(lastError.take(44))
            notifyListeners()
            return
        }
        applyResult(turn, outcome)
    }

    private fun applyResult(turn: String, outcome: TranslatorRepository.Outcome) {
        val r = outcome.result ?: return
        val now = System.currentTimeMillis()
        lastResult = r
        lastResultAt = now
        lastError = ""
        notice = outcome.notice
        val isMine = r.direction == Direction.KO_TO_TARGET

        // 문맥용 최근 텍스트(음성 아님) — 최대 12개(800자 예산은 GeminiProtocol 이 줄 단위로 자른다)
        synchronized(recentTurns) {
            val speaker = if (isMine) "me" else "other"
            val text = if (isMine) r.translationKo else r.targetText
            // v1.1: 200자 절단 → 600자까지 보관(전체 800자/12턴 예산은 GeminiProtocol 이 줄 단위로 자른다)
            recentTurns.addLast(ContextTurn(speaker, text.take(600)))
            while (recentTurns.size > GeminiProtocol.MAX_CONTEXT_TURNS) recentTurns.removeFirst()
        }
        // 키 스트립 (숫자·금액·시간·게이트) — 확인 전까지 유지
        val extracted = KeyInfoExtractor.extract(r.translationKo, r.targetText)
        retainedStrip = KeyStripPolicy.retain(retainedStrip, extracted)
        stripText = retainedStrip.text

        // 턴 상태 전이
        if (isMine) turnMachine.handle(TurnEvent.RESULT_MINE) else turnMachine.handle(TurnEvent.RESULT_OTHER)

        val lang = prefs.targetLang
        val emergency = HangulPronunciation.isEmergency(r.translationKo) || HangulPronunciation.isEmergency(r.targetText)
        val urgent = HangulPronunciation.isUrgent(r.translationKo) || HangulPronunciation.isUrgent(r.targetText)
        val badge = buildBadge(isMine, lang, r, emergency)
        val mainRaw = (if (isMine) HangulPronunciation.forHud(r.targetText, r.pronunciationHangul) else r.translationKo)
            .ifBlank { r.translationKo.ifBlank { r.targetText } }
        val replies = if (!isMine) buildReplyMessage(r, now) else null
        val stateText = when {
            isMine -> "읽는 중 · 마이크 꺼짐 — 안경 1탭 = 재개"
            replies != null -> "답장 제안 — 안경 1탭 선택"
            else -> "상대 말 번역 — 내 차례"
        }
        val pages = buildPages(r, mainRaw, badge, stateText, urgent, now)
        pendingPages = pages
        pageIndex = 0
        val first = pages.firstOrNull()
        if (first != null) {
            lastSubtitle = first
            glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(first))
        }

        cancelLockTimeout()
        cancelDisplayDone()
        // 긴 사연(≥8초)은 표시가 끝난 뒤에도 상대 말 듣기(LISTEN_OTHER)를 유지한다
        displayDoneKeepOther = !isMine && replies == null && pendingUtteranceMs >= 8_000L
        if (isMine) {
            pendingReplies = null
            clearPendingRepliesOnGlasses()
            echoGuard.onPronunciationShown(now, mainRaw)
            // 잠금 타임아웃은 세대 가드 — 새 자막이 오면 옛 타임아웃이 새 잠금을 풀지 않는다
            scheduleLockTimeout(HangulPronunciation.readingLockMs(mainRaw))
        } else if (replies != null) {
            pendingReplies = replies
            turnMachine.handle(TurnEvent.REPLY_WAIT_OPEN)
            glassesLink?.broadcast(TranslatorCodec.encodeReply(replies))
            scheduleDisplayDone(if (pages.size > 1) 8_000L else 6_000L)
        } else {
            pendingReplies = null
            clearPendingRepliesOnGlasses()
            scheduleDisplayDone(if (pages.size > 1) 8_000L else 6_000L)
        }

        appendSessionLog(r, isMine, lang, now)
        saveRecentResult(r, badge, now)

        // TTS (기본 OFF — 켰을 때만, 통화 중에는 안 함)
        // v1.1: 내 말 차례에 내 한국어 원문(translationKo)을 읽지 않는다 — 한글 발음만 읽는다
        if (prefs.ttsOn) {
            val ttsText = if (isMine) r.pronunciationHangul else r.translationKo
            if (ttsText.isNotBlank()) TranslatorService.speak(appContext, ttsText)
        }

        updateGlassesMicRequest()
        // 오프라인/한도/오류 안내를 안경 상태줄에도 잠깐 보여 준다
        sendStatus(if (outcome.notice.isNotBlank()) outcome.notice.take(44) else "")
        notifyListeners()
    }

    private fun buildBadge(isMine: Boolean, lang: String, r: TranslationResult, emergency: Boolean): String {
        var base = if (isMine) UiPolicy.myBadge(lang) else UiPolicy.otherBadge(lang)
        if (r.engine == TranslationResult.ENGINE_MLKIT) base += " · ${FallbackPolicy.MLKIT_NO_CONTEXT_BADGE}"
        if (prefs.autoDetect && r.detectedLang.isNotBlank()) base += " · 감지 ${r.detectedLang}"
        base = SafetyPolicy.badge(base, r.translationKo + " " + r.targetText + " " + r.meaningNote, r.safetyFlag)
        if (emergency) base += " · 🚨 긴급"
        return base
    }

    private fun buildReplyMessage(r: TranslationResult, now: Long): ReplyMessage? {
        // v1.2 #6: 실명 대신 `[이름]` 자리표시 — 상대 프로필 이름을 마스킹
        val name = prefs.partnerName
        val opts = r.replySuggestions.take(2).map {
            ReplyOption(
                text = HudLayoutEngine.maskName(it.text.trim(), name),
                pronunciation = HangulPronunciation.normalize(HudLayoutEngine.maskName(it.pronunciationHangul, name)),
                meaningKo = HudLayoutEngine.maskName(it.meaningKo.trim(), name)
            )
        }.filter { it.text.isNotBlank() || it.pronunciation.isNotBlank() }
        if (opts.isEmpty()) return null
        return ReplyMessage(id = "reply-${r.requestId}", options = opts, selected = 0, turn = "me", sentAtMillis = now)
    }

    private fun buildPages(
        r: TranslationResult,
        mainRaw: String,
        badge: String,
        stateText: String,
        urgent: Boolean,
        now: Long
    ): List<SubtitleMessage> {
        val lang = prefs.targetLang
        val isMine = r.direction == Direction.KO_TO_TARGET
        val sizeForWrap = if (urgent || prefs.fontSizeKey == "small") 24f else 30f
        val lineCount = prefs.maxLines.coerceIn(1, 3)
        val pagesLines = TextCut.paginate(mainRaw, 448f, sizeForWrap, lineCount)
        return pagesLines.mapIndexed { idx, lines ->
            SubtitleMessage(
                id = "${r.requestId}-p${idx + 1}",
                mode = if (isMine) HudMode.MY_PRON else HudMode.OTHER_KO,
                main = lines.joinToString("\n"),
                original = if (idx == 0) TextCut.safeTruncate(r.targetText, 90) else "",
                pronunciation = r.pronunciationHangul,
                badge = badge,
                fontSize = prefs.fontSizeKey,
                maxLines = lineCount,
                durationMs = if (isMine) 12_000L else 9_000L,
                strip = stripText,
                turn = turnMachine.turn,
                mic = prefs.micPath.short,
                state = if (idx == 0) stateText else "",
                urgent = urgent,
                page = idx + 1,
                pages = pagesLines.size,
                sentAtMillis = now
            )
        }
    }

    private fun saveRecentResult(r: TranslationResult, badge: String, now: Long) {
        prefs.lastOriginal = r.targetText
        prefs.lastKorean = r.translationKo
        prefs.lastPron = r.pronunciationHangul
        prefs.lastBadge = badge
        prefs.lastEngine = r.engine
        prefs.lastAt = now
        prefs.lastTurn = turnMachine.turn
        prefs.lastDirection = r.direction.key
        val session = SessionCodec.applyResult(prefs.currentSession(active = true), r, now)
        prefs.sessionJson = SessionCodec.encode(session)
    }

    private fun appendSessionLog(r: TranslationResult, isMine: Boolean, lang: String, now: Long) {
        if (!prefs.sessionLogOn) return
        synchronized(logEntries) {
            val start = if (lastRequestAtMs > 0L) lastRequestAtMs else (now - r.elapsedMs).coerceAtLeast(0L)
            logEntries.add(
                SessionLogEntry(
                    index = logEntries.size + 1,
                    startMs = start,
                    endMs = maxOf(now, start + 500L),
                    speaker = if (isMine) "me" else "other",
                    direction = r.direction.key,
                    targetLang = lang,
                    sourceText = if (isMine) r.translationKo else r.targetText,
                    translatedText = if (isMine) r.targetText else r.translationKo,
                    pronunciation = r.pronunciationHangul,
                    engine = r.engine
                )
            )
            while (logEntries.size > MAX_LOG_ENTRIES) logEntries.removeAt(0)
        }
    }

    @Synchronized
    fun sessionLogEntries(): List<SessionLogEntry> = synchronized(logEntries) { logEntries.toList() }

    fun clearSessionLog() {
        synchronized(logEntries) { logEntries.clear() }
        notifyListeners()
    }

    // ── 2지선다 답장 제안 선택 ─────────────────────────────────────────

    /** 안경 1탭(`tap kind="pick"`) 또는 폰 카드 버튼에서 답장 제안을 고른다 */
    fun pickReply(index: Int) {
        val rm = pendingReplies ?: return
        val opt = rm.options.getOrNull(index) ?: rm.options.firstOrNull() ?: return
        if (!sessionActive) return
        val now = System.currentTimeMillis()
        cancelLockTimeout()
        cancelDisplayDone()
        cancelAutoContinue()
        pendingReplies = null
        glassesLink?.broadcast(TranslatorCodec.encodeClearReply())
        echoGuard.releaseReadingLock(now)
        turnMachine.handle(TurnEvent.REPLY_PICK) // SHOW_OTHER/REPLY_WAIT → SHOW_MINE
        val lang = prefs.targetLang
        val prevEngine = lastResult?.engine ?: TranslationResult.ENGINE_GEMINI
        val pron = HangulPronunciation.normalize(opt.pronunciation)
        val r = TranslationResult(
            requestId = "reply-$now",
            direction = Direction.KO_TO_TARGET,
            translationKo = opt.meaningKo.ifBlank { opt.text },
            targetText = opt.text,
            pronunciationHangul = pron,
            confidence = 1.0,
            safetyFlag = "",
            model = if (prevEngine == TranslationResult.ENGINE_MLKIT) "mlkit" else prefs.modelId,
            engine = prevEngine,
            meaningNote = ""
        )
        lastResult = r
        lastResultAt = now
        lastError = ""
        notice = "답장 제안 #${index + 1} 선택 — 소리내어 읽어 보세요"
        synchronized(recentTurns) {
            recentTurns.addLast(ContextTurn("me", r.translationKo.take(200)))
            while (recentTurns.size > GeminiProtocol.MAX_CONTEXT_TURNS) recentTurns.removeFirst()
        }
        val mainRaw = HangulPronunciation.forHud(r.targetText, r.pronunciationHangul)
            .ifBlank { r.targetText.ifBlank { r.translationKo } }
        val badge = SafetyPolicy.badge(UiPolicy.myBadge(lang) + " · 답장 선택", r.translationKo + " " + r.targetText, "")
        val stateText = "답장 선택 · 읽는 중 — 안경 1탭 = 재개"
        val urgent = HangulPronunciation.isUrgent(r.translationKo) || HangulPronunciation.isUrgent(r.targetText)
        val pages = buildPages(r, mainRaw, badge, stateText, urgent, now)
        pendingPages = pages
        pageIndex = 0
        pages.firstOrNull()?.let {
            lastSubtitle = it
            glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(it))
        }
        echoGuard.onPronunciationShown(now, mainRaw)
        scheduleLockTimeout(HangulPronunciation.readingLockMs(mainRaw))
        appendSessionLog(r, isMine = true, lang = lang, now = now)
        saveRecentResult(r, badge, now)
        if (prefs.ttsOn && r.pronunciationHangul.isNotBlank()) TranslatorService.speak(appContext, r.pronunciationHangul)
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    // ── 안경에서 온 메시지 ────────────────────────────────────────────

    fun onGlassesMessage(line: String) {
        when (TranslatorCodec.typeOf(line)) {
            Protocol.MessageType.HELLO -> {
                Log.i(TAG, "안경 hello — 세션 상태와 마지막 번역을 다시 보냅니다")
                replaySessionToGlasses()
            }
            Protocol.MessageType.VERSION_INFO -> {
                val v = TranslatorCodec.decodeVersionInfo(line) ?: return
                prefs.glassesVersionCode = v.versionCode
                prefs.glassesVersionName = v.versionName
                checkAutoPushGlasses()
                notifyListeners()
            }
            Protocol.MessageType.TAP -> {
                val tap = TranslatorCodec.decodeTap(line)
                handleTap(tap?.kind ?: TapMessage.KIND_RESUME, tap?.index ?: -1)
            }
            Protocol.MessageType.LONG_PRESS -> {
                chooseOther()
            }
            Protocol.MessageType.TOGGLE -> toggleTurn()
            Protocol.MessageType.MIC_START -> {
                glassesVad.reset(); glassesBuffer = ByteArrayOutputStream(); glassesSeqActive = false; expectedGlassesSeq = 0
            }
            Protocol.MessageType.MIC_CHUNK -> handleGlassesMicChunk(TranslatorCodec.decodeMicChunk(line))
            Protocol.MessageType.MIC_STOP -> finishGlassesMic(force = true)
            Protocol.MessageType.APK_RESULT -> {
                val res = TranslatorCodec.decodeApkResult(line)
                if (res?.ok == true) {
                    if (pendingPushedGlassesVersionCode > 0) {
                        prefs.lastPushedGlassesVersionCode = pendingPushedGlassesVersionCode
                        pendingPushedGlassesVersionCode = 0
                    }
                    notice = "안경 앱 전송 완료 — 안경 화면에서 설치를 확인하세요"
                } else {
                    pendingPushedGlassesVersionCode = 0
                    notice = "안경 앱 전송 실패: ${res?.message ?: ""}"
                }
                sendStatus(); notifyListeners()
            }
            Protocol.MessageType.BATTERY -> {
                val pct = TranslatorCodec.decodeBattery(line) ?: return
                glassesBatteryPercent = pct
                glassesBatteryAt = System.currentTimeMillis()
                sendStatus(); notifyListeners()
            }
        }
    }

    /** v1.2: 폰 메인 상태줄용 — 5분 이상 오래된 보고는 `-1` */
    fun glassesBatteryFresh(now: Long = System.currentTimeMillis()): Int {
        if (glassesBatteryPercent !in 0..100) return -1
        if (now - glassesBatteryAt > GLASSES_BATTERY_STALE_MS) return -1
        return glassesBatteryPercent
    }

    private fun replaySessionToGlasses() {
        val link = glassesLink ?: return
        val status = buildStatusMessage(notice.ifBlank { "세션 복원" })
        lastStatus = status
        link.broadcast(TranslatorCodec.encodeStatus(status))
        val sub = lastSubtitle
        if (sub != null) {
            link.broadcast(TranslatorCodec.encodeSubtitle(sub))
        } else {
            val savedKo = prefs.lastKorean
            if (savedKo.isNotBlank()) {
                val restored = SubtitleMessage(
                    id = "restored-${prefs.lastAt}",
                    mode = if (prefs.lastPron.isNotBlank()) HudMode.MY_PRON else HudMode.OTHER_KO,
                    main = if (prefs.lastPron.isNotBlank()) HangulPronunciation.forHud(prefs.lastOriginal, prefs.lastPron) else savedKo,
                    original = prefs.lastOriginal,
                    pronunciation = prefs.lastPron,
                    badge = prefs.lastBadge,
                    fontSize = prefs.fontSizeKey,
                    maxLines = 3,
                    durationMs = 10_000L,
                    strip = stripText,
                    turn = turnMachine.turn,
                    mic = prefs.micPath.short,
                    state = "이전 번역",
                    page = 1, pages = 1,
                    sentAtMillis = prefs.lastAt
                )
                lastSubtitle = restored
                link.broadcast(TranslatorCodec.encodeSubtitle(restored))
            }
        }
        pendingReplies?.let { link.broadcast(TranslatorCodec.encodeReply(it)) }
        // 한 번 재생했으면 접속 때 자동 replayJson 은 지워 중복 전송을 막는다
        link.replayJson = null
    }

    fun handleTap(kind: String, index: Int = -1) {
        val now = System.currentTimeMillis()
        cancelAutoContinue()
        when (kind) {
            TapMessage.KIND_PICK -> {
                pickReply(if (index >= 0) index else 0)
                return
            }
            TapMessage.KIND_NEXT -> {
                if (pendingPages.isNotEmpty() && pageIndex + 1 < pendingPages.size) {
                    pageIndex++
                    val next = pendingPages[pageIndex].copy(sentAtMillis = now)
                    lastSubtitle = next
                    glassesLink?.broadcast(TranslatorCodec.encodeSubtitle(next))
                    notifyListeners()
                    return
                }
                // 다음 페이지가 없으면 읽기 잠금 해제·재개로 본다
            }
            TapMessage.KIND_CONFIRM -> {
                retainedStrip = KeyStripPolicy.retain(retainedStrip, KeyStrip(), confirmed = true)
                stripText = ""
                lastSubtitle = lastSubtitle?.copy(strip = "")
                sendStatus()
                notifyListeners()
                return
            }
        }
        // 재개 — 읽는 동안 마이크 잠금을 즉시 풀고
        cancelLockTimeout()
        cancelDisplayDone()
        clearPendingRepliesOnGlasses()
        echoGuard.releaseReadingLock(now)
        if (sessionActive && (turnMachine.state == TurnState.SHOW_MINE || turnMachine.state == TurnState.SHOW_OTHER || turnMachine.state == TurnState.REPLY_WAIT || turnMachine.state == TurnState.LOCKED)) {
            turnMachine.handle(TurnEvent.GLASSES_TAP)
        } else if (!sessionActive) {
            startSession()
        }
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    private fun clearPendingRepliesOnGlasses() {
        pendingReplies = null
        glassesLink?.broadcast(TranslatorCodec.encodeClearReply())
    }

    // ── 안경 직접 녹음 (16kHz 모노 PCM 조각) ───────────────────────────

    private fun handleGlassesMicChunk(chunk: MicChunk?) {
        if (chunk == null) return
        if (!sessionActive || !prefs.micPath.usesGlassesMic) return
        val now = System.currentTimeMillis()
        if (!turnMachine.micShouldBeOpen() || !echoGuard.canOpenMic(now) || pendingRequest) {
            glassesBuffer = null
            glassesVad.reset()
            return
        }
        // chunk.seq 검증 — 빠진 조각·재전송 조각을 그대로 이어 붙이지 않는다(v1.1)
        if (!glassesSeqActive) {
            if (chunk.seq != 0) {
                // 중간부터 들어옴 — 새 시작(seq 0)을 기다린다
                return
            }
            glassesSeqActive = true
            expectedGlassesSeq = 0
        }
        if (chunk.seq != expectedGlassesSeq) {
            if (chunk.seq == 0) {
                glassesVad.reset(); glassesBuffer = null; expectedGlassesSeq = 0
            } else return
        }
        expectedGlassesSeq = chunk.seq + 1

        val pcm = try { Base64.decode(chunk.data, Base64.DEFAULT) } catch (_: Exception) { return }
        if (pcm.isEmpty()) return
        var buf = glassesBuffer
        if (buf == null) {
            buf = ByteArrayOutputStream()
            glassesBuffer = buf
            glassesVad.reset()
            glassesTurn = turnMachine.turn
        }
        val frameMs = (pcm.size / PcmAudio.BYTES_PER_MS).coerceAtLeast(10)
        val rms = PcmAudio.rms(pcm)
        val event = glassesVad.onFrame(rms, frameMs)
        if (glassesVad.speaking || event == AdaptiveVadDetector.Event.SPEECH_START) buf.write(pcm)
        when (event) {
            AdaptiveVadDetector.Event.SPEECH_START -> {
                glassesTurn = turnMachine.turn
                glassesBuffer = ByteArrayOutputStream()
                glassesBuffer!!.write(PcmAudio.silenceMs(150))
                glassesBuffer!!.write(pcm)
            }
            AdaptiveVadDetector.Event.UTTERANCE_END, AdaptiveVadDetector.Event.TOO_LONG -> finishGlassesMic(force = false)
            else -> {}
        }
        if (chunk.final) finishGlassesMic(force = true)
    }

    private fun finishGlassesMic(force: Boolean) {
        val buf = glassesBuffer
        val bytes = buf?.toByteArray()
        glassesBuffer = null
        glassesVad.reset()
        glassesSeqActive = false
        if (force && (bytes == null || bytes.isEmpty())) return
        if (bytes != null && bytes.size >= PcmAudio.BYTES_PER_MS * 250) {
            onUtterance(glassesTurn, bytes, PcmAudio.DEFAULT_SAMPLE_RATE)
        }
    }

    // ── 안경으로 상태 보내기 ───────────────────────────────────────────

    private fun buildStatusMessage(text: String = ""): StatusMessage {
        val now = System.currentTimeMillis()
        val micOpen = sessionActive && turnMachine.micShouldBeOpen() && echoGuard.canOpenMic(now) && !pendingRequest
        return StatusMessage(
            text = text,
            count = 0,
            message = "",
            connected = linkConnected(),
            batteryPercent = glassesBatteryFresh(),
            micOn = micOpen,
            turn = turnMachine.turn,
            locked = echoGuard.isReadingLocked(now) || turnMachine.state == TurnState.SHOW_MINE || turnMachine.state == TurnState.LOCKED,
            tone = TonePolicy.label(prefs.toneMode),
            night = prefs.nightMode,
            autoContinue = autoContinueArmed,
            earbudTts = prefs.ttsOn && TranslatorService.earbudReady
        )
    }

    fun sendStatus(text: String = "") {
        val msg = buildStatusMessage(text)
        lastStatus = msg
        glassesLink?.broadcast(TranslatorCodec.encodeStatus(msg))
    }

    /** 안경 직접 녹음 경로일 때만 `mic_req` 를 켜고 끈다 (같은 값 반복 전송 방지) */
    fun updateGlassesMicRequest() {
        val service = TranslatorService.instance ?: return
        val now = System.currentTimeMillis()
        val want = sessionActive && prefs.micPath.usesGlassesMic &&
            turnMachine.micShouldBeOpen() && echoGuard.canOpenMic(now) && linkConnected() && !pendingRequest
        if (want == glassesMicRequested) return
        glassesMicRequested = want
        lastMicRequestSentAt = now
        service.requestGlassesMic(want)
    }

    /** 잠금 시간이 끝나거나 TTS 가 끝났을 때 마이크를 다시 연다 */
    fun refreshMicState() {
        val now = System.currentTimeMillis()
        if (turnMachine.state == TurnState.SHOW_MINE && !echoGuard.isReadingLocked(now) && !echoGuard.ttsPlaying) {
            turnMachine.handle(TurnEvent.LOCK_TIMEOUT)
            clearPendingRepliesOnGlasses()
        }
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    fun glassesMicRequestedNow(): Boolean = glassesMicRequested

    /** 자동 펌업 — 안경 버전을 받았을 때 이미 받아 둔 안경 APK 를 보낸다 */
    private fun checkAutoPushGlasses() {
        if (!prefs.autoPushGlasses) return
        val um = UpdateManager(appContext, prefs)
        um.checkAsync(force = false) { check ->
            val remote = check.remote ?: return@checkAsync
            val asset = remote.glassesApk ?: return@checkAsync
            val cached = um.cachedApk(asset.name, remote.versionCode)
            val should = com.balni.translator.shared.update.UpdatePolicy.shouldPushGlasses(
                glassesVersionCode = prefs.glassesVersionCode,
                remoteVersionCode = remote.versionCode,
                autoPushEnabled = prefs.autoPushGlasses,
                glassesConnected = linkConnected(),
                alreadyPushedVersionCode = prefs.lastPushedGlassesVersionCode,
                alreadyDownloaded = cached != null
            )
            if (should) {
                TranslatorService.pushGlassesApk(appContext, cached!!, remote)
            }
        }
    }

    fun clearLastError() {
        lastError = ""
        notifyListeners()
    }

    /** AI 모델 비용 추정용 — 마지막 요청 모델 */
    fun currentModel(): String = GeminiModelPolicy.normalize(prefs.modelId)

    /** v1.2: 결과 카드 `다시 듣기` — 마지막 문장을 0.75배속으로 다시 읽는다 */
    fun replayLastSpeech() {
        val r = lastResult ?: return
        val text = if (r.direction == Direction.KO_TO_TARGET) r.pronunciationHangul.ifBlank { r.targetText } else r.translationKo
        if (text.isNotBlank()) TranslatorService.speak(appContext, text, rate = 0.75f)
    }
}
