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
import com.balni.translator.shared.engine.PrepNotes
import com.balni.translator.shared.engine.IdempotencyStore
import com.balni.translator.shared.engine.TonePolicy
import com.balni.translator.shared.engine.TranslationResult
import com.balni.translator.shared.extract.KeyInfoExtractor
import com.balni.translator.shared.extract.KeyStrip
import com.balni.translator.shared.extract.KeyStripPolicy
import com.balni.translator.shared.fallback.FallbackPolicy
import com.balni.translator.shared.fallback.TranslationLane
import com.balni.translator.shared.hud.BubblePagePolicy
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
import com.balni.translator.shared.reply.FavoritePhrase
import com.balni.translator.shared.reply.FavoritePhraseStore
import com.balni.translator.shared.reply.ReplyVoiceMatcher
import com.balni.translator.shared.rescue.RescuePhrase
import com.balni.translator.shared.rescue.RescuePhrasePolicy
import com.balni.translator.shared.rescue.RescueSet
import com.balni.translator.shared.session.QuickGist
import com.balni.translator.shared.session.QuickGistPolicy
import com.balni.translator.shared.session.SessionCodec
import com.balni.translator.shared.session.SessionGeneration
import com.balni.translator.shared.session.SessionLogEntry
import com.balni.translator.shared.session.SessionState
import com.balni.translator.shared.session.SessionSummarizer
import com.balni.translator.shared.session.SessionSummary
import com.balni.translator.shared.text.HangulPronunciation
import com.balni.translator.shared.text.SafetyPolicy
import com.balni.translator.shared.text.TextCut
import com.balni.translator.shared.text.TtsVoice
import com.balni.translator.shared.engine.AutoLangDetect
import com.balni.translator.shared.audio.ListenRangePolicy
import com.balni.translator.shared.audio.LongUtterancePolicy
import com.balni.translator.shared.audio.UtteranceQueue
import com.balni.translator.shared.audio.DataSaverPolicy
import com.balni.translator.shared.emergency.EmergencyCardPolicy
import com.balni.translator.shared.emergency.MedicalCard
import com.balni.translator.shared.hud.EcoModePolicy
import com.balni.translator.shared.hud.QuietModePolicy
import com.balni.translator.shared.lang.LangRegistry
import com.balni.translator.shared.offline.OfflinePack
import com.balni.translator.shared.offline.OfflinePhrase
import com.balni.translator.shared.offline.OfflinePhrasePack
import com.balni.translator.shared.session.ArchiveEntry
import com.balni.translator.shared.session.ConversationArchivePolicy
import com.balni.translator.shared.session.TripWipePolicy
import com.balni.translator.shared.turn.CallTranslationPolicy
import com.balni.translator.shared.turn.IdlePausePolicy
import com.balni.translator.shared.turn.EchoGuard
import com.balni.translator.shared.turn.SilenceClearPolicy
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import com.balni.translator.shared.v172.AmbientTurnPolicy
import com.balni.translator.shared.v172.MicCapturePolicy
import com.balni.translator.shared.v172.GlassesSeqTracker
import com.balni.translator.shared.v172.MicMeterPolicy
import com.balni.translator.shared.v172.TurnBootstrap
import com.balni.translator.shared.v173.ReplyHintDeferPolicy
import com.balni.translator.shared.v174.ChunkerTailPolicy
import com.balni.translator.shared.v174.NoisyEnvPolicy
import com.balni.translator.shared.v174.PrerollBuffer
import com.balni.translator.shared.v174.ServiceTokenPolicy
import com.balni.translator.shared.v174.SoftGainPolicy
import com.balni.translator.shared.v174.TtsTimerPolicy
import com.balni.translator.shared.v18.DeferredReplyPolicy
import com.balni.translator.shared.v18.LiveEndpointPolicy
import com.balni.translator.shared.v18.LiveSessionPolicy
import com.balni.translator.shared.v18.MicStopFragmentPolicy
import com.balni.translator.shared.v18.NetLatencyPolicy
import com.balni.translator.shared.v18.ReplayPartialPolicy
import com.balni.translator.shared.v18.TtsSentencePolicy
import com.balni.translator.shared.v18.TtsSentenceQueue
import com.balni.translator.shared.v18.TurnOverrideGuardPolicy
import com.balni.translator.shared.v183.LiveCloseReasonPolicy
import com.balni.translator.shared.v185.LiveTurnPolicy
import com.balni.translator.shared.v186.KanaHangulV186
import com.balni.translator.shared.v186.LiveAudioTuningV186
import com.balni.translator.shared.v186.LiveDualPrewarmPolicy
import com.balni.translator.shared.v186.LiveLatencyTracker
import com.balni.translator.shared.v186.LiveSpeechRatePolicy
import com.balni.translator.shared.v186.LiveSubtitleThrottleV186
import com.balni.translator.shared.v186.MineTurnAudioPolicy
import com.balni.translator.shared.v187.LiveAutoLangV187
import com.balni.translator.shared.v187.LiveSubtitleThrottleV187
import com.balni.translator.shared.v187.PronHangulV187
import com.balni.translator.shared.v188.AutoDetectRestartV188
import com.balni.translator.shared.v188.LiveAutoRefineV188
import com.balni.translator.shared.usage.UsageMeter
import com.balni.translator.shared.usage.UsageTracker
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList

