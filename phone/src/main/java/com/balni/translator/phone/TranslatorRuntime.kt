package com.balni.translator.phone

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import com.balni.translator.shared.audio.PcmAudio
import com.balni.translator.shared.audio.VadDetector
import com.balni.translator.shared.engine.ContextTurn
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.engine.IdempotencyStore
import com.balni.translator.shared.engine.TranslationResult
import com.balni.translator.shared.extract.KeyInfoExtractor
import com.balni.translator.shared.extract.KeyStripPolicy
import com.balni.translator.shared.extract.KeyStrip
import com.balni.translator.shared.fallback.TranslationLane
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.MicChunk
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TapMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.session.SessionCodec
import com.balni.translator.shared.session.SessionState
import com.balni.translator.shared.text.HangulPronunciation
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
 * · 안경이 `hello` 로 붙으면 **현재 상태 + 마지막 자막**을 다시 보낸다(재연결 시 세션·언어·최근 번역 복원).
 * · 안경에서 온 `tap`/`longpress`/`toggle`/`mic_chunk` 를 처리하고, 결과를 HUD(`subtitle`)·상태(`status`)로 보낸다.
 * · 사용량·사용 설정은 [Prefs] 에 저장한다(대화 원문·음성은 저장하지 않음).
 */
object TranslatorRuntime {

    private const val TAG = "TranslatorRuntime"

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

    private var retainedStrip: KeyStrip = KeyStrip()
    private var pendingPages: List<SubtitleMessage> = emptyList()
    private var pageIndex: Int = 0
    private var lastSpeechAtMs: Long = 0L
    private var lastMicRequestSentAt: Long = 0L

    // 안경 직접 녹음 버퍼(VAD)
    private val glassesVad = VadDetector()
    private var glassesBuffer: ByteArrayOutputStream? = null
    private var glassesTurn: String = "other"
    private var glassesSeq: Int = 0

    private val lockTimeoutRunnable = Runnable {
        if (turnMachine.state == TurnState.SHOW_MINE) {
            echoGuard.releaseReadingLock(System.currentTimeMillis())
            turnMachine.handle(TurnEvent.LOCK_TIMEOUT)
            updateGlassesMicRequest()
            sendStatus()
            notifyListeners()
        }
    }

    /** 상대 말 번역을 잠깐 보여 준 뒤 자동으로 내 차례(마이크 열기)로 넘어간다 */
    private val displayDoneRunnable = Runnable {
        if (turnMachine.state == TurnState.SHOW_OTHER) {
            turnMachine.handle(TurnEvent.DISPLAY_DONE)
            updateGlassesMicRequest()
            sendStatus()
            notifyListeners()
        }
    }