/** v1.3 답장 대기 중 음성 단계 — 추천 답변 발음 매칭 → 없으면 `[직접 말하기]` 카드 → 발음 따라 읽기 완료 */
enum class ReplyVoiceStage { NONE, CHOOSING, CUSTOM_READ }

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

    /** v1.3 ①: 답장 대기 중 음성 단계 — 추천 답변 매칭 대기 / `[직접 말하기]` 발음 완료 대기 */
    @Volatile var replyStage: ReplyVoiceStage = ReplyVoiceStage.NONE
        private set
    /** v1.3 ④: 답장 표시 중 `[내 차례]`로 열어 한국어 직접 답변을 말하는 중 */
    @Volatile var directReplyMode: Boolean = false
        private set
    private var replyTimeoutTask: Runnable? = null
    private var replyTimeoutGen: Int = 0
    private var pickFeedbackGen: Int = 0
    /** v1.6-AUTO-TURN-HANDOFF-10S-01: 답장 대기 최대 10초 · 남은 시간 카운트(10→0) */
    private const val REPLY_WAIT_MS = 10_000L
    private const val CUSTOM_REPLY_WAIT_MS = 10_000L
    private const val PICK_FEEDBACK_MS = 650L
    /** v1.6: TTS 재생 종료 뒤 에코 가드(0.3~0.5초) — 그 뒤 상대방 차례로 전환 */
    private const val REPLY_HANDOFF_ECHO_GUARD_MS = 400L

    /** v1.6-AUTO-TURN-HANDOFF-10S-01: 답장 대기 남은 초 (0이면 없음) — 안경 왼쪽 위 구석·폰 답장 줄에 표시 */
    @Volatile var replyCountdownSec: Int = 0
        private set
    private var replyDeadlineMs: Long = 0L
    private var replyCountdownTask: Runnable? = null
    /** v1.6: 답장 TTS 가 끝나면 상대방 차례로 자동 전환 대기 중 */
    @Volatile var replyHandoffPending: Boolean = false
        private set
    private var replyHandoffTask: Runnable? = null
    private var replyHandoffGen: Int = 0

    /** v1.6-VOICE-FEEDBACK-TAB-01: 음성제보 녹음 중 — 통역 마이크(폰·안경)·완료 처리를 잠시 멈춘다 */
    @Volatile var feedbackMicActive: Boolean = false
        private set

    /** v1.7.1-FAST-SPEECH-STREAM-CHUNK-01 ③: 번역·표시 중에 들어온 다음 발화를 놓치지 않게 버퍼링
     *  v1.8 #9 v1.7.4-NET-FALLBACK-LATENCY-01: 용량 2 → 4 (짧은 조각 요청이 늘어도 다음 발화가 조용히 증발하지 않는다) */
    private data class QueuedUtterance(val turn: String, val pcm: ByteArray, val sampleRate: Int, val partIndex: Int, val finalPart: Boolean = true)
    private val utteranceQueue = UtteranceQueue<QueuedUtterance>(NetLatencyPolicy.UTTERANCE_QUEUE_CAPACITY)
    /** v1.8 #4↔#10↔#6: 상대 발화 중 보류한 완성 문장 TTS 큐 — 발화가 끝나면 문장 단위 QUEUE_ADD 로 이어 읽는다 */
    private val ttsHoldQueue = TtsSentenceQueue()
    /** v1.8 #6: 방금 번역문에서 이미 문장으로 잘라 낸 위치 */
    private var ttsReadCursor: Int = 0
    /** v1.8 #15: 발화 중 표시한 장문 경고 — applyResult 가 덮어쓰지 않게 한다 */
    @Volatile private var pendingLongWarn: Boolean = false
    /** v1.8 #13: 턴을 강제로 바꾼 시각 — 그 직후 늦게 온 반대 턴 발화를 버린다 */
    @Volatile private var turnOverrideAtMs: Long = 0L
    /** v1.8 #18: 보류 답변힌트 고지 타임아웃 세대 */
    private var deferredReplyFlushGen: Int = 0
    private var deferredReplyFlushTask: Runnable? = null
    /** v1.8 S2-T01: 안경 직접 녹음에서 번역 중 시작한 다음 발화를 결과가 먼저 와도 끝까지 받는다 */
    private var glassesArmedWhileTranslating: Boolean = false

    // ── v1.8-GEMINI-LIVE-TRANSLATE-WS-01: Gemini Live 실시간 동시통역 ─────────────
    /** Live 모드가 이번 세션에서 켜져 있는가(정상 연결 또는 재연결 중) — 폴백 시 false 가 되고 기존 방식으로 동작 */
    @Volatile var liveActive: Boolean = false
        private set
    @Volatile var liveStatus: String = ""
        private set
    private var liveClient: GeminiLiveClient? = null
    private var liveAudioPlayer: LiveAudioPlayer? = null
    private var liveSessionStartedAtMs: Long = 0L
    private var liveLastActivityAtMs: Long = 0L
    private var liveRenewAtMs: Long = 0L
    private var liveReconnectAttempts: Int = 0
    @Volatile private var liveResumptionHandle: String = ""
    private var liveTextAcc: StringBuilder? = null
    @Volatile private var liveIdleClosed: Boolean = false
    /** v1.8.1: 마지막 Live 연결 종료 사유(재연결까지 실패했을 때 안내 줄에 짧게 표기) */
    @Volatile private var liveLastCloseReason: String = ""
    /**
     * v1.8.5 `v1.8.5-LIVE-TARGET-LANG-BY-TURN-01`: 지금 Live 세션이 `translationConfig.targetLanguageCode` 로 잡은 언어 —
     * `ko` = 상대 차례(외국어 → 한국어) · 그 외(`ja` 등) = 내 차례(한국어 → 현지어). HUD 모드·배지·기록 방향도 이 값으로 정한다.
     */
    @Volatile private var liveSetupTarget: String = ""
    /** v1.8.5 B2(같은 항목): Live 접속 세대 — 턴 전환으로 클라이언트를 갈아끼우면 이전 세션의 늦은 자막·오디오를 버린다 */
    @Volatile private var liveGeneration: Int = 0
    /** v1.8.5 B5: Live 입력 원문(`inputTranscription`) 누적 — 상대 외국어 원문 · 내 말 한국어 원문 */
    private var liveInputAcc: StringBuilder? = null
    /** v1.8.6 ①: 이중 Live 세션 프리웜 — 반대 턴 세션(웜)과 활성/웜 세션 id */
    private var liveWarmClient: GeminiLiveClient? = null
    private var liveWarmTarget: String = ""
    @Volatile private var liveWarmReady: Boolean = false
    @Volatile private var liveActiveCid: Int = 0
    private var liveWarmCid: Int = 0
    private var liveClientSeq: Int = 0
    /** 웜 세션이 거부(무료 티어 동시 세션 제한 등)되면 이번 세션은 단일 세션으로 계속한다 */
    @Volatile private var livePrewarmDegraded: Boolean = false
    /** v1.8.6 ④: 실시간 지연 계측 — 첫 글자 · 첫 음성 · 백로그(ms) */
    private val liveLatency = LiveLatencyTracker()
    /** v1.8.6 ⑨: 한자 독음 경량 보강 세대 — 늦은 응답이 새 자막을 덮지 않게 */
    private var liveReadingSeq: Int = 0
    /** v1.8.7 ①: Live 자동 언어 감지 경량 보강 세대 — 늦은 판별 결과가 새 발화를 덮지 않게 */
    private var liveLangRefineSeq: Int = 0
    /** v1.8.8: 듣는 중 보조 판별 중복 방지 — 마지막 보조 호출 글자 수·시각 */
    private var liveLangRefineLen: Int = 0
    private var liveLangRefineAtMs: Long = 0L
    /** v1.7.3-CONTINUOUS-TRANSLATE-DEFER-REPLY-01: 진행 중인 요청이 분할 중간 조각인가 */
    private var pendingPartIntermediate: Boolean = false
    /** v1.7.3: 폰 마이크 VAD 가 상대 발화를 계속 듣고 있는지(서비스에서 보고) */
    @Volatile private var otherMicSpeaking: Boolean = false
    /** v1.7.3: 연속 발화 중 억제해 보관한 답변힌트 후보 — 발화가 끝난 뒤 1회만 사용 */
    private var deferredReplyMessage: ReplyMessage? = null
    /** v1.7 ①: 스트리밍으로 받는 중인 부분 번역(폰 카드·안경에 나오는 대로 표시) */
    @Volatile var streamingPreview: String = ""
        private set
    /** v1.8.2 LIVE-AUDIO-LOW-LATENCY-01: 스트리밍 부분 자막 최소 간격 200ms → 80ms(SPP 폭주 방지 최소 상한) */
    /** v1.8.6 ② `LIVE-SUBTITLE-THROTTLE-30MS-01`: 80ms → 35ms (최신값 병합·세대 가드 유지) */
    /** v1.8.7 `LIVE-FASTEST-SPEECH-AND-TEXT-01`: 35ms(LiveSubtitleThrottleV186.SUBTITLE_THROTTLE_MS) → 16ms */
    private val streamingThrottle = com.balni.translator.shared.turn.HudSendThrottle(
        LiveSubtitleThrottleV187.SUBTITLE_THROTTLE_MS
    )
    /** v1.8.2: 스로틀에 걸려 못 보낸 마지막 부분 자막을 창 끝에 보내기 위한 예약 */
    private var livePartialFlush: Runnable? = null
    private var streamPartialFlush: Runnable? = null
    private var pendingStreamPartial: TranslationResult? = null
    private var pendingStreamPartialGen: Int = -1
    /** v1.7 ②: 같은 발화가 호흡 틈에서 잘려 들어올 때 chunk 번호(0 = 첫 chunk) */
    private var utterancePartIndex: Int = 0
    /** v1.7-REPLY-VOICE-MIC-GUARD-01: 답장 음성 인식 실패 횟수 — 1회 확인·재시도 뒤에만 오디오 직접 번역 */
    private var replySttFails: Int = 0

    /** v1.7.1-SESSION-GEN-GUARD-01: 세션 세대 — startSession/stopSession 때마다 올라가고, 늦게 온 응답은 버린다 */
    private val sessionGeneration = SessionGeneration()
    private val sessionGen: Int get() = sessionGeneration.current()
    /** v1.7.1-CALL-MODE-AUTO-OFF-FIX-01: 안경 직접 녹음 경로는 폰 마이크 루프가 없어 0.5초마다 AudioManager.mode 를 폴링한다 */
    private val callModeWatchRunnable = object : Runnable {
        override fun run() {
            try { pollCallModeOnGlassesPath() } catch (_: Exception) {}
            if (sessionActive && prefs.micPath.usesGlassesMic) main.postDelayed(this, CALL_MODE_POLL_MS)
        }
    }
    // v1.7.2-TIMERS-SCOPED-OPT-01: 통화 폴링을 안경 마이크 경로·1초 주기로 축소
    private const val CALL_MODE_POLL_MS = 1000L

    // ── v1.7.2-MIC-LEVEL-METER-AND-SOURCE-P0-01: 실시간 마이크 입력 음량(RMS)·문턱·수집 상태 ──
    @Volatile var micRms: Double = 0.0
        private set
    @Volatile var micThreshold: Double = 0.0
        private set
    @Volatile var micCaptureState: String = "대기"
        private set
    @Volatile var micSourceLabel: String = ""
        private set
    // v1.7.3-VAD-NOISEFLOOR-SPIKE-TABLET-FIX-01: 음량 막대 옆 디버깅용 소음 바닥/상한 상태
    @Volatile var micNoiseFloor: Double = 0.0
        private set
    @Volatile var micNoiseMax: Double = 0.0
        private set
    @Volatile var micThresholdCapped: Boolean = false
        private set
    @Volatile private var lastMicMeterNotifyAt: Long = 0L

    internal fun updateMicMeter(
        rms: Double,
        threshold: Double,
        state: String,
        source: String,
        noiseFloor: Double = 0.0,
        maxNoiseFloor: Double = 0.0,
        thresholdCapped: Boolean = false
    ) {
        micRms = rms
        micThreshold = threshold
        micCaptureState = state
        micSourceLabel = source
        micNoiseFloor = noiseFloor
        micNoiseMax = maxNoiseFloor
        micThresholdCapped = thresholdCapped
        val now = System.currentTimeMillis()
        if (now - lastMicMeterNotifyAt >= 150L) {
            lastMicMeterNotifyAt = now
            notifyListenersMain()
        }
    }

    /** 폰 메인 화면 음량 막대 한 줄 — 예: `🎚 입력 ▮▮▮▯▯▯▯▯▯▯ 420 / 문턱 250 · 소음 120/220 · 듣는 중 · 음성인식` */
    fun micMeterLine(): String {
        if (!sessionActive) return "🎚 마이크 입력 대기 — 통역을 시작하면 음량·문턱이 보여요"
        return MicMeterPolicy.line(
            micRms,
            if (micThreshold > 0.0) micThreshold else 250.0,
            micCaptureState,
            micSourceLabel.ifBlank { "폰" },
            if (micNoiseMax > 0.0) micNoiseFloor else null,
            if (micNoiseMax > 0.0) micNoiseMax else MicMeterPolicy.NOISE_CEILING,
            micThresholdCapped
        )
    }

    /** v1.7.2: 현재 듣는 대상 언어 — 언어별 VAD/청커 파라미터(독일어·일본어 종료 무음 1.1초)에 쓴다 */
    fun currentListenLang(): String = activeTargetLang()

    /** v1.7.2-OFFLINE-PACK-LABEL-AUTOLANG-01: 설정의 오프라인 팩 라벨·보유 판정도 자동 감지어 기준으로 통일 */
    fun effectiveOfflineLang(): String = activeTargetLang()
    /** v1.7.1-FGS-LIFECYCLE-FIX-01: 같은 세션에서 마이크 경로를 바꾸려 서비스를 재시작하는 중 — onDestroy 동기화를 건너뛴다 */
    @Volatile private var serviceRestartExpected = false
    /** v1.7.4-RESTART-RACE-MIC-FIX-01: 지금 살아 있는 최신 TranslatorService 토큰 — 늦게 온 구 서비스 onDestroy 는 이 값과 다르면 무시 */
    @Volatile private var activeServiceToken: Long = 0L
    internal fun onServiceCreated(serviceToken: Long) {
        activeServiceToken = serviceToken
    }
    internal fun beginServiceRestart() {
        serviceRestartExpected = true
        main.postDelayed({ serviceRestartExpected = false }, 1_500L)
    }

    /** v1.3 ⑥ 자주 쓰는 문장(즐겨찾기) — 로컬 저장 */
    @Volatile var favorites: List<FavoritePhrase> = emptyList()
        private set

    /** v1.3 ⑦ 세션 대화 요약 카드 (옵트인 기록이 있을 때만) */
    @Volatile var sessionSummary: SessionSummary? = null
        private set
    @Volatile var summaryBusy: Boolean = false
        private set

    /** 펌업 전송 후 안경 `apk_result` 성공 확인 때까지 버전 코드를 보류한다(v1.1) */
    @Volatile var pendingPushedGlassesVersionCode: Int = 0
        internal set

    // ── v1.4 상태 ─────────────────────────────────────────────────

    /** v1.4 #14: 못 알아들었을 때 1탭 복구 문장 4종 */
    @Volatile var rescuePhrases: List<RescuePhrase> = emptyList()
        private set
    @Volatile var rescueVisible: Boolean = false
        private set
    @Volatile var rescueBusy: Boolean = false
        private set
    @Volatile var rescueLang: String = ""
        private set

    /** v1.4 #15: 내가 답한 뒤 되묻기 질문 2개(내 말 결과 카드) */
    @Volatile var followUps: List<ReplyOption> = emptyList()
        private set

    /** v1.4 #16: 최근 요점 — 저장 안 함(세션 종료 시 사라짐) */
    @Volatile var quickGist: QuickGist? = null
        private set
    @Volatile var gistBusy: Boolean = false
        private set

    /** v1.4 #17: 준비 메모(세션 메모리 · 세션 종료 시 초기화. 저장 누른 것만 기기에 남음) */
    @Volatile var prepNote: String = ""
        private set

    /** v1.4 #21: 무음 자동 일시정지(대기) 중 */
    @Volatile var idlePaused: Boolean = false
        private set
    private var lastActivityAtMs: Long = 0L

    /** v1.4 #22: 20분 휴식 배지 1회 — sendStatus 할 때만 rest=true */
    @Volatile private var restBadgeFlip: Boolean = false
    private var restGen: Int = 0
    private var restTask: Runnable? = null

    /** v1.4 #20: 상대 안내 카드 1회 표시 대기 — UI 가 보여 주고 [dismissPartnerNotice] */
    @Volatile var partnerNoticePending: Boolean = false
        private set

    /** v1.4 #18: 자동 감지 모드에서 마지막으로 감지한 지원 언어 */
    @Volatile var autoDetectedLang: String = ""
        private set

    /** v1.4 #4: 폰 대화 기록 말풍선 — 메모리 전용 · 최대 20턴(세션 종료 시 삭제) */
    data class TurnBubble(val speaker: String, val text: String, val translated: String, val atMs: Long)
    @Volatile var historyBubbles: List<TurnBubble> = emptyList()
        private set
    private const val MAX_BUBBLES = 20

    // ── v1.5 상태 ─────────────────────────────────────────────────

    /** v1.5-OFFLINE-CARDS-01: 오프라인 필수 문장 팩(언어별 캐시 · API 0회 재생) */
    @Volatile var offlinePackPhrases: List<OfflinePhrase> = emptyList()
        private set
    @Volatile var offlinePackVisible: Boolean = false
        private set
    @Volatile var offlinePackBusy: Boolean = false
        private set
    @Volatile var offlinePackLang: String = ""
        private set

    /** v1.5-DATA-SAVER-01: 이번 발화 전송량 표시 */
    @Volatile var dataSaverNote: String = ""
        private set

    /** v1.5-LOG-TIME-01: 세션 시작 epoch ms — 기록 타임코드를 상대시간으로 저장 */
    @Volatile var sessionLogOriginMs: Long = 0L
        private set

    /** v1.5-HISTORY-ARCHIVE-01: 기록함 건수(설정 표시용) */
    @Volatile var archiveCount: Int = 0
        private set

    /** v1.5-CALL-MODE-01: 통화 중 전화 통역 모드가 실제로 쓰였는지 — 통화 끝나면 자동 OFF */
    private var callModeSawCall: Boolean = false

    private var retainedStrip: KeyStrip = KeyStrip()
    private var pendingPages: List<SubtitleMessage> = emptyList()
    private var pageIndex: Int = 0
    private var lastSpeechAtMs: Long = 0L
    private var lastRequestAtMs: Long = 0L
    private var pendingUtteranceMs: Long = 0L
    private var displayDoneKeepOther: Boolean = false
    private var lastMicRequestSentAt: Long = 0L

    // 안경 직접 녹음 버퍼(VAD) — v1.7.4: SNR 2프레임 게이트 · minSpeech 150ms
    // v1.8 S2-T01: 듣기 범위·대상 언어 설정을 그대로 따른다(rebuildGlassesPolicy 가 설정 변경 시 다시 만든다)
    private var glassesVad = AdaptiveVadDetector(minSpeechMs = 150, snrGateFrames = NoisyEnvPolicy.SNR_GATE_FRAMES)
    // v1.7 ②: 안경 직접 녹음에도 같은 호흡 틈 중간 분할 적용 — v1.8 #4: 짧은 슬라이딩 구간(1.5초)
    private var glassesChunker = com.balni.translator.shared.audio.UtteranceChunker()
    private var glassesPolicyKey: String = ""

    /** v1.8 S2-T01/T02: 안경 직접 녹음 VAD·청커를 현재 듣기 범위·대상 언어 설정에 맞게 다시 만든다 */
    private fun rebuildGlassesPolicy() {
        val lang = currentListenLang()
        val rangeKey = prefs.listeningRange
        val key = rangeKey + "|" + lang
        if (key == glassesPolicyKey) return
        glassesPolicyKey = key
        val p = ListenRangePolicy.vadParams(rangeKey, lang)
        glassesVad = AdaptiveVadDetector(
            baseThresholdRms = p.baseThresholdRms,
            noiseMultiplier = p.noiseMultiplier,
            endSilenceMs = p.endSilenceMs,
            minSpeechMs = 150,
            maxUtteranceMs = com.balni.translator.shared.audio.DataSaverPolicy.maxUtteranceMs(prefs.dataSaverOn, p.maxUtteranceMs),
            snrGateFrames = NoisyEnvPolicy.SNR_GATE_FRAMES
        )
        val spec = ListenRangePolicy.chunkSpec(lang)
        glassesChunker = com.balni.translator.shared.audio.UtteranceChunker(
            minChunkMs = spec.minChunkMs,
            dipFramesMs = spec.dipFramesMs,
            dipRatio = spec.dipRatio,
            maxChunkMs = spec.maxChunkMs
        )
    }
    private var glassesBuffer: ByteArrayOutputStream? = null
    // v1.7.4: 안경 직접 녹음에도 소프트 게인·실제 300ms 프리롤·꼬리 침묵/평탄 소음 차단 적용
    private val glassesPreroll = PrerollBuffer(300)
    private var glassesRawNoise: Double = SoftGainPolicy.INITIAL_RAW_NOISE
    private var glassesVoicedMs: Int = 0
    private val glassesSegmentRms = ArrayList<Double>()
    private var glassesFlatNoise: Boolean = false
    private var glassesTurn: String = "other"
    private var glassesSeqActive: Boolean = false
    private var expectedGlassesSeq: Int = 0
    // v1.7.2-GLASSES-SEQ-RESYNC-P0-01: 갭(누락) 감지 즉시 재동기화하는 seq 추적기
    private val glassesSeq = GlassesSeqTracker()
    // v1.7.1-CHUNK-DROP-FIX-01: 분할한 같은 발화의 뒷조각을 이어 듣는 중인가 · 조각 번호
    private var glassesContinuing: Boolean = false
    private var glassesPartIndex: Int = 0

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
        lateinit var task: Runnable
        task = Runnable {
            if (gen != displayDoneGen) return@Runnable
            // v1.7.4-TTS-LOCKED-TIMER-STUCK-01: TTS(LOCKED) 중 만료되면 소모하지 말고 재예약 — 끝나면 이어서 발동
            when (TtsTimerPolicy.onDisplayDone(turnMachine.state)) {
                TtsTimerPolicy.Action.RESCHEDULE -> { main.postDelayed(task, TtsTimerPolicy.LOCKED_RETRY_MS); return@Runnable }
                TtsTimerPolicy.Action.DROP -> return@Runnable
                TtsTimerPolicy.Action.FIRE -> {}
            }
            if (turnMachine.state == TurnState.SHOW_OTHER || turnMachine.state == TurnState.REPLY_WAIT) {
                clearPendingRepliesOnGlasses()
                // v1.7.2-AMBIENT-KEEP-LISTEN-OTHER-P0-01: `주변 전체`(WIDE) 모드는 표시가 끝나도 내 차례로 넘기지 않고 상대 듣기 유지
                if (AmbientTurnPolicy.keepListeningOther(prefs.listeningRange)) {
                    turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)
                } else if (displayDoneKeepOther || prefs.autoContinue3s) {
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
                // v1.7.2-AMBIENT-KEEP-LISTEN-OTHER-P0-01: WIDE 모드는 3초가 지나도 내 차례로 바꾸지 않는다
                if (AmbientTurnPolicy.autoContinueToMe(prefs.listeningRange)) {
                    turnMachine.handle(TurnEvent.AUTO_CONTINUE_TIMEOUT)
                }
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

    private fun cancelReplyTimeout() {
        replyTimeoutGen++
        replyTimeoutTask?.let { main.removeCallbacks(it) }
        replyTimeoutTask = null
        cancelReplyCountdown()
    }

    /** v1.6: 10→0 카운트 틱 중지 */
    private fun cancelReplyCountdown() {
        replyCountdownTask?.let { main.removeCallbacks(it) }
        replyCountdownTask = null
        replyDeadlineMs = 0L
        replyCountdownSec = 0
    }

    /** v1.6: 답장 대기 남은 시간 표시 — 0.25초마다 남은 초를 갱신해 상태(count)로 보낸다 */
    private fun startReplyCountdown() {
        replyCountdownTask?.let { main.removeCallbacks(it) }
        val gen = replyTimeoutGen
        val task = object : Runnable {
            override fun run() {
                if (gen != replyTimeoutGen) return
                val remain = replyDeadlineMs - System.currentTimeMillis()
                val sec = if (remain <= 0L) 0 else ((remain + 999L) / 1000L).toInt().coerceIn(0, 10)
                if (sec != replyCountdownSec) {
                    replyCountdownSec = sec
                    sendStatus()
                    notifyListeners()
                }
                if (sec > 0) main.postDelayed(this, 250L)
            }
        }
        replyCountdownTask = task
        main.postDelayed(task, 50L)
    }

    /** v1.6: 답장 TTS 대기·자동 화자 전환 예약 취소 */
    private fun cancelReplyHandoff() {
        replyHandoffGen++
        replyHandoffTask?.let { main.removeCallbacks(it) }
        replyHandoffTask = null
        replyHandoffPending = false
    }

    /** v1.6-AUTO-TURN-HANDOFF-10S-01: 예약 시각에 상대방 차례로 자동 전환 — 에코 가드 뒤에만 호출된다 */
    private fun scheduleReplyHandoff(delayMs: Long, noticeAfter: String = "") {
        replyHandoffTask?.let { main.removeCallbacks(it) }
        val gen = ++replyHandoffGen
        val task = Runnable {
            if (gen != replyHandoffGen) return@Runnable
            if (!sessionActive) return@Runnable
            replyHandoffPending = false
            replyHandoffTask = null
            clearPendingRepliesOnGlasses()
            cancelReplyTimeout()
            echoGuard.releaseReadingLock(System.currentTimeMillis())
            turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)
            notice = noticeAfter.ifBlank { "상대 차례로 넘어갔어요 — 상대 말을 들려주세요" }
            updateGlassesMicRequest()
            sendStatus()
            notifyListeners()
        }
        replyHandoffTask = task
        main.postDelayed(task, delayMs)
    }

    /** v1.6: TTS 가 응답 없이 끝나지 않는 경우를 대비한 안전 상한 */
    private fun scheduleHandoffWatchdog(text: String) {
        replyHandoffTask?.let { main.removeCallbacks(it) }
        val gen = ++replyHandoffGen
        val ms = (text.length * 220L + 4_000L).coerceIn(5_000L, 22_000L)
        val task = Runnable {
            if (gen == replyHandoffGen && replyHandoffPending) scheduleReplyHandoff(0L)
        }
        replyHandoffTask = task
        main.postDelayed(task, ms)
    }

    /** v1.6: 답장 TTS 재생이 끝났을 때 TranslatorService.endTtsGate 에서 호출 */
    fun onTtsFinishedForHandoff() {
        if (!replyHandoffPending) return
        scheduleReplyHandoff(REPLY_HANDOFF_ECHO_GUARD_MS)
    }

    /** v1.6: 답장 대기 중 안경테 원터치·수동 전환 — 지금 바로 상대방 차례로 */
    fun swapToOtherNow() {
        if (!sessionActive) return
        cancelAutoContinue()
        cancelReplyHandoff()
        clearPendingRepliesOnGlasses()
        cancelReplyTimeout()
        cancelLockTimeout()
        cancelDisplayDone()
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)
        notice = "상대 차례로 전환 — 상대 말을 들려주세요"
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    /** v1.3: 답장 대기([REPLY_WAIT]) 무음 타임아웃 — 답장 블록을 정리하고 안전하게 내 차례로 복귀
     *  v1.6: 최대 10초(REPLY_WAIT_MS) · 남은 시간(10→0)을 상태 count 로 알린다 */
    private fun scheduleReplyTimeout(delayMs: Long) {
        cancelReplyTimeout()
        val gen = replyTimeoutGen
        val now = System.currentTimeMillis()
        replyDeadlineMs = now + delayMs
        lateinit var task: Runnable
        task = Runnable {
            if (gen != replyTimeoutGen) return@Runnable
            if (!sessionActive) return@Runnable
            // v1.7.4-TTS-LOCKED-TIMER-STUCK-01: TTS(LOCKED) 중 만료되면 소모하지 말고 재예약(남은 초도 함께 연장)
            when (TtsTimerPolicy.onReplyTimeout(turnMachine.state, pendingReplies != null)) {
                TtsTimerPolicy.Action.RESCHEDULE -> {
                    replyDeadlineMs += TtsTimerPolicy.LOCKED_RETRY_MS
                    main.postDelayed(task, TtsTimerPolicy.LOCKED_RETRY_MS)
                    return@Runnable
                }
                TtsTimerPolicy.Action.DROP -> return@Runnable
                TtsTimerPolicy.Action.FIRE -> {}
            }
            if (turnMachine.state == TurnState.REPLY_WAIT && pendingReplies != null) {
                clearPendingRepliesOnGlasses()
                // v1.7.2-AMBIENT-KEEP-LISTEN-OTHER-P0-01: WIDE 모드는 10초 답장 대기가 지나도 상대 듣기 유지
                if (AmbientTurnPolicy.keepListeningOther(prefs.listeningRange)) {
                    turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)
                    notice = "주변 전체 모드 — 상대 말을 계속 듣습니다 (내 말은 1탭)"
                } else {
                    turnMachine.handle(TurnEvent.DISPLAY_DONE)
                    notice = ""
                }
                updateGlassesMicRequest()
                sendStatus()
                notifyListeners()
            }
        }
        replyTimeoutTask = task
        main.postDelayed(task, delayMs)
        startReplyCountdown()
    }

    /** v1.6: 음성 재시도 때도 '상대 말 끝난 뒤 최대 10초'를 넘기지 않도록 남은 시간만 다시 기다린다 */
    private fun rescheduleReplyRemaining() {
        val remain = (replyDeadlineMs - System.currentTimeMillis()).coerceIn(3_000L, REPLY_WAIT_MS)
        scheduleReplyTimeout(remain)
    }

    private val silenceCheckRunnable = object : Runnable {
        override fun run() {
            if (!sessionActive) return
            if (lastSpeechAtMs > 0L && SilenceClearPolicy.shouldClear(lastSpeechAtMs, System.currentTimeMillis(), pendingRequest)) {
                main.post {
                    lastSubtitle = null
                    clearPendingRepliesOnGlasses()
                    glassesLink?.broadcast(TranslatorCodec.encodeClear())
                    // 한 번 지우면 다시 5초마다 clear 를 반복하지 않는다
                    lastSpeechAtMs = 0L
                    notifyListeners()
                }
            }
            if (sessionActive) main.postDelayed(this, 5_000L)
        }
    }

    /** v1.4 #21: 5초마다 무음 시간 점검 — 대기 조건이면 일시정지 */
    private val idleCheckRunnable = object : Runnable {
        override fun run() {
            if (!sessionActive) return
            try { checkIdlePause() } catch (_: Exception) {}
            try { checkCallModeAutoOff() } catch (_: Exception) {}
            if (sessionActive) main.postDelayed(this, 5_000L)
        }
    }

    /** v1.7.2-TIMERS-SCOPED-OPT-01: 세션 중에만 5초 타이머 2개 기동(상시 폴링 제거) */
    private fun startSessionTimers() {
        main.removeCallbacks(silenceCheckRunnable)
        main.removeCallbacks(idleCheckRunnable)
        main.postDelayed(silenceCheckRunnable, 5_000L)
        main.postDelayed(idleCheckRunnable, 5_000L)
    }

    private fun stopSessionTimers() {
        main.removeCallbacks(silenceCheckRunnable)
        main.removeCallbacks(idleCheckRunnable)
    }

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext ?: context
            prefs = Prefs(appContext)
            usageTracker.restore(prefs.loadUsage())
            repository = TranslatorRepository(appContext, prefs, usageTracker, idempotency)
            favorites = FavoritePhraseStore.decode(prefs.favoritePhrasesJson)
            sessionSummary = SessionSummarizer.decode(prefs.sessionSummaryJson)
            prepNote = if (prefs.prepNotePersist) prefs.prepNote else ""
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
            // v1.5: 보존 기간이 지난 기록함 파일 자동 정리 + 건수 갱신
            try { archiveCleanupExpired() } catch (_: Exception) {}
            // v1.7.2-TIMERS-SCOPED-OPT-01: 상시 5초 타이머는 init 이 아니라 세션 시작 때 돌린다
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
                        // v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01: 재연결 직후 마지막 자막을 다시 보낸다(대기 화면 고착 방지)
                        if (linkConnected() && sessionActive) glassesLink?.resendLastSubtitle()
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
        // v1.7.1-SESSION-GEN-GUARD-01: 새 세션 세대 — 이전 세대의 늦은 응답을 버린다
        sessionGeneration.bump()
        sessionActive = true
        pendingRequest = false
        notice = ""
        lastError = ""
        pendingReplies = null
        replyStage = ReplyVoiceStage.NONE
        directReplyMode = false
        utteranceQueue.clear()
        utterancePartIndex = 0
        glassesContinuing = false
        glassesPartIndex = 0
        streamingPreview = ""
        cancelReplyTimeout()
        cancelReplyHandoff()
        cancelReplyCountdown()
        glassesSeqActive = false
        expectedGlassesSeq = 0
        glassesSeq.reset()
        glassesRawNoise = SoftGainPolicy.INITIAL_RAW_NOISE
        micRms = 0.0
        micThreshold = 0.0
        micCaptureState = "대기"
        micSourceLabel = ""
        micNoiseFloor = 0.0
        micNoiseMax = 0.0
        micThresholdCapped = false
        // v1.7.3: 연속 발화 조각 상태·보류한 답변힌트 초기화
        pendingPartIntermediate = false
        otherMicSpeaking = false
        deferredReplyMessage = null
        pendingLongWarn = false
        turnOverrideAtMs = 0L
        cancelDeferredReplyFlush()
        ttsHoldQueue.clear()
        ttsReadCursor = 0
        glassesArmedWhileTranslating = false
        glassesPolicyKey = ""
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        // v1.4: 세션 시작 시 초기화
        rescueVisible = false
        quickGist = null
        followUps = emptyList()
        // v1.8.8 `v1.8.8-KEEP-AUTODETECT-ACROSS-RESTART-01`: 자동 감지 모드에서는 정지→재시작(startSession)해도 방금 감지한 언어(예 es)를 유지한다.
        //  지우면 내 말이 기본값(ja)으로 되돌아간다 — 리셋은 사용자가 대상 언어를 직접 바꾸거나(onTargetLangChanged) 자동 감지 모드를 끌 때만.
        autoDetectedLang = AutoDetectRestartV188.carried(prefs.autoLangMode, autoDetectedLang)
        liveLangRefineLen = 0
        liveLangRefineAtMs = 0L
        historyBubbles = emptyList()
        idlePaused = false
        lastActivityAtMs = System.currentTimeMillis()
        prepNote = if (prefs.prepNotePersist) prefs.prepNote else ""
        partnerNoticePending = prefs.partnerNoticeOn
        // v1.5: 기록 타임코드 기준 시각 · 오프라인 팩 · 전화 통역 모드(명시적으로 켯 세션만) · 기록함 정리
        sessionLogOriginMs = lastActivityAtMs
        offlinePackVisible = false
        offlinePackPhrases = emptyList()
        offlinePackLang = ""
        dataSaverNote = ""
        callModeSawCall = false
        echoGuard.setCallTranslationMode(prefs.callTranslationMode, lastActivityAtMs)
        try { archiveCleanupExpired() } catch (_: Exception) {}
        scheduleRestTimer()
        startSessionTimers()
        // v1.7.1: 통화 감지(안경 경로면 AudioManager.mode 폴링, 폰 경로면 no-op) 타이머 시작
        main.removeCallbacks(callModeWatchRunnable)
        if (prefs.micPath.usesGlassesMic) main.postDelayed(callModeWatchRunnable, CALL_MODE_POLL_MS)
        turnMachine.handle(TurnEvent.START)
        TranslatorService.startSession(appContext)
        // v1.8-GEMINI-LIVE-TRANSLATE-WS-01: 실시간 동시통역(Gemini Live) 기본 ON — 꺼져 있으면 기존 방식(방법 A 스트리밍)
        if (prefs.liveTranslateOn) startLiveTranslator() else stopLiveTranslator()
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    /** 세션 종료 + 프라이버시 초기화 — 문맥·최근 번역·스트립·멱등 캐시·세션 JSON 을 모두 지운다(v1.1) */
    fun stopSession() {
        // v1.7.1-SESSION-GEN-GUARD-01: 세대를 올려 — 세션 종료 뒤 도착하는 응답(HTTP 포함)을 모두 버린다
        sessionGeneration.bump()
        // v1.7.4-RESTART-RACE-MIC-FIX-01: 이전 서비스 토큰을 무효화 — 정지 직후 재시작 사이에 늦게 온 옛 onDestroy 가 새 세션을 끝내지 않게
        activeServiceToken = 0L
        sessionActive = false
        pendingRequest = false
        utteranceQueue.clear()
        utterancePartIndex = 0
        glassesContinuing = false
        glassesPartIndex = 0
        streamingPreview = ""
        main.removeCallbacks(callModeWatchRunnable)
        stopSessionTimers()
        // v1.8: 세션 종료 — Live 연결·재생기 정리
        stopLiveTranslator()
        // v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 정지 즉시 대기 TTS 큐·지연 핸들러·오디오 버퍼를 비운다
        TranslatorService.flushTts(appContext)
        cancelLockTimeout()
        cancelDisplayDone()
        cancelAutoContinue()
        cancelRestTimer()
        cancelReplyHandoff()
        cancelReplyCountdown()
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
        glassesSeq.reset()
        glassesPreroll.clear(); glassesVoicedMs = 0; glassesSegmentRms.clear(); glassesFlatNoise = false
        // v1.4 #17: 준비 메모는 세션 종료 시 초기화(명시적으로 저장한 것만 기기에 남는다)
        prepNote = ""
        rescueVisible = false
        rescuePhrases = emptyList()
        rescueLang = ""
        idlePaused = false
        partnerNoticePending = false
        // v1.5: 세션 종료 시 전화 통역 모드·오프라인 팩 표시도 함께 끔(다음 통화는 다시 명시적으로)
        echoGuard.setCallTranslationMode(false, System.currentTimeMillis())
        prefs.callTranslationMode = false
        callModeSawCall = false
        offlinePackVisible = false
        offlinePackPhrases = emptyList()
        offlinePackLang = ""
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
        deferredReplyMessage = null
        cancelDeferredReplyFlush()
        ttsHoldQueue.clear()
        ttsReadCursor = 0
        pendingPartIntermediate = false
        replyStage = ReplyVoiceStage.NONE
        directReplyMode = false
        cancelReplyTimeout()
        cancelReplyHandoff()
        lastResult = null
        lastResultAt = 0L
        retainedStrip = KeyStrip()
        stripText = ""
        idempotency.clear()
        quickGist = null
        followUps = emptyList()
        historyBubbles = emptyList()
        prefs.clearRecentTranslations()
        glassesLink?.replayJson = null
    }

    /** 언어를 바꿨을 때 문맥·스트립·페이지·답장 제안·이전 결과와 replayJson 을 정리한다(v1.1 / v1.2 P1-09·P2-09) */
    fun onTargetLangChanged() {
        // v1.7.2-DETECTED-LOCALE-KEEP-01: 대상 언어(국가)를 바꾸면 자동 감지어도 초기화한다
        autoDetectedLang = ""
        synchronized(recentTurns) { recentTurns.clear() }
        pendingPages = emptyList()
        pageIndex = 0
        retainedStrip = KeyStrip()
        stripText = ""
        pendingReplies = null
        deferredReplyMessage = null
        lastSubtitle = null
        lastResult = null
        lastResultAt = 0L
        prefs.clearRecentTranslations()
        glassesLink?.replayJson = null
        clearPendingRepliesOnGlasses()
        glassesLink?.broadcast(TranslatorCodec.encodeClear())
        // v1.8 S2-T02: 세션 중 대상 언어·범위 변경을 마이크 루프 VAD·청커에 즉시 반영(안경 경로는 정책 키를 비워 재생성)
        glassesPolicyKey = ""
        onMicPolicyChanged()
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    /** v1.8 S2-T02: 듣기 범위·대상 언어가 바뀌면 진행 중 VAD·청커를 새 설정으로 다시 만든다 */
    fun onMicPolicyChanged() {
        glassesPolicyKey = ""
        try {
            TranslatorService.instance?.restartPhoneMicForPolicy()
        } catch (_: Exception) {}
    }

    /** 설정 화면에서 듣기 범위를 바꿀 때 — 세션 중이면 마이크 루프 VAD·청커를 바로 새 설정으로 */
    fun onListeningRangeChanged() {
        onMicPolicyChanged()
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
            sessionGeneration.bump()
            sessionActive = false
            pendingRequest = false
            main.removeCallbacks(callModeWatchRunnable)
            stopSessionTimers()
            cancelLockTimeout()
            cancelDisplayDone()
            TranslatorService.stopSession(appContext)
            TranslatorService.flushTts(appContext)
            turnMachine.handle(TurnEvent.STOP)
            lastSubtitle = null
            pendingPages = emptyList()
            pendingReplies = null
            deferredReplyMessage = null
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

    /**
     * v1.7.1-FGS-LIFECYCLE-FIX-01: 전경 서비스 기동 실패(ForegroundServiceStartNotAllowed 등) —
     *  startSession 이 이미 켜 둥 세션 상태를 룰백하고 안내한다(배경 안경 1탭 뒤 세션이 고착되지 않게).
     */
    internal fun onServiceStartFailed(reason: String) {
        if (sessionActive || pendingRequest) {
            sessionGeneration.bump()
            sessionActive = false
            pendingRequest = false
            utteranceQueue.clear()
            streamingPreview = ""
            cancelLockTimeout(); cancelDisplayDone(); cancelAutoContinue(); cancelReplyHandoff(); cancelReplyCountdown(); cancelRestTimer()
            TranslatorService.flushTts(appContext)
            main.removeCallbacks(callModeWatchRunnable)
            stopSessionTimers()
            turnMachine.handle(TurnEvent.STOP)
            echoGuard.releaseReadingLock(System.currentTimeMillis())
            glassesMicRequested = false
            lastSubtitle = null
            pendingPages = emptyList()
            pendingReplies = null
            replyStage = ReplyVoiceStage.NONE
            directReplyMode = false
            // v1.7.2-ABNORMAL-STOP-WIPE-01: 비정상 종료 뒤 최근 번역 잔류 방지
            wipeRecentData()
        }
        lastError = reason
        notice = reason
        updateGlassesMicRequest()
        glassesLink?.broadcast(TranslatorCodec.encodeClear())
        sendStatus()
        notifyListeners()
    }

    /**
     * v1.7.1-FGS-LIFECYCLE-FIX-01: 서비스가 예기치 않게 끝났을 때(onTimeout/onDestroy) 런타임 상태를 맞춘다.
     *  정상 stopSession 뒤에는 이미 sessionActive=false 라 아무 일도 하지 않는다.
     */
    internal fun onServiceStopped() {
        onServiceStopped(0L)
    }

    /**
     * v1.7.4-RESTART-RACE-MIC-FIX-01: 서비스 토큰이 최신([activeServiceToken])과 일치할 때만 세션을 종료한다.
     *  `정지 → 100ms 내 재시작` 때 이전 서비스 인스턴스의 늦은 onDestroy 가 새 세션을 꺼 버리던 레이스를 막는다.
     *  토큰 0 은 검사 생략(레거시·테스트용).
     */
    internal fun onServiceStopped(serviceToken: Long): Boolean {
        if (serviceToken != 0L && ServiceTokenPolicy.isStale(serviceToken, activeServiceToken)) {
            Log.i(TAG, "늦게 온 서비스 종료 통지 무시(token=$serviceToken, active=$activeServiceToken)")
            return false
        }
        if (!sessionActive && !pendingRequest) {
            glassesMicRequested = false
            serviceRestartExpected = false
            return true
        }
        if (serviceRestartExpected) {
            // 마이크 경로 변경용 재시작 — 세션은 유지하고 서비스만 다시 촐는다
            serviceRestartExpected = false
            glassesMicRequested = false
            return true
        }
        sessionGeneration.bump()
        sessionActive = false
        pendingRequest = false
        utteranceQueue.clear()
        streamingPreview = ""
        TranslatorService.flushTts(appContext)
        cancelLockTimeout(); cancelDisplayDone(); cancelAutoContinue(); cancelReplyHandoff(); cancelReplyCountdown(); cancelRestTimer()
        main.removeCallbacks(callModeWatchRunnable)
        stopSessionTimers()
        turnMachine.handle(TurnEvent.STOP)
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        glassesMicRequested = false
        pendingReplies = null
        replyStage = ReplyVoiceStage.NONE
        directReplyMode = false
        // v1.7.2-ABNORMAL-STOP-WIPE-01: 비정상 종료 뒤 최근 번역 잔류 방지
        wipeRecentData()
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
        return true
    }

    /** 폰 버튼 — 나 말하기. v1.3: 답장 표시 중이면 답장을 지우지 않고 `[직접 말하기]` 답변을 받는다 */
    fun chooseMe() {
        if (!sessionActive) startSession()
        if (idlePaused) resumeFromIdle()
        touchActivity()
        // v1.7.3: 내가 직접 말하거나 차례를 바꾸면 보류해 둔 답변힌트 후보는 버린다
        deferredReplyMessage = null
        cancelLockTimeout()
        cancelAutoContinue()
        cancelReplyTimeout()
        if (pendingReplies != null && (turnMachine.state == TurnState.REPLY_WAIT || turnMachine.state == TurnState.LISTEN_ME)) {
            // 답장 블록을 남겨 두고 세 번째 `[직접 말하기]` 칸으로 답한 뒤 완료한다
            directReplyMode = true
            replyStage = ReplyVoiceStage.CHOOSING
        } else {
            clearPendingRepliesOnGlasses()
        }
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.TAP_ME)
        // v1.8 #13 v1.7.4-INTERRUPT-TURN-OVERRIDE-01: 내가 말하기로 바꾼 직후 남은 상대 발화가 턴을 되돌리지 않게
        turnOverrideAtMs = System.currentTimeMillis()
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
    }

    /** 폰 버튼/안경 길게 누르기 — 상대 말하기 */
    fun chooseOther() {
        if (!sessionActive) startSession()
        if (idlePaused) resumeFromIdle()
        touchActivity()
        deferredReplyMessage = null
        cancelLockTimeout()
        cancelAutoContinue()
        clearPendingRepliesOnGlasses()
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)
        turnOverrideAtMs = System.currentTimeMillis()
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
    }

    fun toggleTurn() {
        if (!sessionActive) startSession()
        if (idlePaused) resumeFromIdle()
        touchActivity()
        deferredReplyMessage = null
        cancelLockTimeout()
        cancelAutoContinue()
        clearPendingRepliesOnGlasses()
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.TOGGLE_TURN)
        turnOverrideAtMs = System.currentTimeMillis()
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
    }

    // ── 발화 처리 ─────────────────────────────────────────────────────

    /** 폰 마이크/HFP 또는 안경 직접 녹음에서 한 발화(16kHz 모노 PCM)가 완성됐을 때
     *  v1.7-FAST-SPEECH-STREAM-CHUNK-01: 처리 중이면 다음 발화를 큐에 쌓아 놓고(③), 끝나면 바로 이어서 번역한다
     *  v1.7.1-UTTERANCE-QUEUE-FIX-01: 마이크 루프가 번역 중에도 다음 발화를 실제로 큐잉한다(partIndex 0 = 새 발화) */
    fun onUtterance(turn: String, pcm: ByteArray, sampleRate: Int = 16000, partIndex: Int = 0, finalPart: Boolean = true) {
        if (!sessionActive) return
        // v1.8: Live 동시통역 모드에서는 서버가 자막·음성을 다 처리한다 — 로컬 발화 번역은 거친다
        if (liveActive) return
        // v1.6: 음성제보 녹음 중에는 통역 발화를 처리하지 않는다(마이크 충돌 방지)
        if (feedbackMicActive) return
        if (pcm.size < PcmAudio.BYTES_PER_MS * 250) return // 0.25초 미만은 버림
        if (pendingRequest) {
            // ③ 번역 요청 처리·안경 표시 중에도 다음 발화를 놓치지 않는다 — 큐에 넣고 순서대로 처리
            utteranceQueue.enqueue(QueuedUtterance(turn, pcm, sampleRate, partIndex, finalPart))
            notice = "앞 발화를 번역하는 중 — 다음 말도 받아 뒀어요"
            notifyListeners()
            return
        }
        startUtterance(turn, pcm, sampleRate, partIndex, finalPart)
    }

    /** v1.7 ②: 긴 연속 발화를 호흡 틈에서 잘라 앞부분부터 보낸 chunk — 같은 발화의 문맥으로 이어진다
     *  v1.7.1-CHUNK-DROP-FIX-01: 마이크 루프가 같은 발화 안의 조각 번호(partIndex 0,1,2…)를 직접 넘긴다
     *  v1.7.3-CONTINUOUS-TRANSLATE-DEFER-REPLY-01: 분할 중간 조각(finalPart=false)임을 전달 — 이 결과로는 답변힌트를 띄우지 않는다 */
    fun onUtteranceChunk(turn: String, pcm: ByteArray, sampleRate: Int = 16000, partIndex: Int = -1) {
        if (!sessionActive || feedbackMicActive || liveActive) return
        if (pcm.size < PcmAudio.BYTES_PER_MS * 250) return
        val part = if (partIndex >= 0) partIndex else ++utterancePartIndex
        onUtterance(turn, pcm, sampleRate, part, finalPart = false)
    }

    /** v1.7.3-VAD-NOISEFLOOR-SPIKE-TABLET-FIX-01: 폰 마이크 VAD 가 상대 발화를 계속 듣고 있는지 서비스가 보고 */
    internal fun onMicSpeechActivity(speaking: Boolean) {
        otherMicSpeaking = speaking
    }

    /** v1.7.3: 상대가 지금 말 중인가 — 폰 마이크 VAD(서비스 보고) 또는 안경 직접 녹음 VAD */
    private fun otherSpeakingNow(): Boolean = otherMicSpeaking || glassesVad.speaking

    /** 큐에 쌓인 다음 발화를 꺼내 번역 시작 — pendingRequest 가 풀렸을 때만 */
    private fun drainUtteranceQueue() {
        if (pendingRequest || !sessionActive || feedbackMicActive) return
        val next = utteranceQueue.poll() ?: return
        startUtterance(next.turn, next.pcm, next.sampleRate, next.partIndex, next.finalPart)
    }

    private fun startUtterance(turn: String, pcm: ByteArray, sampleRate: Int, partIndex: Int, finalPart: Boolean = true) {
        // v1.8: Live 동시통역 모드에서는 로컬 발화 번역을 하지 않는다
        if (liveActive) return
        // v1.4 #21: 대기 중 말이 들리면 즉시 재개
        if (idlePaused) resumeFromIdle()
        // v1.2: 3초 이어듣기 대기 중에 말이 들어왔으면 그대로 번역한다
        cancelAutoContinue()
        val now = System.currentTimeMillis()
        // v1.8 #13 v1.7.4-INTERRUPT-TURN-OVERRIDE-01: 방금 선택한 턴과 다른(남아 있던) 발화는 버린다 — 턴을 되돌리지 않는다
        if (partIndex == 0 && TurnOverrideGuardPolicy.shouldDropStaleUtterance(turn, turnMachine.turn, now - turnOverrideAtMs)) {
            Log.i(TAG, "턴 전환 직후 납은 반대 턴 발화 버림(turn=$turn, now=${turnMachine.turn})")
            return
        }
        lastSpeechAtMs = now
        touchActivity()
        // v1.7.3: 이 요청이 분할 중간 조각인지 기록 — 결과가 왔을 때 답변힌트 지연 판단에 쓴다
        pendingPartIntermediate = !finalPart
        // v1.3 ①/②: 답장 대기 중(또는 `[내 차례]`로 열어 직접 답하는 중) 음성 → 발음 매칭·한국어 직접 답변
        // v1.7.1-CHUNK-DROP-FIX-01: **새 발화(partIndex 0)이면서 내 차례('me')일 때만** 답장 음성으로 본다 —
        //  상대의 이어 말(part>0)이나 상대 후속 말을 발음 매칭/직접 답변으로 오인하지 않는다
        if (partIndex == 0 && turn == "me" && pendingReplies != null && isReplyVoiceListening()) {
            handleReplyVoice(pcm, sampleRate)
            return
        }
        // 같은 상대의 이어 말·새 상대 발화가 들어오면 앞 조각 결과로 열린 답장 대기·표시를 닫는다
        if (turn == "other" && pendingReplies != null) {
            clearPendingRepliesOnGlasses()
            cancelReplyTimeout()
            cancelLockTimeout()
            cancelDisplayDone()
        }
        // v1.7.1-CHUNK-DROP-FIX-01: 분할된 둘째 조각·표시 중에 들어온 발화도 같은 화자 턴으로 맞춰 VAD_END 가 먹히게 한다
        //  (SHOW_OTHER·REPLY_WAIT 에서 RESULT_OTHER 가 무시되어 턴이 'me' 로 남던 문제)
        val expectedState = if (turn == "me") TurnState.LISTEN_ME else TurnState.LISTEN_OTHER
        TurnBootstrap.ensureState(turnMachine, turn)
        if (partIndex > 0) {
            // 이어지는 조각 — 읽기 잠금을 풀어 마이크 루프가 계속 들을 수 있게 한다
            cancelLockTimeout()
            cancelDisplayDone()
            echoGuard.releaseReadingLock(now)
        }
        streamingThrottle.reset()
        lastRequestAtMs = now
        // v1.8 #4: 새 요청이 시작되면 문장 커서를 처음부터, 보류 답변힌트 고지 타이머는 취소
        ttsReadCursor = 0
        cancelDeferredReplyFlush()
        pendingUtteranceMs = (pcm.size / (sampleRate * 2.0) * 1000.0).toLong()
        // v1.7 ⑦: 12초 넘는 장문 발화 — 나눠 말하면 더 정확하다고 안내
        // v1.8 #15 v1.7.4-LONG-WARN-DURING-SPEECH-01: applyResult 가 이 경고를 덮어쓰지 않도록 pendingLongWarn 을 남긴다
        if (partIndex == 0 && LongUtterancePolicy.isLong(pendingUtteranceMs)) {
            pendingLongWarn = true
            notice = LongUtterancePolicy.WARN_TEXT
        } else if (partIndex == 0) {
            pendingLongWarn = false
        }
        pendingRequest = true
        turnMachine.handle(TurnEvent.VAD_END)
        // 번역 중에는 안경 마이크를 닫는다(mic_req off)
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
        val directionKey = if (turn == "me") Direction.KO_TO_TARGET.key else Direction.TARGET_TO_KO.key
        val audioSec = pcm.size / (sampleRate * 2.0)
        // v1.7.2-GERMAN-LONG-SPLIT-FIX-01: 분할 뒷조각 번역에는 앞 조각 문맥을 확실히 넘긴다
        val context = synchronized(recentTurns) {
            val base = recentTurns.toList()
            val prev = lastResult
            if (partIndex > 0 && prev != null && base.isEmpty()) {
                listOf(ContextTurn(if (turn == "me") "me" else "other", (if (turn == "me") prev.translationKo else prev.targetText).take(600)))
            } else base.takeLast(GeminiProtocol.MAX_CONTEXT_TURNS)
        }
        val gen = sessionGen
        repository.translate(
            directionKey = directionKey,
            audioPcm = pcm,
            audioSec = audioSec,
            contextTurns = context,
            nowMs = now,
            autoLang = prefs.autoLangMode,
            autoDetectedLang = autoDetectedLang,
            prepNote = effectivePrepNote(),
            offlinePackReady = hasOfflinePack(activeTargetLang()),
            onPartial = { partial -> main.post { showStreamingPartial(partial, gen) } },
            isCancelled = { !sessionActive || !sessionGeneration.isCurrent(gen) }
        ) { outcome -> main.post { handleOutcome(turn, outcome, gen) } }
    }

    /** v1.7 ①: 스트리밍 부분 결과를 안경·폰에 나오는 대로 띄운다 — 최종 결과가 오면 applyResult 가 대신한다 */
    private fun showStreamingPartial(partial: TranslationResult, gen: Int = sessionGen) {
        // v1.7.1-SESSION-GEN-GUARD-01: 세션 세대가 다르면(종료·새 세션) 늦은 조각을 버린다
        if (!sessionActive || !sessionGeneration.isCurrent(gen) || feedbackMicActive || !pendingRequest) return
        val now = System.currentTimeMillis()
        touchActivity()
        val mainRaw = streamPartialMain(partial) ?: return
        val badge = streamPartialBadge(partial)
        // v1.8.2 LIVE-AUDIO-LOW-LATENCY-01: 폰 화면은 80ms 스로틀과 무관하게 조각이 도착하자마자 갱신
        streamingPreview = mainRaw
        pendingStreamPartial = partial
        pendingStreamPartialGen = gen
        // v1.8.2: 80ms 최소 간격(SPP 폭주 방지) — 걸린 마지막 조각은 창 끝에 한 번 더 보낸다
        if (streamingThrottle.shouldSend(mainRaw + "\u0000" + badge, now)) {
            livePartialFlush?.let { main.removeCallbacks(it) }
            streamPartialFlush?.let { main.removeCallbacks(it) }
            streamPartialFlush = null
            emitStreamingPartial(partial, mainRaw, badge, now)
        } else {
            scheduleStreamPartialFlush()
        }
        notifyListeners()
    }

    private fun streamPartialMain(partial: TranslationResult): String? {
        val isMine = partial.direction == Direction.KO_TO_TARGET
        return (if (isMine) HangulPronunciation.forHud(partial.targetText, partial.pronunciationHangul) else partial.translationKo.ifBlank { partial.targetText })
            .ifBlank { null }
    }

    private fun streamPartialBadge(partial: TranslationResult): String {
        val isMine = partial.direction == Direction.KO_TO_TARGET
        val lang = if (prefs.autoLangMode && autoDetectedLang.isNotBlank() && isMine) autoDetectedLang else prefs.targetLang
        return buildBadge(isMine, lang, partial, false) + " · 받는 중"
    }

    private fun emitStreamingPartial(partial: TranslationResult, mainRaw: String, badge: String, now: Long) {
        val stateText = "받는 중… 말이 끝나면 마무리돼요"
        val pages = buildPages(partial, mainRaw, badge, stateText, false, now)
        val first = pages.firstOrNull() ?: return
        lastSubtitle = first
        // v1.8 #14 v1.7.4-STREAM-PARTIAL-PAGES-STALE-01: 부분 자막 중 페이지를 넘기면 이전 결과의 2쪽이 나오던 문제 —
        //  pendingPages 를 지금 부분 자막 페이지로 교체한다(이전 발화 페이지가 남지 않는다)
        pendingPages = pages
        pageIndex = 0
        // v1.8 #16-orig N12: 부분 자막("받는 중")은 replayJson·lastSubtitleJson 에 남기지 않는다(GlassesLink 내부에서 판별)
        glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(first))
    }

    /** v1.8.2: 스로틀 창(80ms)이 끝나는 순간 가장 최근 부분 결과를 한 번 더 보낸다 */
    private fun scheduleStreamPartialFlush() {
        streamPartialFlush?.let { main.removeCallbacks(it) }
        val delay = streamingThrottle.remainingMs(System.currentTimeMillis()).coerceAtLeast(1L)
        val r = object : Runnable {
            override fun run() {
                streamPartialFlush = null
                val p = pendingStreamPartial ?: return
                val gen = pendingStreamPartialGen
                if (!sessionActive || !sessionGeneration.isCurrent(gen) || feedbackMicActive || !pendingRequest) return
                val mainRaw = streamPartialMain(p) ?: return
                val badge = streamPartialBadge(p)
                val now = System.currentTimeMillis()
                if (streamingThrottle.shouldSend(mainRaw + "\u0000" + badge, now)) {
                    emitStreamingPartial(p, mainRaw, badge, now)
                    notifyListeners()
                } else if (streamingThrottle.remainingMs(now) > 0L) {
                    scheduleStreamPartialFlush()
                }
            }
        }
        streamPartialFlush = r
        main.postDelayed(r, delay)
    }

    /** 직접 입력한 문장(텍스트 모드) — 오프라인/조용한 곳에서도 동작 */
    fun submitText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (pendingRequest) return
        if (!sessionActive) startSession()
        // v1.8.3 `LIVE-NO-TEXT-INPUT-GUARD-01`: 공식 live-translate 문서
        //  "Only audio input is supported for translation. Text input is not supported."
        //  — Live 세션에 텍스트를 보내지 않고(v1.8 의 realtimeInput.text 경로 제거) 기존 번역 방식 경로로 보낸다.
        val turn = turnMachine.turn
        val now = System.currentTimeMillis()
        lastSpeechAtMs = now
        lastRequestAtMs = now
        touchActivity()
        // v1.7.2-SUBMIT-TEXT-TURN-STUCK-FIX-01: startUtterance 와 같은 턴 상태 보정 — SHOW_OTHER·REPLY_WAIT 에서 직접 입력 시 마이크 닫힘 고착 방지
        if (turn == "other" && pendingReplies != null) {
            clearPendingRepliesOnGlasses()
            cancelReplyTimeout()
            cancelLockTimeout()
            cancelDisplayDone()
        }
        TurnBootstrap.ensureState(turnMachine, turn)
        streamingThrottle.reset()
        pendingUtteranceMs = 0L
        pendingPartIntermediate = false
        pendingRequest = true
        turnMachine.handle(TurnEvent.VAD_END)
        updateGlassesMicRequest()
        sendStatus(); notifyListeners()
        val directionKey = if (turn == "me") Direction.KO_TO_TARGET.key else Direction.TARGET_TO_KO.key
        val context = synchronized(recentTurns) { recentTurns.toList().takeLast(GeminiProtocol.MAX_CONTEXT_TURNS) }
        val gen = sessionGen
        repository.translate(
            directionKey = directionKey,
            textInput = clean,
            contextTurns = context,
            nowMs = now,
            autoLang = prefs.autoLangMode,
            autoDetectedLang = autoDetectedLang,
            prepNote = effectivePrepNote(),
            offlinePackReady = hasOfflinePack(activeTargetLang()),
            onPartial = { partial -> main.post { showStreamingPartial(partial, gen) } },
            isCancelled = { !sessionActive || !sessionGeneration.isCurrent(gen) }
        ) { outcome -> main.post { handleOutcome(turn, outcome, gen) } }
    }

    private fun handleOutcome(turn: String, outcome: TranslatorRepository.Outcome, gen: Int = sessionGen) {
        // v1.7.1-SESSION-GEN-GUARD-01: 세션 종료·새 세션 뒤 늦게 온 응답은 초기화된 lastResult·기록·안경 자막을 되살리지 않는다
        if (!sessionActive || !sessionGeneration.isCurrent(gen)) return
        if (outcome.errorKind == FallbackPolicy.KIND_CANCELLED) return
        pendingRequest = false
        streamingPreview = ""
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
            // v1.7 ③: 기다리던 다음 발화가 있으면 이어서 번역
            drainUtteranceQueue()
            return
        }
        applyResult(turn, outcome)
        drainUtteranceQueue()
    }

    private fun applyResult(turn: String, outcome: TranslatorRepository.Outcome) {
        var r = outcome.result ?: return
        val now = System.currentTimeMillis()
        touchActivity()
        // v1.8 #15: 발화 중에 띄운 장문 경고를 결과 안내가 덮지 않는다(경고 1회 표시 뒤 清⤴)
        val longWarnPending = pendingLongWarn
        notice = if (longWarnPending) LongUtterancePolicy.WARN_TEXT else outcome.notice
        pendingLongWarn = false
        val isMine = r.direction == Direction.KO_TO_TARGET
        // v1.5-AUTO-DETECT-02: 내 말도 자동 감지 모드에서는 감지된 언어로 번역·TTS
        var lang = if (prefs.autoLangMode && autoDetectedLang.isNotBlank()) autoDetectedLang else prefs.targetLang
        // v1.4 #18: 자동 언어 감지 모드 — 상대 턴 응답의 detected_lang·confidence 로 지원 언어면 그 언어로
        if (prefs.autoLangMode && !isMine) {
            val fromText = pendingUtteranceMs == 0L
            when (val d = AutoLangDetect.decide(r.detectedLang, r.confidence, pendingUtteranceMs, fromText = fromText)) {
                is AutoLangDetect.Decision.Switch -> {
                    autoDetectedLang = d.targetLang
                    lang = d.targetLang
                }
                is AutoLangDetect.Decision.Unsupported -> {
                    // v1.5: 지원 밖이라도 Gemini 한국어 번역은 버리지 않는다 — 원문과 함께 그대로 표시(답장 제안만 비움)
                    // v1.7.2-AUTOLANG-UNSUPPORTED-KEEP-01: 지원 밖 언어(tr·pl·he 등)도 감지어를 보존해 내 답장·TTS 가 그 언어로 나가게
                    val keptBase = LangRegistry.normalizeDetected(r.detectedLang)
                    if (keptBase.isNotBlank() && keptBase != "ko") autoDetectedLang = keptBase.lowercase()
                    notice = if (r.translationKo.isNotBlank()) AutoLangDetect.unsupportedNoticeKeptTranslation(d.detected) else d.notice
                    r = r.copy(replySuggestions = emptyList(), followUps = emptyList())
                }
                is AutoLangDetect.Decision.Keep -> { /* 직전 언어 유지 */ }
            }
        }
        dataSaverNote = if (prefs.dataSaverOn) outcome.notice else ""
        pickFeedbackGen++
        lastResult = r
        lastResultAt = now
        lastError = ""

        // 문맥용 최근 텍스트(음성 아님) — 최대 12개(800자 예산은 GeminiProtocol 이 줄 단위로 자른다)
        synchronized(recentTurns) {
            val speaker = if (isMine) "me" else "other"
            val text = if (isMine) r.translationKo else r.targetText
            // v1.1: 200자 절단 → 600자까지 보관(전체 800자/12턴 예산은 GeminiProtocol 이 줄 단위로 자른다)
            recentTurns.addLast(ContextTurn(speaker, text.take(600)))
            while (recentTurns.size > GeminiProtocol.MAX_CONTEXT_TURNS) recentTurns.removeFirst()
        }
        // v1.4 #4: 폰 대화 기록 말풍선 — 메모리 전용 · 최대 20턴
        addBubble(
            speaker = if (isMine) "me" else "other",
            text = if (isMine) r.translationKo else r.targetText,
            translated = if (isMine) r.targetText else r.translationKo,
            atMs = now
        )
        // 키 스트립 (숫자·금액·시간·게이트) — 확인 전까지 유지
        val extracted = KeyInfoExtractor.extract(r.translationKo, r.targetText)
        retainedStrip = KeyStripPolicy.retain(retainedStrip, extracted)
        stripText = retainedStrip.text

        // 턴 상태 전이
        if (isMine) turnMachine.handle(TurnEvent.RESULT_MINE) else turnMachine.handle(TurnEvent.RESULT_OTHER)

        val emergency = HangulPronunciation.isEmergency(r.translationKo) || HangulPronunciation.isEmergency(r.targetText)
        val urgent = HangulPronunciation.isUrgent(r.translationKo) || HangulPronunciation.isUrgent(r.targetText)
        val badge = buildBadge(isMine, lang, r, emergency)
        val mainRaw = (if (isMine) HangulPronunciation.forHud(r.targetText, r.pronunciationHangul) else r.translationKo)
            .ifBlank { r.translationKo.ifBlank { r.targetText } }
        // v1.7.3-CONTINUOUS-TRANSLATE-DEFER-REPLY-01: 중간 조각·대기열 잔여·상대 발화 중에는 답변힌트를 억제하고
        //  실시간 한국어 번역만 이어가다, 발화가 완전히 끝난 뒤에만 마지막 1회 답변힌트를 표시한다.
        val deferReply = !isMine && ReplyHintDeferPolicy.shouldDefer(
            partIntermediate = pendingPartIntermediate,
            queuePending = !utteranceQueue.isEmpty,
            otherSpeaking = otherSpeakingNow()
        )
        val currentReplies = if (!isMine) buildReplyMessage(r, now) else null
        val replyAction = if (isMine) ReplyHintDeferPolicy.Action.NONE else ReplyHintDeferPolicy.decide(
            hasCurrentOptions = currentReplies != null,
            defer = deferReply,
            hasDeferred = deferredReplyMessage != null
        )
        val replies: ReplyMessage? = when (replyAction) {
            ReplyHintDeferPolicy.Action.HOLD -> {
                if (currentReplies != null) deferredReplyMessage = currentReplies
                // v1.8 #18 v1.7.4-DEFERRED-REPLY-ORPHAN-01: deferReply 고착 대비 보류 답변힌트를 1.5초 뒤 1회 표시하는 폴백
                scheduleDeferredReplyFlush()
                null
            }
            ReplyHintDeferPolicy.Action.SHOW_CURRENT -> {
                deferredReplyMessage = null
                cancelDeferredReplyFlush()
                currentReplies
            }
            ReplyHintDeferPolicy.Action.SHOW_DEFERRED -> {
                val d = deferredReplyMessage
                deferredReplyMessage = null
                cancelDeferredReplyFlush()
                d
            }
            ReplyHintDeferPolicy.Action.NONE -> {
                if (!deferReply) deferredReplyMessage = null
                null
            }
        }
        // v1.4 #15: 내 말 뒤 되묻기 질문 2개 — 같은 Gemini 응답(follow_ups), 추가 호출 0
        followUps = if (isMine) buildFollowUps(r) else emptyList()
        val stateText = when {
            isMine -> "읽는 중 · 마이크 꺼짐 — 1탭으로 계속"
            replies != null -> "답장을 고르거나 발음해 보세요"
            deferReply -> "계속 듣는 중… 말이 끝나면 정리해요"
            else -> "이제 내 차례예요"
        }
        val pages = buildPages(r, mainRaw, badge, stateText, urgent, now, hasReplies = replies != null)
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
        // v1.7.2-AMBIENT-KEEP-LISTEN-OTHER-P0-01: `주변 전체`(WIDE) 모드도 상대 듣기 유지
        displayDoneKeepOther = !isMine && replies == null && (pendingUtteranceMs >= 8_000L || AmbientTurnPolicy.keepListeningOther(prefs.listeningRange))
        if (isMine) {
            pendingReplies = null
            clearPendingRepliesOnGlasses()
            echoGuard.onPronunciationShown(now, mainRaw)
            // 잠금 타임아웃은 세대 가드 — 새 자막이 오면 옛 타임아웃이 새 잠금을 풀지 않는다
            // v1.4 #19: 읽기 잠금 상한 30초
            scheduleLockTimeout(ListenRangePolicy.capReadingLockMs(HangulPronunciation.readingLockMs(mainRaw)))
        } else if (replies != null) {
            pendingReplies = replies
            replyStage = ReplyVoiceStage.CHOOSING
            directReplyMode = false
            turnMachine.handle(TurnEvent.REPLY_WAIT_OPEN)
            glassesLink?.broadcast(TranslatorCodec.encodeReply(replies))
            // v1.3: 답장 대기 중에는 마이크를 열어 발음 매칭·한국어 직접 답변을 받는다 (12초 무음 타임아웃)
            scheduleReplyTimeout(REPLY_WAIT_MS)
        } else if (deferReply) {
            // v1.7.3: 상대 발화가 아직 이어지는 중 — 답변힌트 없이 상대 듣기(LISTEN_OTHER)를 유지하며 실시간 한국어 번역만 계속
            pendingReplies = null
            clearPendingRepliesOnGlasses()
            cancelDisplayDone()
            cancelLockTimeout()
            turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)
        } else {
            pendingReplies = null
            clearPendingRepliesOnGlasses()
            scheduleDisplayDone(if (pages.size > 1) 8_000L else 6_000L)
        }

        appendSessionLog(r, isMine, lang, now)
        saveRecentResult(r, badge, now)

        // TTS (기본 OFF — 켰을 때만, 통화 중에는 안 함)
        // v1.4 #5: 내 말은 >>상대 언어 TTS<<(현지어)로 읽어 들려준다 — 목소리·속도 설정 적용, 미지원 로케일은 한글 발음 폴백
        if (prefs.ttsOn && !liveActive) {
            if (isMine) {
                ttsHoldQueue.clear()
                ttsReadCursor = 0
                val ttsText = TtsVoice.textForMine(r.targetText, r.pronunciationHangul)
                if (ttsText.isNotBlank()) {
                    TranslatorService.speak(
                        appContext, ttsText,
                        rate = ttsRate(),
                        lang = lang,
                        pitch = TtsVoice.pitch(prefs.ttsVoice),
                        fallbackText = r.pronunciationHangul
                    )
                }
            } else {
                // v1.8 #4↔#10↔#6 필수 충돌 수칙:
                //  · 상대 발화 중(deferReply)에는 TTS 를 보류하고 **완성 문장만** 버퍼링한다 — 부분 조각엔 speak() 금지.
                //  · 발화가 끝나면 보류 문장 + 남은 꼬리를 문장 단위 QUEUE_ADD(append) 로 이어 읽는다(중복 0).
                //  · 에코 게이트 해제는 TTS 큐가 비었을 때(TranslatorService.onTtsUtteranceDone)만.
                val ttsText = r.translationKo
                if (ttsText.isNotBlank()) {
                    val (sentences, newCursor) = TtsSentencePolicy.takeCompleteSentences(ttsText, ttsReadCursor)
                    ttsReadCursor = newCursor
                    ttsHoldQueue.addAll(sentences, now)
                    if (deferReply) {
                        // 상대가 아직 말 중 — 마이크를 유지하고 문장만 쏴 둔다
                    } else {
                        val tail = TtsSentencePolicy.finalRemainder(ttsText, ttsReadCursor)
                        if (tail.isNotBlank()) ttsHoldQueue.addAll(listOf(tail), now)
                        ttsReadCursor = 0
                        // v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 생성 시각 기준 TTL 을 넘긴(오래 밀린) 문장은 버리고 읽는다
                        val toRead = ttsHoldQueue.drainAll(now)
                        var firstTts = true
                        for (sentence in toRead) {
                            TranslatorService.speak(
                                appContext, sentence,
                                rate = ttsRate(),
                                lang = "ko",
                                pitch = TtsVoice.pitch(prefs.ttsVoice),
                                append = !firstTts
                            )
                            firstTts = false
                        }
                    }
                }
            }
        }

        updateGlassesMicRequest()
        // 오프라인/한도/오류 안내를 안경 상태줄에도 잠깐 보여 준다
        // v1.7.2-BUBBLE-REPLY3-OVERFLOW-01: 답장 3칸이 뜨는 턴에는 안내 줄을 생략해 자막 줄이 밀리지 않게 한다
        sendStatus(if (outcome.notice.isNotBlank() && replies == null) outcome.notice.take(44) else "")
        notifyListeners()
    }

    /** v1.8 #18 v1.7.4-DEFERRED-REPLY-ORPHAN-01: deferReply 로 보류된 답변힌트가 도착할 새 결과 없이 고착될 때 1.5초 뒤 1회 표시 */
    private fun scheduleDeferredReplyFlush() {
        deferredReplyFlushTask?.let { main.removeCallbacks(it) }
        val gen = ++deferredReplyFlushGen
        val task = Runnable {
            if (gen != deferredReplyFlushGen) return@Runnable
            if (!DeferredReplyPolicy.shouldFlush(
                    sessionActive = sessionActive,
                    hasDeferred = deferredReplyMessage != null,
                    pendingRepliesVisible = pendingReplies != null,
                    pendingRequest = pendingRequest,
                    queueEmpty = utteranceQueue.isEmpty,
                    otherSpeaking = otherSpeakingNow()
                )) return@Runnable
            val d = deferredReplyMessage ?: return@Runnable
            if (turnMachine.state != TurnState.SHOW_OTHER && turnMachine.state != TurnState.REPLY_WAIT) return@Runnable
            deferredReplyMessage = null
            pendingReplies = d
            replyStage = ReplyVoiceStage.CHOOSING
            directReplyMode = false
            turnMachine.handle(TurnEvent.REPLY_WAIT_OPEN)
            glassesLink?.broadcast(TranslatorCodec.encodeReply(d))
            scheduleReplyTimeout(REPLY_WAIT_MS)
            updateGlassesMicRequest()
            sendStatus()
            notifyListeners()
        }
        deferredReplyFlushTask = task
        main.postDelayed(task, DeferredReplyPolicy.FLUSH_MS)
    }

    private fun cancelDeferredReplyFlush() {
        deferredReplyFlushGen++
        deferredReplyFlushTask?.let { main.removeCallbacks(it) }
        deferredReplyFlushTask = null
    }

    private fun addBubble(speaker: String, text: String, translated: String, atMs: Long) {
        val t = text.trim()
        val tr = translated.trim()
        if (t.isBlank() && tr.isBlank()) return
        val next = (historyBubbles + TurnBubble(speaker, t, tr, atMs)).takeLast(MAX_BUBBLES)
        historyBubbles = next
    }

    /** v1.4 #15: 되묻기 질문 최대 2개 — 이름 마스킹 · 3요소(현지어·한글 발음·뜻) */
    private fun buildFollowUps(r: TranslationResult): List<ReplyOption> {
        val name = prefs.partnerName
        return r.followUps.take(2).map {
            ReplyOption(
                text = HudLayoutEngine.maskName(it.text.trim(), name),
                pronunciation = HangulPronunciation.normalize(HudLayoutEngine.maskName(it.pronunciationHangul, name)),
                meaningKo = HudLayoutEngine.maskName(it.meaningKo.trim(), name)
            )
        }.filter { it.text.isNotBlank() || it.pronunciation.isNotBlank() }
    }

    private fun buildBadge(isMine: Boolean, lang: String, r: TranslationResult, emergency: Boolean): String {
        var base = if (isMine) UiPolicy.myBadge(lang) else UiPolicy.otherBadge(lang)
        if (r.engine == TranslationResult.ENGINE_MLKIT) base += " · ${FallbackPolicy.MLKIT_NO_CONTEXT_BADGE}"
        if (prefs.autoDetect && r.detectedLang.isNotBlank() && !prefs.autoLangMode) base += " · 감지 ${r.detectedLang}"
        if (prefs.autoLangMode && !isMine && autoDetectedLang.isNotBlank()) base += " · 자동 감지 ${UiPolicy.langLabel(autoDetectedLang)}"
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
        now: Long,
        hasReplies: Boolean = false
    ): List<SubtitleMessage> {
        val lang = activeTargetLang()
        val isMine = r.direction == Direction.KO_TO_TARGET
        // v1.3 ⑧: 안경 글자 크기설정 — 레거시(말풍선 끔) HUD 호환 필드
        val fontKey = prefs.fontSizeKey
        val lineCount = Prefs.linesForFontKey(fontKey)
        val iso = HudLayoutEngine.badgeIso(badge, "")
        val origLang = iso.ifBlank { LangRegistry.ttsName(lang).ifBlank { "-" } }
        // v1.4 #13: 발음 강약·억양 안내 — 설정 ON · 내 말 · 가이드 있을 때 첫 페이지에 싣는다(추가 API 호출 0)
        val guide = r.pronunciationGuide
        val guideWire = if (isMine && prefs.pronGuideOn && guide != null && guide.hasMarkers) {
            guide.encode()
        } else ""
        if (isMine) {
            // v1.7.1-BUBBLE-PAGE-FIT-FIX-01: 말풍선 실제 렌더 폭(380px)·글자 크기·줄 수로 세 갈래를 나누고
            //  페이지 수는 가장 긴 갈래(최대 페이지 수)에 맞춘다 — 발음보다 긴 한국어 원문·외국어 원문 페이지가 통째로 숨지 않는다
            val pronText = if (r.pronunciationHangul.isNotBlank()) mainRaw else ""
            val mp = BubblePagePolicy.paginateMine(r.translationKo, r.targetText, pronText, origLang, fontKey)
            val pageCount = mp.count
            return (0 until pageCount).map { idx ->
                SubtitleMessage(
                    id = "${r.requestId}-p${idx + 1}",
                    mode = HudMode.MY_PRON,
                    // v1.7.2-BLANK-MAIN-PAGE-DROP-FIX-01: 발음 페이지가 비어도(오프라인 ML Kit ‘내 말’ 등) 원문 페이지로 폴백
                    main = mp.pronText(idx).ifBlank { mp.origText(idx) },
                    original = mp.origText(idx),
                    pronunciation = if (idx == 0 || !isMine) r.pronunciationHangul else "",
                    badge = badge,
                    fontSize = fontKey,
                    maxLines = lineCount,
                    durationMs = 12_000L,
                    strip = stripText,
                    turn = turnMachine.turn,
                    mic = prefs.micPath.short,
                    state = if (idx == 0) stateText else "",
                    urgent = urgent,
                    page = idx + 1,
                    pages = pageCount,
                    sentAtMillis = now,
                    pronGuide = if (idx == 0) guideWire else "",
                    langName = if (idx == 0) LangRegistry.ttsName(lang) else "",
                    koSource = mp.koText(idx)
                )
            }
        }
        // 상대 말 — 말풍선 실제 렌더 폭(380px)과 줄 수(답장 제안이 붙으면 3줄, 없으면 5줄)
        // v1.7.2-OTHER-ORIG-PAGING-01: 상대 말 긴 원문도 페이지로 나눠 120자/2줄 잘림을 완화한다
        val pagesLines = BubblePagePolicy.paginateOther(mainRaw, hasReplies, fontKey)
        val origPages = BubblePagePolicy.paginateOtherOriginal(r.targetText, origLang)
        val otherPageCount = maxOf(pagesLines.size, origPages.size, 1)
        return (0 until otherPageCount).map { idx ->
            SubtitleMessage(
                id = "${r.requestId}-p${idx + 1}",
                mode = HudMode.OTHER_KO,
                main = pagesLines.getOrElse(idx) { emptyList() }.joinToString("\n"),
                original = origPages.getOrElse(idx) { emptyList() }.joinToString("\n"),
                pronunciation = if (idx == 0 || !isMine) r.pronunciationHangul else "",
                badge = badge,
                fontSize = fontKey,
                maxLines = lineCount,
                durationMs = 9_000L,
                strip = stripText,
                turn = turnMachine.turn,
                mic = prefs.micPath.short,
                state = if (idx == 0) stateText else "",
                urgent = urgent,
                page = idx + 1,
                pages = otherPageCount,
                sentAtMillis = now,
                pronGuide = if (idx == 0) guideWire else "",
                langName = if (idx == 0) LangRegistry.ttsName(lang) else "",
                koSource = ""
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
        val origin = if (sessionLogOriginMs > 0L) sessionLogOriginMs else now
        // v1.5-LOG-TIME-01: epoch ms → 세션 시작 기준 상대시간(00:00:00,000)
        if (prefs.sessionLogOn) {
            synchronized(logEntries) {
                val absStart = if (lastRequestAtMs > 0L) lastRequestAtMs else (now - r.elapsedMs).coerceAtLeast(0L)
                val relStart = (absStart - origin).coerceAtLeast(0L)
                val relEnd = maxOf(now - origin, relStart + 500L)
                logEntries.add(
                    SessionLogEntry(
                        index = logEntries.size + 1,
                        startMs = relStart,
                        endMs = relEnd,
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
        // v1.5-HISTORY-ARCHIVE-01: 옵트인 대화 기록함 — 날짜별 파일(filesDir/archive/yyyy-MM-dd.json)에 영구 보관
        if (prefs.archiveOn) {
            try {
                HistoryArchiveStore.append(
                    appContext,
                    ArchiveEntry(
                        tsMs = now,
                        speaker = if (isMine) "me" else "other",
                        direction = r.direction.key,
                        targetLang = LangRegistry.baseCode(lang),
                        source = if (isMine) r.translationKo else r.targetText,
                        translated = if (isMine) r.targetText else r.translationKo,
                        pronunciation = r.pronunciationHangul,
                        engine = r.engine
                    )
                )
                archiveCount = HistoryArchiveStore.count(appContext)
            } catch (_: Exception) {}
        }
    }

    @Synchronized
    fun sessionLogEntries(): List<SessionLogEntry> = synchronized(logEntries) { logEntries.toList() }

    fun clearSessionLog() {
        synchronized(logEntries) { logEntries.clear() }
        // v1.3 ⑦: 기록을 지우면 요약도 함께 지운다
        sessionSummary = null
        prefs.clearSessionSummary()
        notifyListeners()
    }

    // ── v1.3 ⑦ 세션 대화 요약 카드 ─────────────────────────────────────

    /**
     * 옵트인 세션 기록을 Gemini 텍스트 1콜로 요약한다.
     * 기록 OFF·기록 없음·키 공란·오프라인은 요청을 보내지 않고 안내만 남긴다(기록은 유지).
     */
    fun generateSessionSummary() {
        if (summaryBusy) return
        if (!prefs.sessionLogOn) {
            notice = "세션 기록을 켜야 요약할 수 있어요"
            notifyListeners(); return
        }
        val entries = sessionLogEntries()
        if (entries.isEmpty()) {
            notice = "요약할 대화 기록이 아직 없어요"
            notifyListeners(); return
        }
        val apiKey = prefs.geminiApiKey
        if (apiKey.isBlank()) {
            notice = "API 키를 입력해야 요약할 수 있어요 — 기록은 그대로 남아 있어요"
            notifyListeners(); return
        }
        if (!repository.isOnline()) {
            notice = "인터넷이 없어 요약을 건너뛰었어요 — 기록은 그대로 남아 있어요"
            notifyListeners(); return
        }
        val transcript = SessionSummarizer.buildTranscript(entries)
        if (transcript.isBlank()) {
            notice = "요약할 내용이 없어요"
            notifyListeners(); return
        }
        val model = prefs.modelId
        summaryBusy = true
        notice = "세션 요약을 만드는 중이에요…"
        notifyListeners()
        Thread {
            val call = runCatching {
                GeminiClient(apiKey, model, idempotency).callRaw(SessionSummarizer.buildBody(transcript, model), readTimeoutMs = 20_000)
            }.getOrElse { e ->
                GeminiClient.RawResult(false, errorKind = FallbackPolicy.KIND_SERVER, message = e.message ?: "요청 실패")
            }
            main.post {
                summaryBusy = false
                val now = System.currentTimeMillis()
                val summary = if (call.ok) SessionSummarizer.parseResponse(call.text, now, model) else null
                if (summary != null) {
                    sessionSummary = summary
                    prefs.sessionSummaryJson = SessionSummarizer.encode(summary)
                    val outText = summary.keyPoints.joinToString("") + summary.decisions.joinToString("") + summary.todos.joinToString("") + summary.numbers.joinToString("")
                    usageTracker.record(now, model, UsageMeter.estimateInputTokens(0.0, SessionSummarizer.SYSTEM_PROMPT.length + transcript.length, 0), UsageMeter.estimateOutputTokens(outText))
                    prefs.saveUsage(usageTracker.usage)
                    notice = "세션 요약을 만들었어요"
                    lastError = ""
                } else {
                    notice = if (call.ok) "요약을 해석하지 못했어요 — 기록은 그대로 남아 있어요"
                    else "요약을 만들지 못했어요 (${call.message.ifBlank { "네트워크 오류" }}) — 기록은 그대로 남아 있어요"
                }
                notifyListeners()
            }
        }.start()
    }

    fun clearSessionSummary() {
        sessionSummary = null
        prefs.clearSessionSummary()
        notifyListeners()
    }

    // ── v1.3 ⑥ 자주 쓰는 문장(즐겨찾기) — 로컬 저장 · 0원 ───────────────

    /** 지금 결과 카드의 문장을 자주 쓰는 문장에 저장한다 */
    fun addFavoriteFromLast(): Boolean {
        val r = lastResult ?: return false
        if (r.translationKo.isBlank() && r.targetText.isBlank()) return false
        val now = System.currentTimeMillis()
        val phrase = FavoritePhrase(
            id = FavoritePhraseStore.idFor(now, favorites.size + 1),
            koText = r.translationKo.trim(),
            foreignText = r.targetText.trim(),
            pronunciation = if (r.direction == Direction.KO_TO_TARGET) HangulPronunciation.normalize(r.pronunciationHangul) else "",
            targetLang = prefs.targetLang,
            createdAtMs = now
        )
        favorites = FavoritePhraseStore.add(favorites, phrase)
        prefs.favoritePhrasesJson = FavoritePhraseStore.encode(favorites)
        notice = "⭐ 자주 쓰는 문장에 저장했어요"
        notifyListeners()
        return true
    }

    fun removeFavorite(id: String) {
        favorites = FavoritePhraseStore.remove(favorites, id)
        prefs.favoritePhrasesJson = FavoritePhraseStore.encode(favorites)
        notifyListeners()
    }

    fun moveFavorite(from: Int, delta: Int) {
        favorites = FavoritePhraseStore.move(favorites, from, delta)
        prefs.favoritePhrasesJson = FavoritePhraseStore.encode(favorites)
        notifyListeners()
    }

    /**
     * 자주 쓰는 문장을 원탭으로 꺼내 쓴다.
     *  · 같은 언어쌍 → 저장된 번역(원문·번역·한글 발음)을 그대로 안경 HUD·TTS 로 보낸다(API 호출 0).
     *  · 다른 언어쌍 → 지금 언어로 다시 번역(Gemini 1콜).
     */
    fun sendFavorite(id: String) {
        val phrase = favorites.firstOrNull { it.id == id } ?: return
        if (!sessionActive) startSession()
        if (pendingRequest) return
        val now = System.currentTimeMillis()
        cancelLockTimeout()
        cancelDisplayDone()
        cancelAutoContinue()
        clearPendingRepliesOnGlasses()
        echoGuard.releaseReadingLock(now)
        favorites = FavoritePhraseStore.withUseCount(favorites, id)
        prefs.favoritePhrasesJson = FavoritePhraseStore.encode(favorites)
        lastSpeechAtMs = now
        lastRequestAtMs = now
        if (phrase.targetLang == prefs.targetLang && phrase.foreignText.isNotBlank()) {
            val r = TranslationResult(
                requestId = "fav-$now",
                direction = Direction.KO_TO_TARGET,
                translationKo = phrase.koText,
                targetText = phrase.foreignText,
                pronunciationHangul = phrase.pronunciation,
                confidence = 1.0,
                safetyFlag = "",
                model = prefs.modelId,
                engine = TranslationResult.ENGINE_GEMINI
            )
            deliverMineStored(r, "자주 쓰는 문장", now)
            return
        }
        // 다른 언어쌍 — 지금 언어로 다시 번역(Gemini 1콜)
        pendingRequest = true
        val context = synchronized(recentTurns) { recentTurns.toList().takeLast(GeminiProtocol.MAX_CONTEXT_TURNS) }
        val source = phrase.koText.ifBlank { phrase.foreignText }
        val gen = sessionGen
        repository.translate(
            directionKey = Direction.KO_TO_TARGET.key,
            textInput = source,
            contextTurns = context,
            nowMs = now,
            autoLang = prefs.autoLangMode,
            autoDetectedLang = autoDetectedLang,
            prepNote = effectivePrepNote(),
            offlinePackReady = hasOfflinePack(activeTargetLang()),
            isCancelled = { !sessionActive || !sessionGeneration.isCurrent(gen) }
        ) { outcome ->
            main.post {
                // v1.7.1-SESSION-GEN-GUARD-01: 세션 종료·새 세션 뒤 늦은 응답은 버린다
                if (!sessionActive || !sessionGeneration.isCurrent(gen)) return@post
                if (outcome.errorKind == FallbackPolicy.KIND_CANCELLED) return@post
                pendingRequest = false
                val r = outcome.result
                if (r == null) {
                    lastError = outcome.notice.ifBlank { "자주 쓰는 문장을 번역하지 못했어요" }
                    sendStatus(lastError.take(44))
                    notifyListeners()
                } else {
                    deliverMineStored(r, "자주 쓰는 문장 · 다시 번역", System.currentTimeMillis())
                }
            }
        }
        sendStatus(); notifyListeners()
    }

    /** 저장된 문장(API 호출 0) 또는 다시 번역한 문장을 내 말 카드로 보여 준다 */
    private fun deliverMineStored(r: TranslationResult, badgeSuffix: String, now: Long, noticeText: String = "⭐ 자주 쓰는 문장을 보여 드려요 — 소리내어 읽어 보세요") {
        pickFeedbackGen++
        touchActivity()
        lastResult = r
        lastResultAt = now
        lastError = ""
        notice = noticeText
        followUps = emptyList()
        synchronized(recentTurns) {
            recentTurns.addLast(ContextTurn("me", r.translationKo.take(200)))
            while (recentTurns.size > GeminiProtocol.MAX_CONTEXT_TURNS) recentTurns.removeFirst()
        }
        addBubble("me", r.translationKo, r.targetText, now)
        if (turnMachine.state != TurnState.SHOW_MINE) {
            turnMachine.handle(TurnEvent.TAP_ME)
            turnMachine.handle(TurnEvent.RESULT_MINE)
        }
        val lang = if (prefs.autoLangMode && autoDetectedLang.isNotBlank()) autoDetectedLang else prefs.targetLang
        val mainRaw = HangulPronunciation.forHud(r.targetText, r.pronunciationHangul)
            .ifBlank { r.targetText.ifBlank { r.translationKo } }
        val badge = SafetyPolicy.badge(UiPolicy.myBadge(lang) + " · $badgeSuffix", r.translationKo + " " + r.targetText, "")
        val stateText = "읽는 중 · 마이크 꺼짐 — 1탭으로 계속"
        val urgent = HangulPronunciation.isUrgent(r.translationKo) || HangulPronunciation.isUrgent(r.targetText)
        val pages = buildPages(r, mainRaw, badge, stateText, urgent, now)
        pendingPages = pages
        pageIndex = 0
        pages.firstOrNull()?.let {
            lastSubtitle = it
            glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(it))
        }
        echoGuard.onPronunciationShown(now, mainRaw)
        scheduleLockTimeout(ListenRangePolicy.capReadingLockMs(HangulPronunciation.readingLockMs(mainRaw)))
        appendSessionLog(r, isMine = true, lang = lang, now = now)
        saveRecentResult(r, badge, now)
        if (prefs.ttsOn) {
            val ttsText = TtsVoice.textForMine(r.targetText, r.pronunciationHangul)
            if (ttsText.isNotBlank()) {
                TranslatorService.speak(
                    appContext, ttsText,
                    rate = ttsRate(),
                    lang = lang,
                    pitch = TtsVoice.pitch(prefs.ttsVoice),
                    fallbackText = r.pronunciationHangul
                )
            }
        }
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    // ── v1.4 #14 복구 문장 4종 (로컬 캐시 · 평소 API 0회) ────────────────

    private fun activeTargetLang(): String =
        AutoLangDetect.effectiveTargetLang(prefs.autoLangMode, autoDetectedLang, prefs.targetLang)

    fun requestRescue() {
        if (pendingReplies != null || turnMachine.state == TurnState.REPLY_WAIT) {
            notice = "답장을 고르는 중에는 복구 문장을 열 수 없어요"
            notifyListeners(); return
        }
        val lang = activeTargetLang()
        val cache = RescuePhrasePolicy.decodeCache(prefs.rescueCacheJson)
        val found = RescuePhrasePolicy.lookup(lang, cache)
        if (found != null) {
            rescueLang = lang
            rescuePhrases = found.phrases
            rescueVisible = true
            notice = ""
            notifyListeners(); return
        }
        val apiKey = prefs.geminiApiKey
        if (apiKey.isBlank()) {
            notice = "이 언어의 복구 문장은 아직 준비되지 않았어요 — API 키를 입력하면 한 번만 만들어 둘게요"
            notifyListeners(); return
        }
        if (!repository.isOnline()) {
            notice = "인터넷이 없어 복구 문장을 준비하지 못했어요 — 잠시 뒤 다시 시도해 주세요"
            notifyListeners(); return
        }
        if (rescueBusy) return
        rescueBusy = true
        notice = "복구 문장을 준비하는 중이에요…"
        notifyListeners()
        val model = prefs.modelId
        val gen = sessionGen
        val sessionWasActive = sessionActive
        Thread {
            val call = runCatching {
                GeminiClient(apiKey, model, idempotency).callRaw(RescuePhrasePolicy.buildBody(lang, model), readTimeoutMs = 15_000, isCancelled = { sessionWasActive && !sessionGeneration.isCurrent(gen) })
            }.getOrElse { e ->
                GeminiClient.RawResult(false, errorKind = FallbackPolicy.KIND_SERVER, message = e.message ?: "요청 실패")
            }
            main.post {
                rescueBusy = false
                // v1.7.2-OFFLINE-PACK-GEN-GUARD-01: 설정(세션 비활성)에서 받는 중 세션이 시작돼도 응답을 버리지 않는다
                if (sessionWasActive && !sessionGeneration.isCurrent(gen)) { notifyListeners(); return@post }
                val set = if (call.ok) RescuePhrasePolicy.parseResponse(call.text, lang) else null
                if (set != null) {
                    val merged = cache + (lang to set)
                    prefs.rescueCacheJson = RescuePhrasePolicy.encodeCache(merged)
                    rescueLang = lang
                    rescuePhrases = set.phrases
                    rescueVisible = true
                    notice = ""
                    usageTracker.record(System.currentTimeMillis(), model, UsageMeter.estimateInputTokens(0.0, 0, 0), UsageMeter.estimateOutputTokens(set.phrases.joinToString("") { it.text }))
                    prefs.saveUsage(usageTracker.usage)
                } else {
                    notice = if (call.ok) "복구 문장을 해석하지 못했어요 — 잠시 뒤 다시 시도해 주세요"
                    else "복구 문장을 만들지 못했어요 (${call.message.ifBlank { "네트워크 오류" }})"
                }
                notifyListeners()
            }
        }.start()
    }

    fun closeRescue() {
        if (rescueVisible) { rescueVisible = false; notifyListeners() }
    }

    /** 복구 문장 1탭 전송 — 기존 내 말 보내기 경로(HUD·TTS·180° 카드) 재사용 */
    fun sendRescuePhrase(index: Int) {
        val phrase = rescuePhrases.getOrNull(index) ?: return
        if (pendingReplies != null && turnMachine.state == TurnState.REPLY_WAIT) {
            notice = "답장을 고르는 중에는 복구 문장을 보낼 수 없어요"
            notifyListeners(); return
        }
        if (!sessionActive) startSession()
        if (pendingRequest) return
        val now = System.currentTimeMillis()
        val lang = rescueLang.ifBlank { activeTargetLang() }
        val r = TranslationResult(
            requestId = "rescue-$now-$index",
            direction = Direction.KO_TO_TARGET,
            translationKo = phrase.ko,
            targetText = phrase.text,
            pronunciationHangul = phrase.pronunciation,
            confidence = 1.0,
            model = prefs.modelId,
            engine = TranslationResult.ENGINE_GEMINI
        )
        cancelLockTimeout(); cancelDisplayDone(); cancelAutoContinue()
        clearPendingRepliesOnGlasses()
        echoGuard.releaseReadingLock(now)
        rescueVisible = false
        deliverMineStored(
            r,
            if (lang == prefs.targetLang) "복구 문장" else "복구 문장 · ${UiPolicy.langLabel(lang)}",
            now,
            "복구 문장을 보여 드려요 — 소리내어 읽어 보세요"
        )
    }

    // ── v1.4 #15 되묻기 질문 보내기 ─────────────────────────────────

    fun sendFollowUp(index: Int) {
        val opt = followUps.getOrNull(index) ?: return
        if (!sessionActive) startSession()
        if (pendingRequest) return
        val now = System.currentTimeMillis()
        val lang = activeTargetLang()
        val r = TranslationResult(
            requestId = "follow-$now-$index",
            direction = Direction.KO_TO_TARGET,
            translationKo = opt.meaningKo.ifBlank { opt.text },
            targetText = opt.text,
            pronunciationHangul = opt.pronunciation,
            confidence = 1.0,
            model = prefs.modelId,
            engine = lastResult?.engine ?: TranslationResult.ENGINE_GEMINI
        )
        cancelLockTimeout(); cancelDisplayDone(); cancelAutoContinue()
        clearPendingRepliesOnGlasses()
        echoGuard.releaseReadingLock(now)
        deliverMineStored(
            r,
            if (lang == prefs.targetLang) "되묻기 질문" else "되묻기 질문 · ${UiPolicy.langLabel(lang)}",
            now,
            "되묻기 질문을 보여 드려요 — 소리내어 읽어 보세요"
        )
    }

    // ── v1.4 #16 최근 요점 (메모리 최근 6턴 · 저장 안 함) ──────────────

    fun generateQuickGist() {
        if (gistBusy) return
        if (pendingReplies != null || turnMachine.state == TurnState.REPLY_WAIT) {
            notice = "답장을 고르는 중에는 최근 요점을 만들 수 없어요"
            notifyListeners(); return
        }
        val turns = synchronized(recentTurns) { recentTurns.toList() }
        val transcript = QuickGistPolicy.buildTranscript(turns)
        if (transcript.isBlank()) {
            notice = "요약할 대화가 아직 없어요"
            notifyListeners(); return
        }
        val apiKey = prefs.geminiApiKey
        if (apiKey.isBlank()) {
            notice = "API 키를 입력해야 최근 요점을 만들 수 있어요"
            notifyListeners(); return
        }
        if (!repository.isOnline()) {
            notice = "인터넷이 없어 최근 요점을 건너뛰었어요"
            notifyListeners(); return
        }
        val model = prefs.modelId
        gistBusy = true
        notice = "최근 요점을 정리하는 중이에요…"
        notifyListeners()
        val gen = sessionGen
        Thread {
            val call = runCatching {
                GeminiClient(apiKey, model, idempotency).callRaw(QuickGistPolicy.buildBody(transcript, model), readTimeoutMs = 15_000, isCancelled = { !sessionActive || !sessionGeneration.isCurrent(gen) })
            }.getOrElse { e ->
                GeminiClient.RawResult(false, errorKind = FallbackPolicy.KIND_SERVER, message = e.message ?: "요청 실패")
            }
            main.post {
                gistBusy = false
                // v1.7.1-SESSION-GEN-GUARD-01: 세션 종료·새 세션 뒤 늦은 응답은 버린다(최근 요점은 저장 안 함·세션 전용)
                if (!sessionActive || !sessionGeneration.isCurrent(gen)) { notifyListeners(); return@post }
                val now = System.currentTimeMillis()
                val gist = if (call.ok) QuickGistPolicy.parseResponse(call.text, now, model) else null
                if (gist != null) {
                    quickGist = gist
                    val outText = gist.situation + gist.targetWants + gist.myReply
                    usageTracker.record(
                        now, model,
                        UsageMeter.estimateInputTokens(0.0, QuickGistPolicy.SYSTEM_PROMPT.length + transcript.length, 0),
                        UsageMeter.estimateOutputTokens(outText)
                    )
                    prefs.saveUsage(usageTracker.usage)
                    notice = "최근 요점을 정리했어요 — 저장하지 않아요"
                    lastError = ""
                } else {
                    notice = if (call.ok) "최근 요점을 해석하지 못했어요"
                    else "최근 요점을 만들지 못했어요 (${call.message.ifBlank { "네트워크 오류" }})"
                }
                notifyListeners()
            }
        }.start()
    }

    fun clearQuickGist() {
        quickGist = null
        notifyListeners()
    }

    // ── v1.4 #17 준비 메모 ───────────────────────────────────────────

    /** 준비 메모 설정 — `save=true` 일 때만 기기 로컬에 남긴다(기본 비저장 · 세션 종료 시 초기화) */
    fun setPrepNote(text: String, save: Boolean) {
        val clean = PrepNotes.normalize(text)
        prepNote = clean
        if (save) {
            prefs.prepNote = clean
            prefs.prepNotePersist = true
        } else {
            prefs.clearPrepNote()
        }
        notifyListeners()
    }

    fun clearPrepNote() {
        prepNote = ""
        prefs.clearPrepNote()
        notifyListeners()
    }

    // ── v1.4 #20 상대 안내 카드 ────────────────────────────────────

    fun dismissPartnerNotice() {
        if (partnerNoticePending) {
            partnerNoticePending = false
            notifyListeners()
        }
    }

    // ── v1.4 #22 배터리 절약 + 눈 피로 방지: 20분 휴식 배지 ────────

    private fun cancelRestTimer() {
        restGen++
        restTask?.let { main.removeCallbacks(it) }
        restTask = null
    }

    /** 20분마다 짧은 배지 1회 — 세션은 끊지 않는다 */
    private fun scheduleRestTimer() {
        cancelRestTimer()
        if (!prefs.ecoMode) return
        val gen = restGen
        val task = Runnable {
            if (gen != restGen) return@Runnable
            if (!sessionActive) return@Runnable
            if (prefs.ecoMode) {
                restBadgeFlip = true
                sendStatus()
                restBadgeFlip = false
                notifyListeners()
            }
            scheduleRestTimer()
        }
        restTask = task
        main.postDelayed(task, EcoModePolicy.REST_INTERVAL_MS)
    }

    /** 설정에서 배터리 절약 + 눈 피로 방지 모드를 켜고 끌 때 */
    fun onEcoSettingChanged() {
        if (prefs.ecoMode && sessionActive) scheduleRestTimer() else cancelRestTimer()
        sendStatus()
        notifyListeners()
    }

    // ── v1.4 #21 무음 자동 일시정지 ─────────────────────────────────

    private fun touchActivity() { lastActivityAtMs = System.currentTimeMillis() }

    private fun enterIdlePause() {
        if (idlePaused || !sessionActive) return
        idlePaused = true
        notice = IdlePausePolicy.PAUSED_LINE
        updateGlassesMicRequest()
        sendStatus()
        TranslatorService.instance?.refreshNotification()
        notifyListeners()
    }

    /** 안경 1탭 · 폰 버튼 · 소리 감지 → 즉시 재개 */
    fun resumeFromIdle() {
        if (!idlePaused) return
        idlePaused = false
        notice = ""
        touchActivity()
        updateGlassesMicRequest()
        sendStatus()
        TranslatorService.instance?.refreshNotification()
        notifyListeners()
    }

    /** 5초 주기 점검 — 무음이 설정 시간(1분/3분)을 넘으면 대기로 들어간다 */
    private fun checkIdlePause() {
        if (!sessionActive || idlePaused || pendingRequest) return
        val now = System.currentTimeMillis()
        val idleMs = now - (if (lastActivityAtMs > 0L) lastActivityAtMs else now)
        val should = IdlePausePolicy.shouldPause(
            mode = prefs.idlePauseMode,
            sessionActive = sessionActive,
            idleMs = idleMs,
            pendingRequest = pendingRequest,
            ttsPlaying = echoGuard.ttsPlaying,
            callActive = echoGuard.callActive,
            readingLocked = echoGuard.isReadingLocked(now),
            replyWaiting = pendingReplies != null || turnMachine.state == TurnState.REPLY_WAIT,
            noticeShowing = false
        )
        if (should) enterIdlePause()
    }

    // ── v1.3 ⑧ 안경 글자 크기 설정 변경 ─────────────────────────────────

    /** 설정에서 글자 크기를 바꾸면 지금 보이는 자막과 페이지를 새 크기·줄 수로 다시 보낸다 */
    fun onFontSettingChanged() {
        val key = prefs.fontSizeKey
        val lines = Prefs.linesForFontKey(key)
        pendingPages = pendingPages.map { it.copy(fontSize = key, maxLines = lines) }
        val sub = lastSubtitle
        if (sub != null) {
            val updated = sub.copy(fontSize = key, maxLines = lines)
            lastSubtitle = updated
            glassesLink?.broadcast(TranslatorCodec.encodeSubtitle(updated))
        }
        notifyListeners()
    }

    // ── v1.3 ①/② 답장 음성 선택 · [직접 말하기] ─────────────────────────

    /** 지금 답장 음성을 들어야 하는 상태인가 — REPLY_WAIT 또는 `[내 차례]` 직접 답변 대기 */
    fun isReplyVoiceListening(): Boolean =
        turnMachine.state == TurnState.REPLY_WAIT || (directReplyMode && turnMachine.state == TurnState.LISTEN_ME)

    /**
     * 답장 대기 중 들어온 음성 — 기기 음성인식(한국어)으로 전사해
     *  ① 추천 답변 외국어 원문·한글 발음·한국어 해석·번호 호칭과 매칭되면 자동 선택,
     *  ② 매칭되지 않는 한국어 발화는 `[직접 말하기]` 한국어 답변으로 번역해 3번째 칸에 보여 주고,
     *  ③ `[직접 말하기]` 카드가 보이는 중에는 표시된 한글 발음을 따라 읽으면 `✓ 완료` 처리한다.
     */
    private fun handleReplyVoice(pcm: ByteArray, sampleRate: Int) {
        val rm = pendingReplies ?: return
        val stage = replyStage
        // v1.7-REPLY-VOICE-MIC-GUARD-01: 폰 AudioRecord(마이크 루프)와 SpeechRecognizer 가 같은 마이크를 동시에 열지 않게
        //  STT 동안 폰 마이크 루프를 잠시 풀고(suspendPhoneMic), 결과가 오면 바로 돌려준다(resumePhoneMic)
        suspendReplyVoicePhoneMic()
        // STT 제한 시간을 남은 답장 대기 시간(10→0)에 맞춘다 — 대기 시간이 끝난 뒤 결과가 와서 안경이 꺼진 채 동작하지 않게
        // v1.7.1-REPLY-MIC-RESUME-FIX-01: 이미 기한이 지났으면 짧게(1.5초)만 더 듣는다 — 기한 뒤 10초를 다시 기다리지 않는다
        val remain = replyDeadlineMs - System.currentTimeMillis()
        val remainMs = if (remain <= 0L) 1_500L else remain.coerceIn(1_500L, REPLY_WAIT_MS)
        OfflineSpeechRecognizer.recognize(appContext, "ko", timeoutMs = remainMs) { text, err ->
            main.post {
                // v1.7.1-REPLY-MIC-RESUME-FIX-01: 상태와 상관없이 먼저 폰 마이크를 반드시 되살린다
                //  (그 사이 10초 만료·답장 선택·안경 1탭이 먼저 와도 세션 재시작까지 먹통이 되지 않게)
                resumeReplyVoicePhoneMic()
                if (!sessionActive || pendingReplies !== rm || !isReplyVoiceListening()) return@post
                val heard = text?.trim().orEmpty()
                if (stage == ReplyVoiceStage.CUSTOM_READ) {
                    val custom = rm.customOption
                    val idx = rm.options.indexOfFirst { it.isCustom }
                    if (custom != null && idx >= 0 && heard.isNotBlank() && ReplyVoiceMatcher.matchesCustomCompletion(heard, custom)) {
                        // v1.6: 직접 발음으로 완료 → 상대방 차례로 자동 전환(짧은 지연 뒤)
                        pickReplyWith(idx, byVoice = true, byReading = true)
                    } else {
                        notice = if (heard.isBlank()) "발음이 잘 안 들렸어요 — 다시 읽거나 스피커 버튼으로 들려주세요"
                        else "발음이 조금 달라요 — 다시 읽거나 스피커 버튼으로 들려주세요"
                        rescheduleReplyRemaining()
                        notifyListeners()
                    }
                    return@post
                }
                // CHOOSING
                if (heard.isNotBlank()) {
                    replySttFails = 0
                    when (val verdict = ReplyVoiceMatcher.judgeReply(heard, rm.options)) {
                        is ReplyVoiceMatcher.ReplyVerdict.Picked -> {
                            pickReplyWith(verdict.index, byVoice = true)
                            return@post
                        }
                        is ReplyVoiceMatcher.ReplyVerdict.Ambiguous -> {
                            notice = "비슷한 답장이 두 개예요 — 번호를 다시 말하거나 폰에서 골라 주세요"
                            rescheduleReplyRemaining()
                            notifyListeners()
                            return@post
                        }
                        is ReplyVoiceMatcher.ReplyVerdict.NoMatch -> { /* 아래로 — 한국어 직접 답변으로 시도 */ }
                    }
                    if (looksKorean(heard)) {
                        submitCustomReplyText(heard)
                        return@post
                    }
                    // v1.7.2-REPLY-WAIT-OTHER-CONTINUE-01: 한국어 음절 없는 외국어 이어 말 — 답장 대기를 닫고 상대 말 번역으로 전환
                    continueOtherFromReply(pcm, sampleRate)
                    return@post
                }
                // 음성인식이 비었을 때 — v1.7: 곧바로 오디오 직접 번역으로 넘기지 않고 1회 확인·재시도
                if (replySttFails < 1) {
                    replySttFails++
                    notice = "잘 안 들렸어요 — 한 번 더 말해 주세요 (또는 폰에서 골라 주세요)"
                    rescheduleReplyRemaining()
                    notifyListeners()
                    return@post
                }
                replySttFails = 0
                // 두 번째도 비었을 때만 — 들은 소리를 그대로 한국어 직접 답변으로 번역해 본다
                submitCustomReplyAudio(pcm, sampleRate)
            }
        }
    }

    /** v1.7: 답장 음성 인식 동안 폰 마이크 루프만 잠시 해제(안경 직접 녹음 경로면 그대로 둔다) */
    private fun suspendReplyVoicePhoneMic() {
        try {
            if (!prefs.micPath.usesGlassesMic) TranslatorService.instance?.suspendPhoneMic()
        } catch (_: Exception) {}
    }

    /**
     * v1.7-REPLY-VOICE-MIC-GUARD-01 / v1.7.1-REPLY-MIC-RESUME-FIX-01: 음성 인식이 끝나면 폰 마이크 루프를 **항상** 다시 연다.
     *  이전에는 `isReplyVoiceListening()` 이 false 면(타임아웃·답장 선택·안경 1탭이 먼저 처리돼 REPLY_WAIT 를 벗어나면)
     *  resumePhoneMic 을 건너뛰어 세션을 다시 시작하기 전까지 폰 마이크가 죽어 있었다.
     *  지금은 세션이 살아 있는 한 무조건 되살리고, 루프 안의 micAllowed 게이트가 상태에 맞게 듣는다.
     */
    private fun resumeReplyVoicePhoneMic() {
        try {
            if (prefs.micPath.usesGlassesMic) return
            if (sessionActive && !feedbackMicActive) {
                TranslatorService.instance?.resumePhoneMic()
            }
        } catch (_: Exception) {}
    }

    private fun looksKorean(text: String): Boolean = text.count { it.code in 0xAC00..0xD7A3 } >= 2

    /** v1.7.2-REPLY-WAIT-OTHER-CONTINUE-01: 답장 대기 중 외국인이 이어 말하면 답장 대기 해제 후 상대 말로 번역한다 */
    private fun continueOtherFromReply(pcm: ByteArray, sampleRate: Int) {
        clearPendingRepliesOnGlasses()
        cancelReplyTimeout()
        cancelLockTimeout()
        cancelDisplayDone()
        echoGuard.releaseReadingLock(System.currentTimeMillis())
        turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)
        notice = "외국어로 이어 말하는 것 같아요 — 상대 말로 번역합니다"
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
        if (pcm.size >= PcmAudio.BYTES_PER_MS * 250) {
            startUtterance("other", pcm, sampleRate, 0)
        }
    }

    private fun submitCustomReplyText(text: String) {
        if (pendingRequest) return
        pendingRequest = true
        val now = System.currentTimeMillis()
        lastRequestAtMs = now
        val context = synchronized(recentTurns) { recentTurns.toList().takeLast(GeminiProtocol.MAX_CONTEXT_TURNS) }
        val gen = sessionGen
        repository.translate(
            directionKey = Direction.KO_TO_TARGET.key,
            textInput = text,
            contextTurns = context,
            nowMs = now,
            autoLang = prefs.autoLangMode,
            autoDetectedLang = autoDetectedLang,
            prepNote = effectivePrepNote(),
            offlinePackReady = hasOfflinePack(activeTargetLang()),
            isCancelled = { !sessionActive || !sessionGeneration.isCurrent(gen) }
        ) { outcome -> main.post { handleCustomReplyOutcome(outcome, gen) } }
        sendStatus(); notifyListeners()
    }

    private fun submitCustomReplyAudio(pcm: ByteArray, sampleRate: Int) {
        if (pendingRequest) return
        pendingRequest = true
        val now = System.currentTimeMillis()
        lastRequestAtMs = now
        pendingUtteranceMs = (pcm.size / (sampleRate * 2.0) * 1000.0).toLong()
        val context = synchronized(recentTurns) { recentTurns.toList().takeLast(GeminiProtocol.MAX_CONTEXT_TURNS) }
        val gen = sessionGen
        repository.translate(
            directionKey = Direction.KO_TO_TARGET.key,
            audioPcm = pcm,
            audioSec = pcm.size / (sampleRate * 2.0),
            contextTurns = context,
            nowMs = now,
            autoLang = prefs.autoLangMode,
            autoDetectedLang = autoDetectedLang,
            prepNote = effectivePrepNote(),
            offlinePackReady = hasOfflinePack(activeTargetLang()),
            isCancelled = { !sessionActive || !sessionGeneration.isCurrent(gen) }
        ) { outcome -> main.post { handleCustomReplyOutcome(outcome, gen) } }
        sendStatus(); notifyListeners()
    }

    /** `[직접 말하기]` 한국어 답변 번역 결과 — 추천 답변 2건 아래 3번째 칸으로 붙이고 발음 완료를 기다린다 */
    private fun handleCustomReplyOutcome(outcome: TranslatorRepository.Outcome, gen: Int = sessionGen) {
        // v1.7.1-SESSION-GEN-GUARD-01: 세션 종료·새 세션 뒤 늦은 응답은 버린다
        if (!sessionActive || !sessionGeneration.isCurrent(gen)) return
        if (outcome.errorKind == FallbackPolicy.KIND_CANCELLED) return
        pendingRequest = false
        val r = outcome.result
        val rm = pendingReplies
        if (r == null || rm == null) {
            lastError = outcome.notice.ifBlank { "직접 답변을 번역하지 못했어요 — 다시 말해 주세요" }
            notice = ""
            directReplyMode = false
            replyStage = ReplyVoiceStage.NONE
            sendStatus(lastError.take(44))
            notifyListeners()
            return
        }
        val custom = ReplyOption(
            text = r.targetText.trim(),
            pronunciation = HangulPronunciation.normalize(r.pronunciationHangul),
            meaningKo = r.translationKo.trim(),
            kind = ReplyOption.KIND_CUSTOM
        )
        if (custom.text.isBlank() && custom.meaningKo.isBlank()) {
            lastError = "직접 답변을 번역하지 못했어요 — 다시 말해 주세요"
            notifyListeners()
            return
        }
        lastError = ""
        val recs = rm.options.filter { !it.isCustom }.take(2)
        val options = recs + custom
        val customIdx = options.size - 1
        val now = System.currentTimeMillis()
        val next = ReplyMessage(id = rm.id, options = options, selected = customIdx, turn = "me", sentAtMillis = now)
        pendingReplies = next
        directReplyMode = false
        replyStage = ReplyVoiceStage.CUSTOM_READ
        echoGuard.releaseReadingLock(now)
        cancelDisplayDone()
        turnMachine.handle(TurnEvent.CUSTOM_REPLY_SHOW)
        glassesLink?.broadcast(TranslatorCodec.encodeReply(next))
        lastResult = r
        lastResultAt = now
        notice = "한국어 답변을 번역했어요 — 안경의 한글 발음을 읽거나 스피커 버튼을 누르면 상대 차례로 넘어가요"
        // v1.6-AUTO-TURN-HANDOFF-10S-01: 상대 말이 끝난 뒤 최대 10초 안에서 남은 시간만 기다린다(새 카드에 최소 3초)
        val remain = (replyDeadlineMs - now).coerceIn(3_000L, CUSTOM_REPLY_WAIT_MS)
        scheduleReplyTimeout(remain)
        if (prefs.ttsOn) {
            val ttsText = custom.pronunciation.ifBlank { custom.text }
            if (ttsText.isNotBlank()) {
                // v1.7.2-DIRECT-SPEAK-TTS-LANG-01: [직접 말하기] TTS 가 한국어 음성이 아니라 현지어 lang 으로 읽는다
                TranslatorService.speak(
                    appContext, ttsText,
                    rate = ttsRate(),
                    lang = activeTargetLang(),
                    pitch = TtsVoice.pitch(prefs.ttsVoice),
                    fallbackText = custom.pronunciation
                )
            }
        }
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    // ── 2지선다 답장 제안 선택 ─────────────────────────────────────────

    /** 안경 1탭(`tap kind="pick"`) 또는 폰 카드 버튼에서 답장 제안을 고른다 */
    fun pickReply(index: Int) {
        pickReplyWith(index, byVoice = false)
    }

    /** v1.3: 선택 확정 → 안경에 `✓ 선택 완료`/`✓ 완료` 를 먼저 보여 주고, 잠깐 뒤 발음 자막으로 넘긴다
     *  v1.6-REPLY-SPEAKER-TTS-01 / AUTO-TURN-HANDOFF-10S-01:
     *   · `bySpeaker`(스피커 버튼) 또는 `byVoice`(1·2번 음성 선택) → 현지어 답변 TTS 재생 → 끝나면 0.4초 에코 가드 뒤 상대방 차례
     *   · `byReading`(직접 말하기 발음을 따라 읽어 완료) → 상대가 이미 들었으므로 0.4초 뒤 상대방 차례
     *   · 폰 버튼 수동 탭(byVoice=false, bySpeaker=false)은 기존처럼 읽기 잠금 뒤 상대 차례 */
    private fun pickReplyWith(index: Int, byVoice: Boolean, bySpeaker: Boolean = false, byReading: Boolean = false) {
        val rm = pendingReplies ?: return
        if (rm.picked >= 0) return
        val opt = rm.options.getOrNull(index) ?: rm.options.firstOrNull() ?: return
        if (!sessionActive) return
        val now = System.currentTimeMillis()
        cancelLockTimeout()
        cancelDisplayDone()
        cancelAutoContinue()
        cancelReplyTimeout()
        pendingReplies = null
        replyStage = ReplyVoiceStage.NONE
        directReplyMode = false
        replySttFails = 0
        // ✓ 선택 완료 피드백을 먼저 보낸다 — 자막이 오면 안경이 답장 블록을 내린다
        glassesLink?.broadcast(TranslatorCodec.encodeReply(rm.copy(selected = index, picked = index)))
        echoGuard.releaseReadingLock(now)
        if (turnMachine.state == TurnState.LISTEN_ME || turnMachine.state == TurnState.LISTEN_OTHER || turnMachine.state == TurnState.TRANSLATING) {
            // `[내 차례]`로 열어 말한 경우 — 내 말 결과(SHOW_MINE)로 전이
            turnMachine.handle(TurnEvent.TAP_ME)
            turnMachine.handle(TurnEvent.RESULT_MINE)
        } else {
            turnMachine.handle(TurnEvent.REPLY_PICK) // SHOW_OTHER/REPLY_WAIT → SHOW_MINE
        }
        // v1.7-AUTOLANG-REPLY-TTS-01: 자동 감지 모드에서도 감지된 언어(activeTargetLang)로 답장 TTS·뱃지
        val lang = activeTargetLang()
        val prevEngine = lastResult?.engine ?: TranslationResult.ENGINE_GEMINI
        val pron = HangulPronunciation.normalize(opt.pronunciation)
        val isCustom = opt.isCustom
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
        val autoHandoff = byVoice || bySpeaker
        notice = when {
            autoHandoff && isCustom -> "발음 확인 완료 — 현지어로 들려주고 상대 차례로 넘어가요"
            autoHandoff && bySpeaker -> "답장 #${index + 1} 현지어 답변 — 다 들으면 상대 차례로 넘어가요"
            autoHandoff -> "발음으로 선택했어요 — 현지어로 들려주고 상대 차례로 넘어가요"
            isCustom -> "직접 말하기 선택 — 소리내어 읽어 보세요"
            else -> "답장 #${index + 1} 선택 — 소리내어 읽어 보세요"
        }
        synchronized(recentTurns) {
            recentTurns.addLast(ContextTurn("me", r.translationKo.take(200)))
            while (recentTurns.size > GeminiProtocol.MAX_CONTEXT_TURNS) recentTurns.removeFirst()
        }
        addBubble("me", r.translationKo, r.targetText, now)
        followUps = emptyList()
        val mainRaw = HangulPronunciation.forHud(r.targetText, r.pronunciationHangul)
            .ifBlank { r.targetText.ifBlank { r.translationKo } }
        val badge = SafetyPolicy.badge(
            UiPolicy.myBadge(lang) + " · " + if (isCustom) "직접 말하기" else "답장 선택",
            r.translationKo + " " + r.targetText, ""
        )
        val stateText = if (isCustom) "직접 답변 · 읽는 중 — 1탭 = 다음" else "답장 선택 · 읽는 중 — 1탭 = 다음"
        val urgent = HangulPronunciation.isUrgent(r.translationKo) || HangulPronunciation.isUrgent(r.targetText)
        val pages = buildPages(r, mainRaw, badge, stateText, urgent, now)
        pendingPages = pages
        pageIndex = 0
        appendSessionLog(r, isMine = true, lang = lang, now = now)
        saveRecentResult(r, badge, now)
        if (autoHandoff) {
            // v1.6: 읽기 잠금 대신 현지어 TTS(또는 직접 발음 완료) → 0.4초 에코 가드 뒤 상대방 차례로 자동 전환
            val speakText = TtsVoice.textForMine(r.targetText, r.pronunciationHangul)
            if (!byReading && speakText.isNotBlank()) {
                replyHandoffPending = true
                val started = TranslatorService.speak(
                    appContext, speakText,
                    rate = ttsRate(),
                    lang = lang,
                    pitch = TtsVoice.pitch(prefs.ttsVoice),
                    fallbackText = r.pronunciationHangul,
                    force = true
                )
                if (!started) {
                    replyHandoffPending = false
                    scheduleReplyHandoff(REPLY_HANDOFF_ECHO_GUARD_MS, noticeAfter = "현지어 답변을 재생하지 못해 상대 차례로 넘어갔어요")
                } else {
                    scheduleHandoffWatchdog(speakText)
                }
            } else {
                scheduleReplyHandoff(
                    REPLY_HANDOFF_ECHO_GUARD_MS,
                    noticeAfter = if (byReading) "발음 확인 완료 — 상대 차례로 넘어갔어요" else ""
                )
            }
        } else {
            echoGuard.onPronunciationShown(now, mainRaw)
            scheduleLockTimeout(ListenRangePolicy.capReadingLockMs(HangulPronunciation.readingLockMs(mainRaw)))
            if (prefs.ttsOn) {
                val ttsText = TtsVoice.textForMine(r.targetText, r.pronunciationHangul)
                if (ttsText.isNotBlank()) {
                    TranslatorService.speak(
                        appContext, ttsText,
                        rate = ttsRate(),
                        lang = lang,
                        pitch = TtsVoice.pitch(prefs.ttsVoice),
                        fallbackText = r.pronunciationHangul
                    )
                }
            }
        }
        // ✓ 피드백을 잠깐 보여 준 뒤 자막 전송
        val gen = ++pickFeedbackGen
        main.postDelayed({
            if (gen != pickFeedbackGen) return@postDelayed
            if (!sessionActive || lastResult !== r || turnMachine.state != TurnState.SHOW_MINE) return@postDelayed
            pages.firstOrNull()?.let {
                lastSubtitle = it
                glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(it))
            }
            updateGlassesMicRequest()
            sendStatus()
            notifyListeners()
        }, PICK_FEEDBACK_MS)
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
                glassesSeq.reset()
                glassesContinuing = false; glassesPartIndex = 0
                glassesPreroll.clear(); glassesVoicedMs = 0; glassesSegmentRms.clear(); glassesFlatNoise = false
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
                    maxLines = Prefs.linesForFontKey(prefs.fontSizeKey),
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
        touchActivity()
        // v1.4 #21: 무음 대기 중 1탭 = 재개만(턴 전환·선택 없음)
        if (idlePaused) {
            resumeFromIdle()
            return
        }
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
                    // v1.7-REPLY-WAIT-PAGE-KEEP-01: 답장 대기 중 페이지를 넘겨도 답장 제안 3개를 그대로 다시 보낸다
                    pendingReplies?.let { rm ->
                        glassesLink?.broadcast(TranslatorCodec.encodeReply(rm.copy(selected = rm.selected)))
                    }
                    notifyListeners()
                    return
                }
                // 다음 페이지가 없으면 읽기 잠금 해제·재개로 본다
            }
            TapMessage.KIND_CONFIRM -> {
                confirmStripSilently()
                sendStatus()
                notifyListeners()
                return
            }
            // v1.6-REPLY-SPEAKER-TTS-01: 답장 항목 스피커 버튼 — 현지어 답변 TTS 재생 + 상대 차례 자동 전환
            TapMessage.KIND_SPEAK -> {
                speakReplyOption(if (index >= 0) index else 0)
                return
            }
            // v1.3 #4 + v1.6-GLASSES-TAP-SWAP: 안경테 원터치 = 나 ↔ 상대 화자 즉시 전환
            //  · 답장 대기(10→0 카운트) 중이면 곧바로 상대방 차례로 (10초를 기다리지 않는다)
            TapMessage.KIND_TOGGLE -> {
                confirmStripSilently()
                if (turnMachine.state == TurnState.REPLY_WAIT || (pendingReplies != null && isReplyVoiceListening())) {
                    swapToOtherNow()
                } else {
                    toggleTurn()
                }
                return
            }
            // v1.3 #4: 답장 표시 중 길게 누르기 = 내 턴(직접 말하기) 열기
            TapMessage.KIND_ME -> {
                chooseMe()
                return
            }
            TapMessage.KIND_OTHER -> {
                chooseOther()
                return
            }
        }
        // 재개 — 읽는 동안 마이크 잠금을 즉시 풀고
        // v1.7.4-TTS-LOCKED-TIMER-STUCK-01: TTS 재생(LOCKED) 중 탭으로 표시 타이머를 지우면 TTS 뒤 고착 — 타이머는 유지
        if (turnMachine.state != TurnState.LOCKED) {
            cancelLockTimeout()
            cancelDisplayDone()
        }
        val wasReplyWait = turnMachine.state == TurnState.REPLY_WAIT
        val wasListening = turnMachine.state == TurnState.LISTEN_ME || turnMachine.state == TurnState.LISTEN_OTHER
        if (!wasListening) clearPendingRepliesOnGlasses()
        echoGuard.releaseReadingLock(now)
        if (sessionActive && (turnMachine.state == TurnState.SHOW_MINE || turnMachine.state == TurnState.SHOW_OTHER ||
                turnMachine.state == TurnState.REPLY_WAIT || turnMachine.state == TurnState.LOCKED ||
                turnMachine.state == TurnState.LISTEN_ME || turnMachine.state == TurnState.LISTEN_OTHER)) {
            turnMachine.handle(TurnEvent.GLASSES_TAP)
            if (wasReplyWait) clearPendingRepliesOnGlasses()
        } else if (!sessionActive) {
            startSession()
        }
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    /** 키 스트립을 확인 처리한다 — 안경 1탭 전환 때 이전 턴 숫자를 함께 지운다 */
    private fun confirmStripSilently() {
        retainedStrip = KeyStripPolicy.retain(retainedStrip, KeyStrip(), confirmed = true)
        stripText = ""
        lastSubtitle = lastSubtitle?.copy(strip = "")
    }

    private fun clearPendingRepliesOnGlasses() {
        pendingReplies = null
        replyStage = ReplyVoiceStage.NONE
        directReplyMode = false
        replySttFails = 0
        cancelReplyTimeout()
        cancelReplyHandoff()
        glassesLink?.broadcast(TranslatorCodec.encodeClearReply())
    }

    // ── 안경 직접 녹음 (16kHz 모노 PCM 조각) ───────────────────────────

    private fun handleGlassesMicChunk(chunk: MicChunk?) {
        if (chunk == null) return
        if (!sessionActive || !prefs.micPath.usesGlassesMic) return
        // v1.8 S2-T01/T02: 안경 직접 녹음 VAD·청커를 현재 듣기 범위·대상 언어 설정으로 맞춘다
        rebuildGlassesPolicy()
        val now = System.currentTimeMillis()
        // v1.7.1-CHUNK-DROP-FIX-01 / UTTERANCE-QUEUE-FIX-01: 분할한 같은 발화의 뒷조각·번역 중 다음 발화를 버리지 않는다
        val baseAllowed = !feedbackMicActive && !idlePaused &&
            (echoGuard.canOpenMic(now) || (!echoGuard.ttsPlaying && !echoGuard.callActive && echoGuard.isReadingLocked(now)))
        val normalMic = baseAllowed && turnMachine.micShouldBeOpen() && !pendingRequest
        val translatingMic = baseAllowed && pendingRequest && turnMachine.state == TurnState.TRANSLATING
        // v1.8 S2-T01: 번역 중 시작한 다음 발화는 결과가 먼저 와도 끝까지 받는다(폰 경로와 동일)
        if (MicCapturePolicy.shouldArm(translatingMic, glassesVad.speaking, glassesBuffer != null)) glassesArmedWhileTranslating = true
        val armedMic = baseAllowed && MicCapturePolicy.shouldKeep(glassesArmedWhileTranslating, glassesVad.speaking, glassesBuffer != null)
        val continuingMic = baseAllowed && glassesContinuing && glassesVad.speaking && glassesBuffer != null
        if (!(normalMic || translatingMic || continuingMic || armedMic)) {
            glassesBuffer = null
            glassesVad.reset()
            glassesChunker.reset()
            glassesContinuing = false
            glassesPartIndex = 0
            glassesArmedWhileTranslating = false
            glassesPreroll.clear()
            glassesVoicedMs = 0
            glassesSegmentRms.clear()
            glassesFlatNoise = false
            return
        }
        // v1.7.2-GLASSES-SEQ-RESYNC-P0-01: SPP 1조각 누락으로 이후 소리를 영구 드롭하지 않는다 —
        //  갭 감지 즉시 expected = seq + 1 로 재동기화(버퍼만 정리하고 계속 수신)
        when (glassesSeq.accept(chunk.seq)) {
            GlassesSeqTracker.Decision.WAIT_START -> return
            GlassesSeqTracker.Decision.DROP_DUPLICATE -> return
            GlassesSeqTracker.Decision.RESYNC -> {
                glassesBuffer = null
                glassesVad.reset()
                glassesChunker.reset()
                glassesContinuing = false
                glassesPartIndex = 0
                glassesPreroll.clear()
                glassesVoicedMs = 0
                glassesSegmentRms.clear()
                glassesFlatNoise = false
            }
            GlassesSeqTracker.Decision.ACCEPT -> {}
        }

        val rawPcm = try { Base64.decode(chunk.data, Base64.DEFAULT) } catch (_: Exception) { return }
        if (rawPcm.isEmpty()) return
        var buf = glassesBuffer
        if (buf == null) {
            buf = ByteArrayOutputStream()
            glassesBuffer = buf
            glassesVad.reset()
            glassesTurn = turnMachine.turn
        }
        val frameMs = (rawPcm.size / PcmAudio.BYTES_PER_MS).coerceAtLeast(10)
        val rawRms = PcmAudio.rms(rawPcm)
        // v1.7.4-SOFT-VOICE-GAIN-THRESHOLD-01: 안경 직접 녹음도 소프트 게인 도메인 하나로 VAD·전송을 계산
        val gain = SoftGainPolicy.gainFor(glassesRawNoise)
        val pcm = SoftGainPolicy.applyGain(rawPcm, 0, rawPcm.size, gain)
        // v1.8-GEMINI-LIVE-TRANSLATE-WS-01: 안경 마이크 PCM 도 Live 세션으로 바로 올린다
        feedLiveAudio(pcm, 0, pcm.size)
        val rms = PcmAudio.rms(pcm)
        glassesRawNoise = SoftGainPolicy.trackNoise(glassesRawNoise, rawRms, glassesVad.speaking)
        val event = glassesVad.onFrame(rms, frameMs)
        // v1.7.2-MIC-LEVEL-METER-AND-SOURCE-P0-01: 안경 직접 녹음 경로도 실제 수집 상태·음량·문턱 표시
        updateMicMeter(
            rms, glassesVad.currentThreshold(),
            MicMeterPolicy.captureState(
                sessionActive = sessionActive, idlePaused = idlePaused, feedbackMicActive = feedbackMicActive,
                micShouldBeOpen = turnMachine.micShouldBeOpen(), pendingRequest = pendingRequest,
                readingLocked = echoGuard.isReadingLocked(now), ttsPlaying = echoGuard.ttsPlaying, callActive = echoGuard.callActive,
                speaking = event == AdaptiveVadDetector.Event.SPEECH_START || glassesVad.speaking,
                rms = rms, threshold = glassesVad.currentThreshold(), translating = turnMachine.state == TurnState.TRANSLATING
            ),
            "안경",
            glassesVad.noiseFloor, glassesVad.maxNoiseFloor, glassesVad.thresholdCapped
        )
        if (glassesVad.speaking || event == AdaptiveVadDetector.Event.SPEECH_START) buf.write(pcm)
        when (event) {
            AdaptiveVadDetector.Event.SPEECH_START -> {
                glassesTurn = turnMachine.turn
                glassesBuffer = ByteArrayOutputStream()
                // v1.7.4: 디지털 무음 150ms 대신 실제 프리롤 300ms 를 앞에 붙인다
                val pre = glassesPreroll.snapshot()
                if (pre.isNotEmpty()) glassesBuffer!!.write(pre)
                glassesBuffer!!.write(pcm)
                glassesChunker.reset()
                glassesContinuing = false
                glassesPartIndex = 0
                glassesArmedWhileTranslating = false
                glassesVoicedMs = frameMs
                glassesSegmentRms.clear()
                glassesSegmentRms.add(rms)
                glassesFlatNoise = false
            }
            AdaptiveVadDetector.Event.UTTERANCE_END, AdaptiveVadDetector.Event.TOO_LONG -> {
                glassesChunker.reset()
                finishGlassesMic(force = false)
            }
            else -> if (glassesVad.speaking) {
                if (rms >= glassesVad.currentThreshold()) glassesVoicedMs += frameMs
                glassesSegmentRms.add(rms)
                if (glassesChunker.onFrame(rms, frameMs, glassesVad.currentThreshold(), inSilence = glassesVad.silenceMsNow > 0)) {
                    val verdict = NoisyEnvPolicy.analyze(glassesSegmentRms, frameMs)
                    if ((glassesPartIndex > 0 && glassesFlatNoise) || NoisyEnvPolicy.shouldDrop(verdict)) {
                        // v1.7.4-NOISY-ENV-SNR-GATE-01: 평탄 지속 소음 chunk 전송 차단 + 세션 적응 상한
                        glassesFlatNoise = true
                        if (verdict.isFlatNoise) glassesVad.applyFlatNoiseCeiling(verdict.meanRms)
                        notice = NoisyEnvPolicy.NOISY_NOTICE
                        notifyListenersMain()
                        glassesBuffer = ByteArrayOutputStream()
                        glassesVoicedMs = 0
                        glassesSegmentRms.clear()
                        glassesPartIndex++
                        glassesContinuing = true
                    } else {
                        val chunkBytes = buf.toByteArray()
                        glassesBuffer = ByteArrayOutputStream()
                        // v1.7.1: 같은 발화 안의 조각 번호를 넘기고, 뒷조각을 계속 듣는다
                        val part = glassesPartIndex++
                        glassesContinuing = true
                        if (chunkBytes.size >= PcmAudio.BYTES_PER_MS * 250) {
                            onUtteranceChunk(glassesTurn, chunkBytes, PcmAudio.DEFAULT_SAMPLE_RATE, part)
                        }
                        glassesVoicedMs = 0
                        glassesSegmentRms.clear()
                    }
                }
            }
        }
        glassesPreroll.push(pcm, 0, pcm.size, frameMs)
        if (chunk.final) finishGlassesMic(force = true)
    }

    private fun finishGlassesMic(force: Boolean) {
        val buf = glassesBuffer
        val bytes = buf?.toByteArray()
        val part = glassesPartIndex
        val voicedMs = glassesVoicedMs
        val flatNoise = glassesFlatNoise
        val seg = ArrayList(glassesSegmentRms)
        glassesBuffer = null
        glassesVad.reset()
        glassesChunker.reset()
        glassesSeqActive = false
        glassesSeq.reset()
        glassesContinuing = false
        glassesPartIndex = 0
        glassesVoicedMs = 0
        glassesSegmentRms.clear()
        glassesFlatNoise = false
        if (force && (bytes == null || bytes.isEmpty())) return
        // v1.8 S2-T01: mic_stop(강제 종료)으로 끝난 250~400ms 파편은 별도 발화로 번역하지 않는다
        if (MicStopFragmentPolicy.shouldDropFragment(force, voicedMs, 150)) return
        if (bytes != null && bytes.size >= PcmAudio.BYTES_PER_MS * 250) {
            val verdict = NoisyEnvPolicy.analyze(seg, 100)
            if (flatNoise || NoisyEnvPolicy.shouldDrop(verdict)) {
                if (verdict.isFlatNoise) glassesVad.applyFlatNoiseCeiling(verdict.meanRms)
                notice = NoisyEnvPolicy.NOISY_NOTICE
                notifyListenersMain()
                return
            }
            // v1.7.4-CHUNKER-TAIL-SILENCE-REQ-01: chunk 뒤 남은 침묵만 있는 final 은 보내지 않는다
            if (ChunkerTailPolicy.shouldSendFinal(voicedMs, part)) {
                onUtterance(glassesTurn, bytes, PcmAudio.DEFAULT_SAMPLE_RATE, part)
            }
        }
    }

    // ── 안경으로 상태 보내기 ───────────────────────────────────────────

    private fun buildStatusMessage(text: String = ""): StatusMessage {
        val now = System.currentTimeMillis()
        val micOpen = sessionActive && !idlePaused && !feedbackMicActive && turnMachine.micShouldBeOpen() && echoGuard.canOpenMic(now) && !pendingRequest
        return StatusMessage(
            text = if (idlePaused) IdlePausePolicy.PAUSED_LINE else text,
            count = if (replyCountdownSec > 0) replyCountdownSec else 0,
            message = "",
            connected = linkConnected(),
            batteryPercent = glassesBatteryFresh(),
            micOn = micOpen,
            turn = turnMachine.turn,
            locked = echoGuard.isReadingLocked(now) || turnMachine.state == TurnState.SHOW_MINE || turnMachine.state == TurnState.LOCKED,
            tone = TonePolicy.label(prefs.toneMode),
            night = prefs.nightMode,
            autoContinue = autoContinueArmed,
            earbudTts = prefs.ttsOn && TranslatorService.earbudReady,
            eco = prefs.ecoMode,
            rest = restBadgeFlip,
            idlePaused = idlePaused,
            outdoor = prefs.outdoorMode,
            bubble = true,
            quiet = prefs.quietMode,
            // v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01: 안경이 세션 중 조기 clear 레이스를 판단할 수 있게 세션 상태를 알린다
            sessionActive = sessionActive,
            // v1.8.7 ④: 안경 녹색 사각형 원인 비교용 진단 모드(끄기/진단 줄/검정 비트맵/밝은 패턴)
            diagMode = prefs.hudDiagMode
        )
    }

    fun sendStatus(text: String = "") {
        val msg = buildStatusMessage(text)
        lastStatus = msg
        glassesLink?.broadcast(TranslatorCodec.encodeStatus(msg))
        // v1.8.5 `LIVE-TARGET-LANG-BY-TURN-01`: 턴이 바뀌었으면 Live 대상 언어를 맞춘다(다르면 새 setup 재연결, 같으면 0회)
        syncLiveTargetWithTurn()
    }

    /** 안경 직접 녹음 경로일 때만 `mic_req` 를 켜고 끈다 (같은 값 반복 전송 방지) */
    fun updateGlassesMicRequest() {
        val service = TranslatorService.instance ?: return
        val now = System.currentTimeMillis()
        // v1.8 S2-T01: 번역 중(pendingRequest && TRANSLATING)에도 안경 마이크를 닫지 않는다 — 연속 발화를 이어 듣는다
        val want = sessionActive && !idlePaused && !feedbackMicActive && prefs.micPath.usesGlassesMic &&
            echoGuard.canOpenMic(now) && linkConnected() &&
            ((turnMachine.micShouldBeOpen() && !pendingRequest) || (pendingRequest && turnMachine.state == TurnState.TRANSLATING))
        if (want == glassesMicRequested) return
        glassesMicRequested = want
        lastMicRequestSentAt = now
        service.requestGlassesMic(want)
    }

    /** 잠금 시간이 끝나거나 TTS 가 끝났을 때 마이크를 다시 연다 */
    fun refreshMicState() {
        val now = System.currentTimeMillis()
        // v1.6: 답장 TTS 뒤 자동 화자 전환 대기 중이면 0.4초 에코 가드를 지나서 전환한다(여기서 먼저 열지 않는다)
        if (turnMachine.state == TurnState.SHOW_MINE && !echoGuard.isReadingLocked(now) && !echoGuard.ttsPlaying && !replyHandoffPending) {
            turnMachine.handle(TurnEvent.LOCK_TIMEOUT)
            clearPendingRepliesOnGlasses()
        }
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    // ── v1.6-VOICE-FEEDBACK-TAB-01: 음성제보 녹음 중 통역 마이크 일시 해제 ──────────

    /** `음성제보` 녹음이 시작될 때 — 통역 세션은 유지하고 폰 마이크 루프·안경 mic_req 만 잠시 멈춘다 */
    fun beginFeedbackMic() {
        if (feedbackMicActive) return
        feedbackMicActive = true
        try {
            if (sessionActive) TranslatorService.instance?.suspendPhoneMic()
        } catch (_: Exception) {}
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    /** `음성제보` 녹음이 끝나거나 취소되면 통역 마이크를 바로 돌려준다 */
    fun endFeedbackMic() {
        if (!feedbackMicActive) return
        feedbackMicActive = false
        try {
            if (sessionActive) TranslatorService.instance?.resumePhoneMic()
        } catch (_: Exception) {}
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    /** v1.6-REPLY-SPEAKER-TTS-01: 답장 항목 스피커 버튼 — 현지어 답변 TTS + 상대 차례 자동 전환 */
    fun speakReplyOption(index: Int) {
        val rm = pendingReplies
        if (rm != null && isReplyVoiceListening()) {
            if (index !in rm.options.indices) return
            pickReplyWith(index, byVoice = false, bySpeaker = true)
            return
        }
        // 이미 고른 답(내 말 카드)이 보이는 중이면 그 문장을 현지어로 다시 읽어 준다
        val r = lastResult
        if (r != null && r.direction == Direction.KO_TO_TARGET) {
            val lang = activeTargetLang()
            val ttsText = TtsVoice.textForMine(r.targetText, r.pronunciationHangul)
            if (ttsText.isBlank()) return
            val started = TranslatorService.speak(
                appContext, ttsText,
                rate = ttsRate(),
                lang = lang,
                pitch = TtsVoice.pitch(prefs.ttsVoice),
                fallbackText = r.pronunciationHangul,
                force = true
            )
            notice = if (started) "현지어 발음으로 읽어 드려요" else "현지어 음성을 재생하지 못했어요 — TTS 설정을 확인해 주세요"
            updateGlassesMicRequest()
            sendStatus()
            notifyListeners()
        }
    }

    /** v1.6-REPLY-SPEAKER-TTS-01: 폰 카드의 스피커 버튼 — TTS 설정 OFF 여도 현지어 발음을 읽어 준다 */
    fun replayLastSpeechForced() {
        val r = lastResult ?: return
        val ttsText = if (r.direction == Direction.KO_TO_TARGET) TtsVoice.textForMine(r.targetText, r.pronunciationHangul)
        else r.translationKo
        if (ttsText.isBlank()) return
        val lang = if (r.direction == Direction.KO_TO_TARGET) activeTargetLang() else "ko"
        val started = TranslatorService.speak(
            appContext, ttsText,
            rate = 1.0f,
            lang = lang,
            pitch = TtsVoice.pitch(prefs.ttsVoice),
            fallbackText = r.pronunciationHangul,
            force = true
        )
        notice = if (started) "다시 읽어 드려요" else "음성을 재생하지 못했어요 — TTS 설정을 확인해 주세요"
        notifyListeners()
    }

    // ── v1.8-GEMINI-LIVE-TRANSLATE-WS-01: Gemini Live 실시간 동시통역 ───────────

    /** 설정 토글 — 켜면 세션 중 Live 로 전환, 끄면 기존 방식(방법 A 스트리밍) */
    fun setLiveTranslate(on: Boolean) {
        prefs.liveTranslateOn = on
        if (sessionActive) {
            if (on) {
                prefs.liveRetryBlockedUntilMs = 0L
                startLiveTranslator()
                notice = "실시간 동시통역(제미나이 라이브)으로 전환했어요"
            } else {
                stopLiveTranslator()
                notice = "기존 번역 방식으로 전환했어요"
            }
            sendStatus(); notifyListeners()
        } else {
            notice = if (on) "실시간 동시통역(제미나이 라이브)을 켰어요 — 통역 시작 때 연결합니다"
            else "실시간 동시통역을 껐어요 — 기존 번역 방식으로 동작합니다"
            notifyListeners()
        }
    }

    /**
     * v1.8.5 B2 `v1.8.5-LIVE-TARGET-LANG-BY-TURN-01`: 세대(gen)별 Live 리스너.
     * 턴이 바뀌어 새 `setup` 으로 재연결하면 세대가 올라가고, **이전 세대의 자막·오디오·오류·종료 콜백은 모두 무시**된다.
     */
    private fun liveListenerFor(gen: Int, cid: Int): GeminiLiveClient.Listener = object : GeminiLiveClient.Listener {
        /** 지금 이 콜백의 클라이언트가 주(활성) 세션인가 — 웜 세션은 setupComplete 만 기록하고 출력은 버린다 */
        private fun isActive(): Boolean = cid == liveActiveCid
        private fun isKnown(): Boolean = cid == liveActiveCid || cid == liveWarmCid

        override fun onSetupComplete() {
            if (gen != liveGeneration) return
            if (!isKnown()) return
            if (!isActive()) {
                // v1.8.6 ①: 웜 세션 준비 완료 — 턴이 바뀌면 재연결 없이 즉시 승격한다
                liveWarmReady = true
                return
            }
            main.post {
                if (gen != liveGeneration) return@post
                if (!isActive()) return@post
                if (!liveActive) return@post
                liveStatus = "실시간 동시통역 연결됨"
                liveReconnectAttempts = 0
                liveLastActivityAtMs = System.currentTimeMillis()
                notice = ""
                sendStatus(); notifyListeners()
            }
        }

        override fun onText(text: String, turnComplete: Boolean) {
            if (gen != liveGeneration) return
            if (!isActive()) return
            main.post { if (gen == liveGeneration && cid == liveActiveCid) onLiveText(text, turnComplete) }
        }

        override fun onInput(text: String) {
            if (gen != liveGeneration) return
            if (!isActive()) return
            main.post { if (gen == liveGeneration && cid == liveActiveCid) onLiveInputText(text) }
        }

        override fun onInterrupted() {
            if (gen != liveGeneration) return
            if (!isActive()) return
            main.post { if (gen == liveGeneration && cid == liveActiveCid) onLiveInterrupted() }
        }

        override fun onAudio(base64: String, mimeType: String) {
            // v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 정지·폴백·세션 종료 뒤 늦게 도착한 Live 오디오는 재생하지 않는다
            // v1.8.3: 텍스트 직접 입력 등 기존 방식 요청이 진행 중이면 Live 출력과 겹치지 않게 쉰다
            if (gen != liveGeneration) return
            if (!isActive()) return
            if (!liveActive || !sessionActive || pendingRequest) return
            // v1.8.6 ⑧ `MINE-TURN-NO-GLASSES-AUDIO-01`: 내 말(me) 턴이면 설정에 따라 안경 스피커로 내보내지 않는다
            val mineNow = LiveTurnPolicy.isMineSession(liveSetupTarget)
            if (MineTurnAudioPolicy.shouldSilence(mineNow, prefs.mineTurnAudioMode)) return
            liveLatency.onFirstAudio(System.currentTimeMillis())
            liveAudioPlayer?.configureOutput(MineTurnAudioPolicy.preferBuiltinSpeaker(mineNow, prefs.mineTurnAudioMode))
            liveAudioPlayer?.play(base64, mimeType)
        }

        override fun onGoAway(timeLeftMs: Long) {
            if (gen != liveGeneration) return
            if (!isActive()) return
            main.post { if (gen == liveGeneration && cid == liveActiveCid) onLiveGoAway(timeLeftMs) }
        }

        override fun onResumption(handle: String) {
            if (gen != liveGeneration) return
            if (!isActive()) return
            liveResumptionHandle = handle
        }

        override fun onError(code: Int, message: String) {
            if (gen != liveGeneration) return
            if (!isKnown()) return
            if (!isActive()) {
                // v1.8.6 ①: 웜 세션 거부(무료 티어 동시 세션 제한 등) → 웜만 닫고 단일 세션으로 계속
                if (LiveDualPrewarmPolicy.shouldFallbackToSingle(code) && cid == liveWarmCid) {
                    livePrewarmDegraded = true
                    liveWarmReady = false
                    val c = liveWarmClient
                    liveWarmClient = null
                    liveWarmCid = 0
                    try { c?.close() } catch (_: Exception) {}
                    main.post { if (gen == liveGeneration) { notice = LiveDualPrewarmPolicy.SINGLE_FALLBACK_NOTICE; notifyListeners() } }
                }
                return
            }
            main.post { if (gen == liveGeneration && cid == liveActiveCid) onLiveError(code, message) }
        }

        override fun onClosed(reason: String) {
            if (gen != liveGeneration) return
            if (cid == liveWarmCid && !isActive()) {
                // 웜 세션 종료 — 주 세션은 그대로 두고 웜 상태만 비운다
                main.post { if (gen == liveGeneration && cid == liveWarmCid) { liveWarmReady = false; liveWarmClient = null } }
                return
            }
            if (!isActive()) return
            main.post { if (gen == liveGeneration && cid == liveActiveCid) onLiveClosed(reason) }
        }
    }

    /** v1.8.5: 세대를 올리고 새 Live 클라이언트를 만든다 — 이전 세대의 콜백은 전부 버려지게 된다 */
    private fun newLiveClient(key: String, target: String, handle: String) {
        stopLiveClientOnly()
        val gen = ++liveGeneration
        val cid = ++liveClientSeq
        liveActiveCid = cid
        liveSetupTarget = target
        // v1.8.6 ③: 청크 100ms(기본)·50ms 토글 · 백로그 300ms(기본)·600ms 토글
        val client = GeminiLiveClient(
            key, target, "ko", liveListenerFor(gen, cid),
            LiveAudioTuningV186.frameMsFor(prefs.liveFastChunk50On),
            LiveAudioTuningV186.maxBacklogMsFor(prefs.liveLowBacklogOn)
        )
        liveClient = client
        client.connect(handle)
    }

    /**
     * v1.8.6 ① `LIVE-DUAL-SESSION-PREWARM-01`: 반대 턴 Live 세션(웜)을 미리 연결해 둔다(옵션, 기본 OFF).
     * 오디오는 활성 세션에만 보내므로 웜 세션은 조용히 대기하고, 턴이 바뀌면 재연결 없이 즉시 승격한다.
     */
    private fun startWarmSession(key: String) {
        if (!prefs.dualLivePrewarmOn || livePrewarmDegraded) return
        val warm = LiveDualPrewarmPolicy.warmTargetFor(liveSetupTarget, activeTargetLang())
        if (warm == liveSetupTarget) return
        val existing = liveWarmClient
        if (existing != null && liveWarmTarget == warm && existing.isRunning()) return
        stopWarmClientOnly()
        val cid = ++liveClientSeq
        liveWarmCid = cid
        liveWarmTarget = warm
        liveWarmReady = false
        val client = GeminiLiveClient(
            key, warm, "ko", liveListenerFor(liveGeneration, cid),
            LiveAudioTuningV186.frameMsFor(prefs.liveFastChunk50On),
            LiveAudioTuningV186.maxBacklogMsFor(prefs.liveLowBacklogOn)
        )
        liveWarmClient = client
        client.connect("")
    }

    private fun stopWarmClientOnly() {
        liveWarmCid = 0
        liveWarmReady = false
        val c = liveWarmClient
        liveWarmClient = null
        try { c?.close() } catch (_: Exception) {}
    }

    /**
     * v1.8.5 `LIVE-TARGET-LANG-BY-TURN-01`: 턴(`other` ↔ `me`)이 바뀌면 지금 Live 세션의 대상 언어가 맞는지 보고,
     * 다르면 세대를 올려 이전 세션의 오디오·자막을 끊고 새 `setup` 으로 즉시 재연결한다.
     * 모든 턴 전환(`chooseMe`/`chooseOther`/`toggleTurn` …)이 `sendStatus()` 를 부르고, 5초 `liveWatch` 틱도 안전망으로 부른다.
     */
    private fun syncLiveTargetWithTurn() {
        if (!liveActive) return
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            main.post { syncLiveTargetWithTurn() }
            return
        }
        val desired = LiveTurnPolicy.targetForTurn(turnMachine.turn, activeTargetLang())
        if (!LiveTurnPolicy.needsNewSession(liveSetupTarget, desired)) return
        reconnectLiveForTurn(desired)
    }

    /** v1.8.5: 턴 전환 재연결 — 이전 세대 오디오·자막 폐기 → 재개 핸들 버리고 새 `setup` */
    private fun reconnectLiveForTurn(desired: String) {
        liveTextAcc = null
        liveInputAcc = null
        streamingPreview = ""
        streamingThrottle.reset()
        livePartialFlush?.let { main.removeCallbacks(it) }
        livePartialFlush = null
        // v1.8.5 B4: 안경에 남아 있는 이전 언어 부분 자막도 지운다
        pendingPages = emptyList()
        pageIndex = 0
        lastSubtitle = null
        glassesLink?.broadcast(TranslatorCodec.encodeClear())
        try { liveAudioPlayer?.flush() } catch (_: Exception) {}
        liveLatency.reset()
        liveReadingSeq++
        // v1.8.6 ① `LIVE-DUAL-SESSION-PREWARM-01`: 준비된 반대 턴 세션이 있으면 재연결(1~2초 공백) 없이 즉시 승격
        if (prefs.dualLivePrewarmOn && !livePrewarmDegraded && liveWarmClient != null &&
            LiveDualPrewarmPolicy.canPromote(liveWarmReady, liveWarmTarget, desired)
        ) {
            val oldClient = liveClient
            val oldCid = liveActiveCid
            val oldTarget = liveSetupTarget
            val oldUsable = oldClient?.isRunning() == true
            liveClient = liveWarmClient
            liveActiveCid = liveWarmCid
            liveSetupTarget = desired
            liveResumptionHandle = ""
            liveWarmClient = if (oldUsable) oldClient else null
            liveWarmCid = if (oldUsable) oldCid else 0
            liveWarmTarget = oldTarget
            liveWarmReady = oldUsable && oldClient?.setupComplete == true
            liveStatus = "실시간 동시통역 연결됨"
            notice = LiveDualPrewarmPolicy.PROMOTE_NOTICE
            sendStatus(); notifyListeners()
            return
        }
        liveGeneration++
        liveResumptionHandle = ""
        liveSetupTarget = desired
        reconnectLiveNow()
        notice = LiveTurnPolicy.turnSwitchNotice(desired, UiPolicy.langLabel(liveSetupTarget))
        sendStatus(); notifyListeners()
    }

    /** 세션 시작/토글 시 Live 연결 시작(실패 시 자동으로 기존 방식 폴백) */
    fun startLiveTranslator() {
        if (!sessionActive || !prefs.liveTranslateOn) return
        val now = System.currentTimeMillis()
        if (prefs.liveRetryBlockedUntilMs > now) {
            fallbackFromLive(LiveSessionPolicy.FALLBACK_NOTICE, blockMs = 0L)
            return
        }
        val key = prefs.geminiApiKey
        if (key.isBlank()) {
            fallbackFromLive("API 키가 없어 실시간 동시통역 대신 기존 번역 방식으로 진행해요", blockMs = 0L)
            return
        }
        stopLiveClientOnly()
        stopWarmClientOnly()
        liveActive = true
        liveSessionStartedAtMs = now
        liveLastActivityAtMs = now
        liveRenewAtMs = 0L
        liveReconnectAttempts = 0
        liveTextAcc = null
        liveIdleClosed = false
        liveLastCloseReason = ""
        liveStatus = "연결 중…"
        livePrewarmDegraded = false
        liveLatency.reset()
        liveReadingSeq++
        if (liveAudioPlayer == null) liveAudioPlayer = LiveAudioPlayer(appContext)
        // v1.8.6 ⑤: 번역 음성 배속(기본 1.15×) — AudioTrack.setPlaybackParams
        liveAudioPlayer?.speechRate = LiveSpeechRatePolicy.rate(prefs.liveSpeechRate)
        // v1.8.5 `LIVE-TARGET-LANG-BY-TURN-01`: v1.8.4 까지 `activeTargetLang()`(예 ja) 고정 → 턴에 맞춰 상대 차례는 ko
        val desired = LiveTurnPolicy.targetForTurn(turnMachine.turn, activeTargetLang())
        liveTextAcc = null
        liveInputAcc = null
        newLiveClient(key, desired, LiveTurnPolicy.resumptionHandleFor(liveSetupTarget, desired, liveResumptionHandle))
        // v1.8.6 ①: 이중 세션 프리웜(옵션 ON 일 때만) — 반대 턴 세션을 미리 연결
        startWarmSession(key)
        startLiveWatch()
        notice = "실시간 동시통역(제미나이 라이브) 연결 중…"
        notifyListeners()
    }

    /** 세션 종료·토글 OFF — Live 연결과 재생기를 정리한다 */
    fun stopLiveTranslator() {
        liveActive = false
        liveGeneration++
        liveActiveCid = 0
        liveSetupTarget = ""
        liveInputAcc = null
        liveStatus = ""
        liveRenewAtMs = 0L
        liveTextAcc = null
        liveIdleClosed = false
        livePrewarmDegraded = false
        liveLatency.reset()
        liveReadingSeq++
        main.removeCallbacks(liveWatch)
        stopLiveClientOnly()
        stopWarmClientOnly()
        // v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 재생기의 오디오 버퍼까지 즉시 비우고 놓는다
        try { liveAudioPlayer?.release() } catch (_: Exception) {}
        liveAudioPlayer = null
        liveResumptionHandle = ""
        liveLastCloseReason = ""
    }

    private fun stopLiveClientOnly() {
        val c = liveClient
        liveClient = null
        try { c?.close() } catch (_: Exception) {}
    }

    private fun startLiveWatch() {
        main.removeCallbacks(liveWatch)
        main.postDelayed(liveWatch, 5_000L)
    }

    /** 5초마다 — 최대 60분 세션 갱신 · goAway 예약 갱신 · 120초 무입력 종료 가드 */
    private val liveWatch = object : Runnable {
        override fun run() {
            if (!sessionActive || !liveActive) return
            // v1.8.5: 5초마다 턴과 Live 대상 언어가 어긋나 있지 않은지 안전망 점검(누락된 턴 전환 보정)
            syncLiveTargetWithTurn()
            // v1.8.6 ①: 웜 세션이 끊겨 있으면 다시 준비(옵션 ON · 단일 폴백 아님)
            if (liveActive && liveClient != null && prefs.dualLivePrewarmOn && !livePrewarmDegraded && liveWarmClient == null) {
                val k = prefs.geminiApiKey
                if (k.isNotBlank()) startWarmSession(k)
            }
            val now = System.currentTimeMillis()
            when {
                liveRenewAtMs > 0L && now >= liveRenewAtMs -> renewLiveConnection()
                liveSessionStartedAtMs > 0L && LiveSessionPolicy.shouldStartNewSession(now - liveSessionStartedAtMs) -> renewLiveConnection()
                liveClient != null && LiveSessionPolicy.isIdle(now - liveLastActivityAtMs) -> {
                    val c = liveClient
                    liveClient = null
                    liveIdleClosed = true
                    try { c?.close() } catch (_: Exception) {}
                    liveStatus = "대기 중(무입력 120초)"
                    notifyListeners()
                }
            }
            if (sessionActive && liveActive) main.postDelayed(this, 5_000L)
        }
    }

    /** 폰 마이크·안경 마이크 PCM을 Live 세션으로 보낸다(100ms 프레임 · 16kHz — v1.8.3 공식 청크) */
    internal fun feedLiveAudio(pcm: ByteArray, offset: Int = 0, length: Int = pcm.size - offset) {
        if (!liveActive || !sessionActive || pendingRequest || feedbackMicActive) return
        val now = System.currentTimeMillis()
        liveLastActivityAtMs = now
        val c = liveClient
        if (c != null && c.isRunning()) {
            // v1.8.6 ④: 발화 시작 시각 · 현재 백로그(ms) 실측
            liveLatency.onSpeechAudio(now)
            liveLatency.onBacklog(c.backlogMs())
            c.sendAudio(pcm, offset, length)
            return
        }
        // 120초 무입력으로 닫힌 뒤 새 소리가 들어오면 재연결
        if (c == null && liveIdleClosed) {
            liveIdleClosed = false
            reconnectLiveNow()
        }
    }

    private fun onLiveText(text: String, turnComplete: Boolean) {
        if (!sessionActive || !liveActive || pendingRequest) return
        liveLastActivityAtMs = System.currentTimeMillis()
        val acc = liveTextAcc ?: StringBuilder().also { liveTextAcc = it }
        if (text.isNotBlank()) {
            // v1.8.6 ④: 발화 시작 → 첫 자막 수신까지 실측
            liveLatency.onFirstText(System.currentTimeMillis())
            acc.append(text)
            showLivePartial(acc.toString())
        }
        if (turnComplete) {
            val full = acc.toString().trim()
            liveTextAcc = null
            if (full.isNotBlank()) finalizeLiveResult(full)
        }
    }

    /** v1.8.5 B5 `FOREIGN-REALTIME-VOICE-AND-KO-TEXT-01`: 서버가 보내 주는 입력 원문 전사(`inputTranscription`)를 모은다 */
    private fun onLiveInputText(text: String) {
        if (!sessionActive || !liveActive || pendingRequest) return
        liveLastActivityAtMs = System.currentTimeMillis()
        val acc = liveInputAcc ?: StringBuilder().also { liveInputAcc = it }
        if (text.isNotBlank()) {
            acc.append(text)
            // v1.8.7 ① `LIVE-AUTO-DETECT-STUCK-JA-01`: 상대 발화 원문에서 실제 언어를 즉시 판별해 autoDetectedLang 갱신
            maybeAutoDetectLiveLang(acc.toString(), final = false)
        }
    }

    /**
     * v1.8.7 ① `v1.8.7-LIVE-AUTO-DETECT-STUCK-JA-01`: Live 입력 원문/확정 원문에서 상대 언어를 판별해
     * `autoDetectedLang` 을 즉시 갱신한다. `prefs.autoLangMode` 일 때만 · 상대(`ko`) 세션의 입력 원문만 본다.
     * 한국어가 섞이면 [LiveAutoLangV187.detect] 가 `ko` 를 돌려주므로 절대 외국어로 덮지 않는다.
     */
    private fun maybeAutoDetectLiveLang(text: String, final: Boolean) {
        if (!prefs.autoLangMode) return
        if (liveSetupTarget != LiveTurnPolicy.KO) return
        val clean = text.trim()
        if (clean.length < 2) return
        val det = LiveAutoLangV187.detect(clean)
        if (det.applicable) {
            liveLangRefineSeq++
            if (autoDetectedLang != det.code) {
                autoDetectedLang = det.code
                notice = "상대 언어 자동 감지: ${LiveAutoLangV187.displayName(det.code)}"
                sendStatus()
                notifyListeners()
            }
            return
        }
        // v1.8.8: 듣는 중(final = false)에도 판별이 애매하면(needsRefine) 길이가 충분할 때 경량 판별을 1회 보조 호출한다(성장량·쿨다운 중복 방지).
        val now = System.currentTimeMillis()
        if (LiveAutoRefineV188.shouldRefine(final, det.needsRefine, clean.length, liveLangRefineLen, now - liveLangRefineAtMs)) {
            liveLangRefineLen = clean.length
            liveLangRefineAtMs = now
            requestLiveLangRefine(clean)
        }
    }

    /** v1.8.7 ①: 라틴 문자 점수가 낮거나 팽팽할 때 경량 Gemini 판별 1회(4초 타임아웃 · 세대 가드) */
    private fun requestLiveLangRefine(text: String) {
        val key = prefs.geminiApiKey
        if (key.isBlank()) return
        val seq = ++liveLangRefineSeq
        val gen = liveGeneration
        val model = currentModel()
        liveLangRefineAtMs = System.currentTimeMillis()
        Thread({
            try {
                val client = GeminiClient(key, model, idempotency)
                val res = client.callRaw(LiveAutoLangV187.buildRefineRequestJson(text), readTimeoutMs = 4_000)
                if (!res.ok) return@Thread
                val code = LiveAutoLangV187.parseRefineCode(res.text)
                if (code.isBlank() || code == "ko") return@Thread
                main.post {
                    if (seq == liveLangRefineSeq && gen == liveGeneration && prefs.autoLangMode) {
                        if (autoDetectedLang != code) {
                            autoDetectedLang = code
                            notice = "상대 언어 자동 감지: ${LiveAutoLangV187.displayName(code)}"
                            sendStatus()
                            notifyListeners()
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }, "balni-lang-refine").apply { isDaemon = true }.start()
    }

    /**
     * v1.8.5 B4: 서버 끼어들기(`interrupted`) — 이전 응답의 재생 버퍼·자막·입력을 즉시 버리고
     * 안경에 남은 부분 자막도 지운다. 옛 문장이 이어 울리거나 새 문장 앞에 붙지 않게.
     */
    private fun onLiveInterrupted() {
        if (!sessionActive || !liveActive) return
        try { liveAudioPlayer?.flush() } catch (_: Exception) {}
        liveTextAcc = null
        liveInputAcc = null
        streamingThrottle.reset()
        livePartialFlush?.let { main.removeCallbacks(it) }
        livePartialFlush = null
        streamingPreview = ""
        pendingPages = emptyList()
        pageIndex = 0
        lastSubtitle = null
        glassesLink?.broadcast(TranslatorCodec.encodeClear())
        notifyListeners()
    }

    /** 실시간 자막 — 서버가 보내는 텍스트를 안경·폰에 나오는 대로 표시 (v1.8.2: 80ms 최소 간격 + 늦은 마지막 조각은 창 끝에 즉시) */
    private fun showLivePartial(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        // v1.8.2 LIVE-AUDIO-LOW-LATENCY-01: 폰 화면은 스로틀과 무관하게 도착 즉시
        streamingPreview = clean
        val now = System.currentTimeMillis()
        if (streamingThrottle.shouldSend(clean + "\u0000live", now)) {
            livePartialFlush?.let { main.removeCallbacks(it) }
            livePartialFlush = null
            broadcastLivePartial(clean, now)
        } else {
            scheduleLivePartialFlush()
        }
        notifyListeners()
    }

    /** Live 자막 한 조각을 안경·폰 카드에 내보낸다 (v1.8.5 B7: 세션 대상 언어에 따라 상대 말/내 말 모드 분기) */
    private fun broadcastLivePartial(clean: String, now: Long) {
        val lang = activeTargetLang()
        val mine = LiveTurnPolicy.isMineSession(liveSetupTarget)
        val badge = (if (mine) UiPolicy.myBadge(lang) else UiPolicy.otherBadge(lang)) + LiveTurnPolicy.liveBadgeSuffix()
        // v1.8.6 ⑨ `LIVE-MINE-HANGUL-PRONUNCIATION-01`: 내 말 Live 결과에도 한글 발음(가나 → 한글 즉시 변환)을 붙인다
        val pronLive = if (mine) liveHangulReading(clean) else ""
        val sub = SubtitleMessage(
            id = "live-$now",
            mode = if (mine) HudMode.MY_PRON else HudMode.OTHER_KO,
            main = if (mine) pronLive.ifBlank { clean.take(300) } else clean.take(300),
            original = if (mine) clean.take(300) else liveInputAcc?.toString().orEmpty().take(300),
            pronunciation = pronLive,
            badge = badge,
            fontSize = prefs.fontSizeKey,
            maxLines = Prefs.linesForFontKey(prefs.fontSizeKey),
            durationMs = 9_000L,
            strip = stripText,
            turn = if (mine) LiveTurnPolicy.TURN_ME else LiveTurnPolicy.TURN_OTHER,
            mic = prefs.micPath.short,
            state = "실시간 번역 중",
            page = 1,
            pages = 1,
            sentAtMillis = now,
            koSource = if (mine) liveInputAcc?.toString().orEmpty().take(300) else ""
        )
        lastSubtitle = sub
        pendingPages = listOf(sub)
        pageIndex = 0
        glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(sub))
    }

    /** v1.8.2: 스로틀 창(80ms)이 끝나는 순간 가장 최근 Live 자막을 한 번 더 보낸다 */
    private fun scheduleLivePartialFlush() {
        livePartialFlush?.let { main.removeCallbacks(it) }
        val delay = streamingThrottle.remainingMs(System.currentTimeMillis()).coerceAtLeast(1L)
        val r = object : Runnable {
            override fun run() {
                livePartialFlush = null
                if (!sessionActive || !liveActive) return
                val latest = streamingPreview.trim()
                if (latest.isBlank()) return
                val now = System.currentTimeMillis()
                if (streamingThrottle.shouldSend(latest + "\u0000live", now)) {
                    broadcastLivePartial(latest, now)
                    notifyListeners()
                } else if (streamingThrottle.remainingMs(now) > 0L) {
                    scheduleLivePartialFlush()
                }
            }
        }
        livePartialFlush = r
        main.postDelayed(r, delay)
    }

    /**
     * Live 한 문장 완료 — 문맥·말풍선·안경 자막·기록에 반영(로컬 TTS 없음 — 서버가 24kHz 음성을 보냄).
     * v1.8.5 B7: 지금 세션 대상(`liveSetupTarget`)에 따라 방향·모드·배지를 나눈다 —
     *  · `ko` 세션(상대 차례): 외국어→한국어 · `OTHER_KO` · `[JA → KO] 상대 말 · 실시간` · original=입력 원문(일본어)
     *  · 그 외 세션(내 차례): 한국어→현지어 · `MY_PRON` · `[KO → JA] 내 말 · 실시간` · translationKo=입력 원문(한국어)
     */
    private fun finalizeLiveResult(text: String) {
        val now = System.currentTimeMillis()
        pickFeedbackGen++
        val mine = LiveTurnPolicy.isMineSession(liveSetupTarget)
        val inputText = liveInputAcc?.toString()?.trim().orEmpty()
        liveInputAcc = null
        liveTextAcc = null
        // v1.8.7 ①: 상대 말(ko 세션)의 확정 원문에서 실제 언어를 판별해 autoDetectedLang 을 즉시 갱신
        //  — 이후 `me` 턴으로 전환하면 activeTargetLang() 이 그 언어로 잡혀 새 setup 으로 재연결된다
        if (!mine && prefs.autoLangMode) maybeAutoDetectLiveLang(inputText.ifBlank { text }, final = true)
        val lang = activeTargetLang()
        // v1.8.6 ⑨ `LIVE-MINE-HANGUL-PRONUNCIATION-01`: 내 말 Live 결과에는 한글 발음이 없으므로(서버 필드 없음)
        //  가나 → 한글 즉시 변환으로 채우고, 한자가 남으면 경량 보강 호출로 이어서 채운다
        val pronHangul = if (mine) liveHangulReading(text) else ""
        val r = if (mine) TranslationResult(
            requestId = "live-$now",
            direction = Direction.KO_TO_TARGET,
            translationKo = inputText,
            targetText = text,
            confidence = 1.0,
            model = LiveEndpointPolicy.MODEL,
            engine = "gemini-live",
            pronunciationHangul = pronHangul
        ) else TranslationResult(
            requestId = "live-$now",
            direction = Direction.TARGET_TO_KO,
            translationKo = text,
            targetText = inputText,
            confidence = 1.0,
            model = LiveEndpointPolicy.MODEL,
            engine = "gemini-live"
        )
        lastResult = r
        lastResultAt = now
        lastError = ""
        lastSpeechAtMs = now
        streamingPreview = ""
        val speaker = if (mine) LiveTurnPolicy.TURN_ME else LiveTurnPolicy.TURN_OTHER
        val koText = if (mine) inputText else text
        val otherText = if (mine) text else inputText
        synchronized(recentTurns) {
            recentTurns.addLast(ContextTurn(speaker, koText.take(600)))
            while (recentTurns.size > GeminiProtocol.MAX_CONTEXT_TURNS) recentTurns.removeFirst()
        }
        addBubble(speaker, koText, otherText, now)
        val extracted = KeyInfoExtractor.extract(text, inputText)
        retainedStrip = KeyStripPolicy.retain(retainedStrip, extracted)
        stripText = retainedStrip.text
        val badge = (if (mine) UiPolicy.myBadge(lang) else UiPolicy.otherBadge(lang)) + LiveTurnPolicy.liveBadgeSuffix()
        // v1.8.6 ⑨: 내 말이면 mainRaw = 한글 발음(가나 변환본) — 안경 MY_PRON 3줄(한국어 / 일본어 / 한글 발음)
        val mainRaw = if (mine) HangulPronunciation.forHud(text, pronHangul) else text
        val pages = buildPages(r, mainRaw, badge, "실시간 번역", false, now)
        pendingPages = pages
        pageIndex = 0
        pages.firstOrNull()?.let {
            lastSubtitle = it
            glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(it))
        }
        appendSessionLog(r, isMine = mine, lang = lang, now = now)
        saveRecentResult(r, badge, now)
        // v1.8.6 ④: 이 문장 완료 — 다음 발화부터 지연을 새로 잰다
        liveLatency.onTurnComplete()
        // v1.8.6 ⑨: 한자가 남은 내 말 결과는 경량 보강 호출로 한자 독음까지 채운다(가나 변환본은 이미 표시됨)
        if (mine) requestKanjiReadingIfNeeded(text, lang)
        sendStatus()
        notifyListeners()
    }

    /** v1.8.6 ⑨: 가나 → 한글 독음 즉시 변환 — 한글 음절이 나올 때만 쓴다(아니면 빈 문자열) */
    private fun liveHangulReading(text: String): String {
        // v1.8.7 ② `LIVE-HANGUL-PRON-NO-KANJI-AND-FIT-01`: 전 언어 공통 — 일본어 가나는 즉시 변환(한자 있으면 보강 전까지 숨김),
        //  그 외 언어는 경량 보강 호출 결과만 순수 한글로 표시한다(원문·한자·가나·라틴이 발음 줄에 새지 않게).
        val converted = PronHangulV187.instantReading(text, activeTargetLang())
        if (converted.isBlank()) return ""
        return PronHangulV187.pureHangul(converted)
    }

    /** v1.8.7 ②: 전 언어 한글 발음 경량 보강 — 보강이 필요한 언어일 때만 1회(6초 타임아웃, 실패는 조용히 넘어감) */
    private fun requestKanjiReadingIfNeeded(japaneseText: String, lang: String) {
        if (!PronHangulV187.needsHint(japaneseText, lang)) return
        val key = prefs.geminiApiKey
        if (key.isBlank()) return
        val seq = ++liveReadingSeq
        val gen = liveGeneration
        val model = currentModel()
        Thread({
            try {
                val client = GeminiClient(key, model, idempotency)
                val res = client.callRaw(PronHangulV187.buildPronRequestJson(japaneseText, lang), readTimeoutMs = 6_000)
                if (!res.ok) return@Thread
                val reading = PronHangulV187.parsePronResponse(res.text)
                if (reading.isBlank()) return@Thread
                main.post { if (seq == liveReadingSeq && gen == liveGeneration) applyLiveReadingHint(japaneseText, reading) }
            } catch (_: Throwable) {
            }
        }, "balni-reading-hint").apply { isDaemon = true }.start()
    }

    /** v1.8.7 ②: 한글 발음 보강 결과를 지금 내 말 자막(안경·폰)에 덧입힌다 — 문장이 바뀌었으면 버린다 */
    private fun applyLiveReadingHint(japaneseText: String, reading: String) {
        val r = lastResult ?: return
        if (r.engine != "gemini-live" || r.direction != Direction.KO_TO_TARGET) return
        if (r.targetText.trim() != japaneseText.trim()) return
        val pure = PronHangulV187.pureHangul(reading)
        if (pure.isBlank()) return
        val updated = r.copy(pronunciationHangul = pure)
        lastResult = updated
        val badge = UiPolicy.myBadge(activeTargetLang()) + LiveTurnPolicy.liveBadgeSuffix()
        val pages = buildPages(updated, HangulPronunciation.forHud(updated.targetText, pure), badge, "실시간 번역", false, System.currentTimeMillis())
        pendingPages = pages
        pageIndex = 0
        pages.firstOrNull()?.let {
            lastSubtitle = it
            glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(it))
        }
        notifyListeners()
    }

    /** v1.8.6 ④: 폰 상태 줄 지연 계측 한 줄 — `첫 글자 420ms · 첫 음성 810ms · 백로그 96ms` */
    fun liveLatencyLine(): String = if (liveActive) liveLatency.line() else ""

    /** v1.8.6 ⑤: 번역 음성 배속 설정이 바뀌면 지금 재생기에 바로 적용 */
    fun onSpeechRateChanged() {
        liveAudioPlayer?.speechRate = LiveSpeechRatePolicy.rate(prefs.liveSpeechRate)
        notifyListeners()
    }

    /** v1.8.6 ⑤: 비-Live TTS 배속 — 기존 TTS 속도 설정 × Live 배속(TextToSpeech.setSpeechRate 로 전달) */
    private fun ttsRate(): Float = LiveSpeechRatePolicy.combinedTtsRate(TtsVoice.speedRate(prefs.ttsSpeed), prefs.liveSpeechRate)

    private fun onLiveGoAway(timeLeftMs: Long) {
        if (!liveActive) return
        if (LiveSessionPolicy.shouldRenewOnGoAway(timeLeftMs)) {
            renewLiveConnection()
        } else {
            liveRenewAtMs = System.currentTimeMillis() + (timeLeftMs - LiveSessionPolicy.GOAWAY_RENEW_LEAD_MS).coerceAtLeast(0L)
        }
    }

    private fun onLiveError(code: Int, message: String) {
        Log.w(TAG, "Live 오류 code=$code")
        if (!liveActive) return
        // v1.8.3 LIVE-CLOSE-REASON-VISIBLE-01: 1007 같은 CLOSE 코드 뒤의 Google 상세 사유를 안내 줄에 그대로 남긴다
        // v1.8.2 GEMINI-LIVE-WSS-URL-FIX-01: 전송 계층 예외(code 0)는 이유를 그대로 안내 줄에 남긴다
        liveLastCloseReason = if (LiveSessionPolicy.isTransportError(code)) {
            LiveSessionPolicy.transportErrorReason(message)
        } else {
            LiveCloseReasonPolicy.noticeTag(code, message)
        }
        if (LiveSessionPolicy.isTransportError(code)) {
            // 소켓·TLS·프로토콜 예외 — 바로 폴백하지 않고 재연결(최대 2회) 뒤 사유와 함께 폴백한다.
            //  재연결 예약은 예외 뒤 항상 뒤따르는 onClosed 가 맡는다(중복 예약 방지).
            return
        }
        if (LiveSessionPolicy.shouldFallbackOnError(code)) {
            val blockMs = if (code == 429) 10 * 60_000L else 60_000L
            // 429 는 전용 한도 문구, 나머지는 코드+상세 사유(예: `종료 1007: <Google 필드 오류>`)를 그대로 보여 준다
            val failNotice = if (code == 429) LiveSessionPolicy.fallbackNotice(code)
                else LiveSessionPolicy.fallbackNoticeForReason(liveLastCloseReason)
            fallbackFromLive(failNotice, blockMs)
        } else {
            scheduleLiveReconnect()
        }
    }

    private fun onLiveClosed(reason: String) {
        if (!liveActive || !sessionActive) return
        if (liveClient == null) return // 의도적 종료·폴백·세션 종료
        if (liveClient?.isRunning() == true) return
        if (reason.isNotBlank()) liveLastCloseReason = reason
        scheduleLiveReconnect()
    }

    private fun scheduleLiveReconnect() {
        if (!sessionActive || !liveActive) return
        if (!LiveSessionPolicy.canReconnect(liveReconnectAttempts)) {
            // v1.8.1: 재연결까지 실패한 뒤에는 마지막 종료 사유를 안내 줄에 짧게 표기한다
            fallbackFromLive(LiveSessionPolicy.fallbackNoticeForReason(liveLastCloseReason), blockMs = 60_000L)
            return
        }
        val attempt = liveReconnectAttempts++
        // v1.8.2: 재연결 중에도 마지막 종료 사유를 안내 줄에 함께 보여 준다(조용한 삼킴 0건)
        notice = LiveSessionPolicy.reconnectingNotice(liveLastCloseReason)
        notifyListeners()
        main.postDelayed({ if (sessionActive && liveActive) reconnectLiveNow() }, LiveSessionPolicy.reconnectDelayMs(attempt))
    }

    private fun reconnectLiveNow() {
        if (!sessionActive || !liveActive) return
        val key = prefs.geminiApiKey
        if (key.isBlank()) {
            fallbackFromLive(LiveSessionPolicy.FALLBACK_NOTICE, blockMs = 0L)
            return
        }
        stopLiveClientOnly()
        // v1.8.5 `LIVE-TARGET-LANG-BY-TURN-01`: 재연결도 지금 턴의 대상 언어로 — 턴이 바뀜 것이면 재개 핸들을 버리고 새 setup
        val desired = LiveTurnPolicy.targetForTurn(turnMachine.turn, activeTargetLang())
        val handle = LiveTurnPolicy.resumptionHandleFor(liveSetupTarget, desired, liveResumptionHandle)
        liveResumptionHandle = handle
        newLiveClient(key, desired, handle)
        // v1.8.6 ①: 재연결 때도 웜 세션 준비(옵션 ON)
        startWarmSession(key)
        liveStatus = "다시 연결 중…"
    }

    private fun renewLiveConnection() {
        liveRenewAtMs = 0L
        liveSessionStartedAtMs = System.currentTimeMillis()
        reconnectLiveNow()
    }

    /** 무료 한도(429)·한도 초과·키 오류·연속 실패 → 기존 방식(방법 A 스트리밍)으로 즉시 폴백 + 안내 */
    private fun fallbackFromLive(message: String, blockMs: Long) {
        liveActive = false
        liveGeneration++
        liveActiveCid = 0
        liveSetupTarget = ""
        liveInputAcc = null
        liveStatus = ""
        livePrewarmDegraded = false
        liveLatency.reset()
        liveReadingSeq++
        streamingPreview = ""
        streamingThrottle.reset()
        pendingStreamPartial = null
        livePartialFlush?.let { main.removeCallbacks(it) }
        streamPartialFlush?.let { main.removeCallbacks(it) }
        livePartialFlush = null
        streamPartialFlush = null
        liveRenewAtMs = 0L
        liveTextAcc = null
        liveIdleClosed = false
        main.removeCallbacks(liveWatch)
        stopLiveClientOnly()
        stopWarmClientOnly()
        // v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 폴백 시 재생 버퍼까지 즉시 비운다 — 뒤늦은 오디오 버스트 방지
        try { liveAudioPlayer?.release() } catch (_: Exception) {}
        liveAudioPlayer = null
        if (blockMs > 0L) prefs.liveRetryBlockedUntilMs = System.currentTimeMillis() + blockMs
        notice = message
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

    // ── v1.5-PROFILE-PACK-01: 활성 프로필 문맥 ──────────────────────────

    private fun activeProfileCard(): com.balni.translator.shared.engine.ProfileEntry? {
        val id = prefs.activeProfileId
        if (id.isBlank()) return null
        val list = com.balni.translator.shared.engine.ProfilePackPolicy.decode(prefs.profilePackJson)
        return list.firstOrNull { it.id == id }
    }

    /** 준비 메모 + 활성 프로필 카드 한 줄 — 요청 문맥에만 쓴다 */
    private fun effectivePrepNote(): String {
        val line = com.balni.translator.shared.engine.ProfilePackPolicy.contextLine(activeProfileCard())
        if (line.isBlank()) return prepNote
        return (prepNote.trim() + " " + line).trim().take(PrepNotes.MAX_CHARS)
    }

    fun profiles(): List<com.balni.translator.shared.engine.ProfileEntry> =
        com.balni.translator.shared.engine.ProfilePackPolicy.decode(prefs.profilePackJson)

    fun addProfile(entry: com.balni.translator.shared.engine.ProfileEntry) {
        val next = com.balni.translator.shared.engine.ProfilePackPolicy.add(profiles(), entry, System.currentTimeMillis())
        prefs.profilePackJson = com.balni.translator.shared.engine.ProfilePackPolicy.encode(next)
        notifyListeners()
    }

    fun removeProfile(id: String) {
        prefs.profilePackJson = com.balni.translator.shared.engine.ProfilePackPolicy.encode(com.balni.translator.shared.engine.ProfilePackPolicy.remove(profiles(), id))
        if (prefs.activeProfileId == id) prefs.activeProfileId = ""
        notifyListeners()
    }

    fun setActiveProfile(id: String) {
        prefs.activeProfileId = if (prefs.activeProfileId == id) "" else id
        notifyListeners()
    }

    // ── v1.5-OFFLINE-CARDS-01: 오프라인 필수 문장 팩 ────────────────────

    private fun offlinePackCache(): Map<String, OfflinePack> = OfflinePhrasePack.decodeCache(prefs.offlinePackCacheJson)

    private fun offlineKey(lang: String): String = LangRegistry.baseCode(lang)

    fun hasOfflinePack(lang: String = activeTargetLang()): Boolean =
        offlinePackCache()[offlineKey(lang)]?.isComplete == true

    fun cachedOfflinePack(lang: String = activeTargetLang()): OfflinePack? = offlinePackCache()[offlineKey(lang)]

    fun closeOfflinePack() {
        if (offlinePackVisible) { offlinePackVisible = false; notifyListeners() }
    }

    /** 설정 버튼 `이 나라 오프라인 팩 받기` — 캐시 있으면 바로 열고, 없으면 Gemini 텍스트 1콜 */
    fun requestOfflinePack() = requestOfflinePackInternal(force = false)

    /** v1.7.1-OFFLINE-PACK-SETTING-BTN-FIX-01: 설정 미리보기 다이얼로그의 [다시 받기] — 캐시가 있어도 다시 받는다 */
    fun redownloadOfflinePack() = requestOfflinePackInternal(force = true)

    private fun requestOfflinePackInternal(force: Boolean) {
        val lang = offlineKey(activeTargetLang())
        val cache = offlinePackCache()
        if (!force) {
            cache[lang]?.takeIf { it.isComplete }?.let { pack ->
                offlinePackLang = lang
                offlinePackPhrases = pack.phrases
                offlinePackVisible = true
                notice = "받아 둔 오프라인 필수 문장 팩 ${pack.phrases.size}개를 열었어요"
                notifyListeners(); return
            }
        }
        if (offlinePackBusy) return
        val apiKey = prefs.geminiApiKey
        if (apiKey.isBlank()) {
            notice = "API 키를 입력하면 오프라인 필수 문장 팩을 한 번만 받아 둘게요"
            notifyListeners(); return
        }
        if (!repository.isOnline()) {
            // v1.7.1: 오프라인 안내 오타 수정("계속 쓸 수 있어요"로 정정)
            notice = "인터넷이 없어 오프라인 팩을 받지 못했어요 — 온라인일 때 한 번만 받으면 계속 쓸 수 있어요"
            notifyListeners(); return
        }
        offlinePackBusy = true
        notice = if (force) "오프라인 필수 문장 팩을 다시 받는 중이에요…" else "오프라인 필수 문장 팩을 받는 중이에요…"
        notifyListeners()
        val model = prefs.modelId
        val gen = sessionGen
        val sessionWasActive = sessionActive
        Thread {
            val call = runCatching {
                GeminiClient(apiKey, model, idempotency).callRaw(OfflinePhrasePack.buildBody(lang, model), readTimeoutMs = 15_000, isCancelled = { sessionWasActive && !sessionGeneration.isCurrent(gen) })
            }.getOrElse { e ->
                GeminiClient.RawResult(false, errorKind = FallbackPolicy.KIND_SERVER, message = e.message ?: "요청 실패")
            }
            main.post {
                offlinePackBusy = false
                // v1.7.2-OFFLINE-PACK-GEN-GUARD-01: 설정(세션 비활성)에서 받는 중 세션이 시작돼도 응답을 버리지 않는다
                if (sessionWasActive && !sessionGeneration.isCurrent(gen)) { notifyListeners(); return@post }
                val now = System.currentTimeMillis()
                val set = if (call.ok) OfflinePhrasePack.parseResponse(call.text, lang, now) else null
                if (set != null) {
                    val merged = offlinePackCache() + (lang to set)
                    prefs.offlinePackCacheJson = OfflinePhrasePack.encodeCache(merged)
                    offlinePackLang = lang
                    offlinePackPhrases = set.phrases
                    offlinePackVisible = true
                    notice = "오프라인 필수 문장 ${set.phrases.size}개를 받아 뒀어요 — 통신 없이도 바로 보여 줄 수 있어요"
                    usageTracker.record(now, model, UsageMeter.estimateInputTokens(0.0, 0, 0), UsageMeter.estimateOutputTokens(set.phrases.joinToString("") { it.text }))
                    prefs.saveUsage(usageTracker.usage)
                } else {
                    notice = if (call.ok) "오프라인 팩을 해석하지 못했어요 — 잠시 뒤 다시 시도해 주세요"
                    else "오프라인 팩을 받지 못했어요 (${call.message.ifBlank { "네트워크 오류" }})"
                }
                notifyListeners()
            }
        }.start()
    }

    /** 오프라인 필수 문장 1탭 전송 — API 0회 · 180° 보여주기·HUD 경로 재사용 */
    fun sendOfflinePhrase(index: Int) {
        val phrase = offlinePackPhrases.getOrNull(index) ?: return
        if (!sessionActive) startSession()
        if (pendingRequest) return
        val now = System.currentTimeMillis()
        val lang = offlinePackLang.ifBlank { offlineKey(activeTargetLang()) }
        val r = TranslationResult(
            requestId = "offline-$now-$index",
            direction = Direction.KO_TO_TARGET,
            translationKo = phrase.ko,
            targetText = phrase.text,
            pronunciationHangul = phrase.pronunciation,
            confidence = 1.0,
            model = prefs.modelId,
            engine = TranslationResult.ENGINE_GEMINI
        )
        cancelLockTimeout(); cancelDisplayDone(); cancelAutoContinue()
        clearPendingRepliesOnGlasses()
        echoGuard.releaseReadingLock(now)
        deliverMineStored(
            r,
            "오프라인 필수 문장 · ${UiPolicy.langLabel(lang)}",
            now,
            "오프라인 필수 문장을 보여 드려요 — 소리내어 읽어 보세요"
        )
    }

    // ── v1.7.2-PRETRIP-OFFLINE-WIZARD-01: 설정 `출국 전 오프라인 준비` 카드 ──────

    /**
     * 출국 전 오프라인 준비 — 선택 국가 언어로 ML Kit 모델(지원 시) · 오프라인 문장 팩 · 복구 문장을 차례로 채운다.
     * 응급번호·TTS 테스트는 설정 카드에 함께 보여 준다.
     */
    fun runPretripPrep(lang: String) {
        val norm = LangRegistry.normalize(lang)
        if (prefs.targetLang != norm) {
            prefs.targetLang = norm
            onTargetLangChanged()
        }
        val plan = com.balni.translator.shared.v172.PretripOfflinePolicy.plan(norm)
        notice = "출국 전 오프라인 준비 시작 — ${plan.label}"
        notifyListeners()
        if (plan.mlKitSupported) {
            // 온-device 모델 미리 받기(백그라운드) — 실패해도 나머지는 계속
            try {
                val baseLang = LangRegistry.baseCode(norm)
                MlKitTranslator.translate("안녕하세요", "ko", baseLang) { _ -> }
            } catch (_: Exception) {}
        }
        requestOfflinePack()
        requestRescue()
    }

    // ── v1.5-CALL-MODE-01: 전화 통역 모드(명시적 옵트인) ───────────────

    fun setCallTranslationMode(on: Boolean) {
        val now = System.currentTimeMillis()
        prefs.callTranslationMode = on
        echoGuard.setCallTranslationMode(on, now)
        callModeSawCall = false
        notice = if (on) CallTranslationPolicy.NOTICE else ""
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    /**
     * 통화가 끝났으면(통화 중에 켜 둔 경우) 자동으로 끈다
     * v1.7.1-CALL-MODE-AUTO-OFF-FIX-01: **통화 활성을 최초로 감지해 본 뒤(sawCall) 비활성으로 넘어갈 때만** 끈다.
     *  통화 전에 미리 켜 둔 모드는 5초마다 돌던 이 점검에서 꺼지지 않는다.
     */
    private fun checkCallModeAutoOff() {
        if (echoGuard.callActive) {
            callModeSawCall = CallTranslationPolicy.armOnCall(echoGuard.callActive, prefs.callTranslationMode, callModeSawCall)
            return
        }
        if (CallTranslationPolicy.shouldAutoOffNow(echoGuard.callActive, prefs.callTranslationMode, callModeSawCall)) {
            prefs.callTranslationMode = false
            echoGuard.setCallTranslationMode(false, System.currentTimeMillis())
            callModeSawCall = false
            notice = CallTranslationPolicy.ENDED_NOTICE
            updateGlassesMicRequest()
            sendStatus()
            notifyListeners()
        }
    }

    /** v1.7.2-CALL-MODE-SHORT-CALL-OFF-01: 5초 틱 전에 끝나는 짧은 통화도 종료 전이에서 바로 전화 통역 모드 OFF */
    internal fun onCallEndedAutoOff() {
        if (!prefs.callTranslationMode) return
        prefs.callTranslationMode = false
        echoGuard.setCallTranslationMode(false, System.currentTimeMillis())
        callModeSawCall = false
        notice = CallTranslationPolicy.ENDED_NOTICE
        updateGlassesMicRequest()
        sendStatus()
        notifyListeners()
    }

    /**
     * v1.7.1-CALL-MODE-AUTO-OFF-FIX-01: 안경 직접 녹음 경로는 폰 마이크 루프가 없어 통화(MODE_IN_CALL 등)를
     * 감지하지 못했다 — 1초마다 AudioManager.mode 를 읽어 에코 가드에 알려 준다.
     */
    private fun pollCallModeOnGlassesPath() {
        if (!sessionActive || !prefs.micPath.usesGlassesMic) return
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
        echoGuard.onAudioMode(am.mode, System.currentTimeMillis())
        checkCallModeAutoOff()
    }

    // ── v1.5-QUIET-MODE-01: 조용한 곳 모드(원탭) ──────────────────────

    fun setQuietMode(on: Boolean) {
        if (on == prefs.quietMode) return
        if (on) {
            prefs.quietPrevTtsOn = prefs.ttsOn
            prefs.quietPrevEarbudOnly = prefs.earbudOnly
            prefs.quietPrevEcoOn = prefs.ecoMode
            val st = QuietModePolicy.applyOn()
            prefs.ttsOn = st.ttsOn
            prefs.earbudOnly = st.earbudOnly
            prefs.ecoMode = st.ecoOn
            prefs.quietMode = true
            TranslatorService.instance?.stopServiceTts()
            notice = QuietModePolicy.ON_NOTICE
        } else {
            val st = QuietModePolicy.applyOff(prefs.quietPrevTtsOn, prefs.quietPrevEarbudOnly, prefs.quietPrevEcoOn)
            prefs.ttsOn = st.ttsOn
            prefs.earbudOnly = st.earbudOnly
            prefs.ecoMode = st.ecoOn
            prefs.quietMode = false
            notice = QuietModePolicy.OFF_NOTICE
        }
        onEcoSettingChanged()
    }

    // ── v1.5-DATA-SAVER-01 / BRIGHT-OUTDOOR-01 설정 변경 ───────────────

    fun onDataSaverChanged() {
        if (!prefs.dataSaverOn) dataSaverNote = ""
        sendStatus()
        notifyListeners()
    }

    fun onOutdoorChanged() {
        sendStatus()
        notifyListeners()
    }

    // ── v1.5-TRIP-WIPE-01: 여행 전 · 국경 통과 일괄 비우기 ────────────────

    /** 기기에 남은 대화·메모·카드 저장값을 모두 지운다(설정·API 키는 유지) */
    fun wipeAllForTrip() {
        if (sessionActive) stopSession()
        wipeRecentData()
        clearSessionLog()
        clearSessionSummary()
        favorites = emptyList()
        rescueVisible = false
        rescuePhrases = emptyList()
        rescueLang = ""
        prepNote = ""
        quickGist = null
        followUps = emptyList()
        historyBubbles = emptyList()
        offlinePackVisible = false
        offlinePackPhrases = emptyList()
        offlinePackLang = ""
        pendingPages = emptyList()
        pageIndex = 0
        lastSubtitle = null
        try { HistoryArchiveStore.wipe(appContext) } catch (_: Exception) {}
        archiveCount = 0
        prefs.wipeAllForTrip()
        glassesLink?.broadcast(TranslatorCodec.encodeClear())
        notice = TripWipePolicy.DONE_MESSAGE
        lastError = ""
        sendStatus()
        notifyListeners()
    }

    // ── v1.5-HISTORY-ARCHIVE-01: 대화 기록함 ───────────────────────────

    fun archiveCleanupExpired() {
        if (!prefs.archiveOn) { archiveCount = 0; return }
        try {
            HistoryArchiveStore.cleanupExpired(appContext, prefs.archiveRetentionDays)
            archiveCount = HistoryArchiveStore.count(appContext)
        } catch (_: Exception) {}
    }

    fun archiveEntries(query: String = "", dateKey: String = "", lang: String = ""): List<ArchiveEntry> {
        return try { HistoryArchiveStore.search(appContext, query, dateKey, lang) } catch (_: Exception) { emptyList() }
    }

    fun refreshArchiveCount() {
        archiveCount = try { HistoryArchiveStore.count(appContext) } catch (_: Exception) { 0 }
        notifyListeners()
    }

    fun archiveWipeAll() {
        try { HistoryArchiveStore.wipe(appContext) } catch (_: Exception) {}
        archiveCount = 0
        notice = "대화 기록함을 모두 비웠습니다"
        notifyListeners()
    }

    fun archiveExportText(entries: List<ArchiveEntry>, ext: String): String =
        ConversationArchivePolicy.export(entries, ext)

    // ── v1.5-EMERGENCY-CARD-01: 의료 카드 ────────────────────────────────

    fun medicalCard(): MedicalCard = EmergencyCardPolicy.decodeMedical(prefs.medicalCardJson)

    fun saveMedicalCard(card: MedicalCard) {
        prefs.medicalCardJson = EmergencyCardPolicy.encodeMedical(card)
        notice = "응급 의료 카드를 저장했어요 — 이 휴대폰에만 남습니다"
        notifyListeners()
    }

    fun clearMedicalCard() {
        prefs.medicalCardJson = ""
        notifyListeners()
    }
}