    private val silenceCheckRunnable = object : Runnable {
        override fun run() {
            if (sessionActive && lastSpeechAtMs > 0L && SilenceClearPolicy.shouldClear(lastSpeechAtMs, System.currentTimeMillis(), pendingRequest)) {
                main.post {
                    lastSubtitle = null
                    glassesLink?.broadcast(TranslatorCodec.encodeClear())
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
            turnMachine.primeTurn(prefs.lastTurn)
            // 재시작 복원: 마지막 번역 1건
            if (prefs.lastKorean.isNotBlank() || prefs.lastOriginal.isNotBlank()) {
                lastResult = TranslationResult(
                    direction = if (prefs.lastPron.isNotBlank()) Direction.KO_TO_TARGET else Direction.TARGET_TO_KO,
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
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.START)
        TranslatorService.startSession(appContext)
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    fun stopSession() {
        if (!sessionActive) return
        sessionActive = false
        pendingRequest = false
        main.removeCallbacks(lockTimeoutRunnable)
        main.removeCallbacks(displayDoneRunnable)
        TranslatorService.stopSession(appContext)
        turnMachine.handle(TurnEvent.STOP)
        updateGlassesMicRequest()
        glassesLink?.broadcast(TranslatorCodec.encodeClear())
        lastSubtitle = null
        sendStatus()
        notifyListeners()
    }

    /** 폰 버튼 — 나 말하기 */
    fun chooseMe() {
        if (!sessionActive) startSession()
        main.removeCallbacks(lockTimeoutRunnable)
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.TAP_ME)
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
    }

    /** 폰 버튼/안경 길게 누르기 — 상대 말하기 */
    fun chooseOther() {
        if (!sessionActive) startSession()
        main.removeCallbacks(lockTimeoutRunnable)
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
    }

    fun toggleTurn() {
        if (!sessionActive) startSession()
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
        val now = System.currentTimeMillis()
        lastSpeechAtMs = now
        pendingRequest = true
        turnMachine.handle(TurnEvent.VAD_END)
        sendStatus(); notifyListeners()
        val directionKey = if (turn == "me") Direction.KO_TO_TARGET.key else Direction.TARGET_TO_KO.key
        val audioSec = pcm.size / (sampleRate * 2.0)
        val context = synchronized(recentTurns) { recentTurns.toList().takeLast(6) }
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
        pendingRequest = true
        turnMachine.handle(TurnEvent.VAD_END)
        sendStatus(); notifyListeners()
        val directionKey = if (turn == "me") Direction.KO_TO_TARGET.key else Direction.TARGET_TO_KO.key
        val context = synchronized(recentTurns) { recentTurns.toList().takeLast(6) }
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
            updateGlassesMicRequest()
            sendStatus()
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

        // 문맥용 최근 텍스트(음성 아님) — 최대 12개
        synchronized(recentTurns) {
            val speaker = if (r.direction == Direction.KO_TO_TARGET) "me" else "other"
            val text = if (r.direction == Direction.KO_TO_TARGET) r.translationKo else r.targetText
            recentTurns.addLast(ContextTurn(speaker, text.take(200)))
            while (recentTurns.size > 12) recentTurns.removeFirst()
        }
        // 키 스트립 (숫자·금액·시간·게이트) — 확인 전까지 유지
        val extracted = KeyInfoExtractor.extract(r.translationKo, r.targetText)
        retainedStrip = KeyStripPolicy.retain(retainedStrip, extracted)
        stripText = retainedStrip.text

        // 턴 상태 전이
        if (turn == "me") turnMachine.handle(TurnEvent.RESULT_MINE) else turnMachine.handle(TurnEvent.RESULT_OTHER)

        // 안경 HUD 메시지 만들기 (30px 3줄 → 넘치면 24px 3줄/페이지)
        val lang = prefs.targetLang
        val isMine = r.direction == Direction.KO_TO_TARGET
        val mainRaw = (if (isMine) HangulPronunciation.forHud(r.targetText, r.pronunciationHangul) else r.translationKo)
            .ifBlank { r.translationKo.ifBlank { r.targetText } }
        val original = r.targetText
        val badge = if (isMine) "[KO → ${lang.uppercase()}] 내 말 · 한글 발음" else UiPolicy.otherBadge(lang)
        val urgent = HangulPronunciation.isUrgent(r.translationKo) || HangulPronunciation.isUrgent(mainRaw)
        val sizeForWrap = if (urgent || prefs.fontSizeKey == "small") 24f else 30f
        val pagesLines = TextCut.paginate(mainRaw, 448f, sizeForWrap, 3)
        val pages = pagesLines.mapIndexed { idx, lines ->
            SubtitleMessage(
                id = "${r.requestId}-p${idx + 1}",
                mode = if (isMine) HudMode.MY_PRON else HudMode.OTHER_KO,
                main = lines.joinToString("\n"),
                original = if (idx == 0) TextCut.safeTruncate(original, 90) else "",
                pronunciation = r.pronunciationHangul,
                badge = badge,
                fontSize = prefs.fontSizeKey,
                maxLines = 3,
                durationMs = if (isMine) 12_000L else 9_000L,
                strip = stripText,
                turn = turnMachine.turn,
                mic = prefs.micPath.short,
                state = if (isMine) "읽는 중 · 마이크 꺼짐 — 안경 1탭 = 재개" else "상대 말 번역 — 내 차례",
                urgent = urgent,
                page = idx + 1,
                pages = pagesLines.size,
                sentAtMillis = now
            )
        }
        pendingPages = pages
        pageIndex = 0
        val first = pages.firstOrNull()
        if (first != null) {
            lastSubtitle = first
            // 깜빡임 억제용: 최종 자막은 항상 전송
            glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(first))
        }

        // 읽는 동안 마이크 잠금 (내 말일 때) / 상대 말 번역은 잠깐 보여 준 뒤 내 차례로
        main.removeCallbacks(lockTimeoutRunnable)
        main.removeCallbacks(displayDoneRunnable)
        if (isMine) {
            val pron = mainRaw
            echoGuard.onPronunciationShown(now, pron)
            main.postDelayed(lockTimeoutRunnable, HangulPronunciation.readingLockMs(pron))
        } else {
            main.postDelayed(displayDoneRunnable, if (pages.size > 1) 6_000L else 3_500L)
        }

        // 저장 (복원용 1건 + 세션)
        prefs.lastOriginal = r.targetText
        prefs.lastKorean = r.translationKo
        prefs.lastPron = r.pronunciationHangul
        prefs.lastBadge = badge
        prefs.lastEngine = r.engine
        prefs.lastAt = now
        prefs.lastTurn = turnMachine.turn
        val session = SessionCodec.applyResult(prefs.currentSession(active = true), r, now)
        prefs.sessionJson = SessionCodec.encode(session)

        // TTS (기본 OFF — 켰을 때만, 통화 중에는 안 함)
        if (prefs.ttsOn && r.translationKo.isNotBlank()) {
            TranslatorService.speak(appContext, r.translationKo)
        }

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
                handleTap(tap?.kind ?: TapMessage.KIND_RESUME)
            }
            Protocol.MessageType.LONG_PRESS -> {
                chooseOther()
            }
            Protocol.MessageType.TOGGLE -> toggleTurn()
            Protocol.MessageType.MIC_START -> {
                glassesVad.reset(); glassesBuffer = ByteArrayOutputStream(); glassesSeq = 0
            }
            Protocol.MessageType.MIC_CHUNK -> handleGlassesMicChunk(TranslatorCodec.decodeMicChunk(line))
            Protocol.MessageType.MIC_STOP -> finishGlassesMic(force = true)
            Protocol.MessageType.APK_RESULT -> {
                val res = TranslatorCodec.decodeApkResult(line)
                notice = if (res?.ok == true) "안경 앱 전송 완료 — 안경 화면에서 설치를 확인하세요" else "안경 앱 전송 실패: ${res?.message ?: ""}"
                sendStatus(); notifyListeners()
            }
        }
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
    }

    fun handleTap(kind: String) {
        val now = System.currentTimeMillis()
        when (kind) {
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
        // 재개 — 읽는 동안 마이크 잠금을 즉시 풀고 상대 말 듣기로
        main.removeCallbacks(lockTimeoutRunnable)
        main.removeCallbacks(displayDoneRunnable)
        echoGuard.releaseReadingLock(now)
        if (sessionActive && (turnMachine.state == TurnState.SHOW_MINE || turnMachine.state == TurnState.SHOW_OTHER || turnMachine.state == TurnState.LOCKED)) {
            turnMachine.handle(TurnEvent.GLASSES_TAP)
        } else if (!sessionActive) {
            startSession()
        }
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    // ── 안경 직접 녹음 (16kHz 모노 PCM 조각) ───────────────────────────

    private fun handleGlassesMicChunk(chunk: MicChunk?) {
        if (chunk == null) return
        if (!sessionActive || !prefs.micPath.usesGlassesMic) return
        if (!turnMachine.micShouldBeOpen() || !echoGuard.canOpenMic(System.currentTimeMillis())) {
            glassesBuffer = null
            glassesVad.reset()
            return
        }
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
        if (glassesVad.speaking || event == VadDetector.Event.SPEECH_START) buf.write(pcm)
        glassesSeq++
        when (event) {
            VadDetector.Event.SPEECH_START -> {
                glassesTurn = turnMachine.turn
                glassesBuffer = ByteArrayOutputStream()
                glassesBuffer!!.write(PcmAudio.silenceMs(150))
                glassesBuffer!!.write(pcm)
            }
            VadDetector.Event.UTTERANCE_END, VadDetector.Event.TOO_LONG -> finishGlassesMic(force = false)
            else -> {}
        }
        if (chunk.final) finishGlassesMic(force = true)
    }

    private fun finishGlassesMic(force: Boolean) {
        val buf = glassesBuffer
        val bytes = buf?.toByteArray()
        glassesBuffer = null
        glassesVad.reset()
        if (force && (bytes == null || bytes.isEmpty())) return
        if (bytes != null && bytes.size >= PcmAudio.BYTES_PER_MS * 250) {
            onUtterance(glassesTurn, bytes, PcmAudio.DEFAULT_SAMPLE_RATE)
        }
    }

    // ── 안경으로 상태 보내기 ───────────────────────────────────────────

    private fun buildStatusMessage(text: String = ""): StatusMessage {
        val now = System.currentTimeMillis()
        val micOpen = sessionActive && turnMachine.micShouldBeOpen() && echoGuard.canOpenMic(now)
        return StatusMessage(
            text = text,
            count = 0,
            message = "",
            connected = linkConnected(),
            batteryPercent = -1,
            micOn = micOpen,
            turn = turnMachine.turn,
            locked = echoGuard.isReadingLocked(now) || turnMachine.state == TurnState.SHOW_MINE || turnMachine.state == TurnState.LOCKED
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
}
