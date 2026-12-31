package com.balni.translator.phone

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.balni.translator.shared.audio.AdaptiveVadDetector
import com.balni.translator.shared.audio.ListenRangePolicy
import com.balni.translator.shared.audio.PcmAudio
import com.balni.translator.shared.audio.UtteranceChunker
import com.balni.translator.shared.v172.MicCapturePolicy
import com.balni.translator.shared.v172.MicSourceMode
import com.balni.translator.shared.v172.MicSourcePolicy
import com.balni.translator.shared.protocol.ApkStartInfo
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.turn.EchoGuard
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.update.ApkTransfer
import com.balni.translator.shared.update.ReleaseInfo
import com.balni.translator.shared.update.UpdatePolicy
import com.balni.translator.shared.v174.ChunkerTailPolicy
import com.balni.translator.shared.v174.MicDeathPolicy
import com.balni.translator.shared.v174.MicReleaseLatchPolicy
import com.balni.translator.shared.v174.MicSourceFallbackPolicy
import com.balni.translator.shared.v174.NoisyEnvPolicy
import com.balni.translator.shared.v174.PrerollBuffer
import com.balni.translator.shared.v174.SoftGainPolicy
import com.balni.translator.shared.v18.TtsTimeoutPolicy
import com.balni.translator.shared.v181.TtsQueueTtlPolicy
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 통역 세션 전경 서비스 (`foregroundServiceType="microphone"`).
 *
 * · **폰 마이크**(기본): `AudioRecord(VOICE_RECOGNITION, 16kHz 모노 PCM16)` + VAD(무음 0.7초 종료 · 최대 12초).
 * · **HFP/SCO 폴백**: `MODE_IN_COMMUNICATION` + `startBluetoothSco()` + `VOICE_COMMUNICATION` 소스.
 *   A2DP 가 끊기고 상대 말이 빔포밍으로 작아질 수 있어 내 말 전용 폴백임을 설정에 경고한다.
 * · **안경 직접 녹음**: 이 서비스는 폰 마이크를 열지 않고, 폰이 보낸 `mic_req` 로 안경이 보내는 PCM 조각을
 *   [TranslatorRuntime] 이 받아 VAD·번역한다(실기기 미확인).
 * · 통화 중(`MODE_IN_CALL`, HFP 가 아닐 때는 `MODE_IN_COMMUNICATION` 도) 마이크를 열지 않는다([EchoGuard]).
 * · TTS 는 기본 OFF — 켰을 때만 재생 중 마이크를 닫고 끝나면 300ms 쿨다운 뒤 연다.
 * · 정지·오류·`onTimeout()`·`onDestroy()` 에서 `AudioRecord`·Bluetooth SCO·TTS 를 즉시 반납한다.
 */
class TranslatorService : Service() {

    companion object {
        private const val TAG = "TranslatorService"
        private const val CHANNEL_ID = "translator_session"
        private const val NOTIFICATION_ID = 302
        private const val ACTION_START = "com.balni.translator.phone.action.START_SESSION"

        /** v1.7.4-RESTART-RACE-MIC-FIX-01: 서비스 인스턴스마다 고유 토큰 — 늦게 온 구 서비스 onDestroy 가 새 세션을 끝내지 않게 */
        private val nextServiceToken = AtomicLong(0)

        @Volatile
        var instance: TranslatorService? = null
            private set

        /** v1.2: 블루투스 이어폰 출력 가능 여부 — HUD 하단 `이어폰 TTS` 표시용 */
        @Volatile
        var earbudReady: Boolean = false

        fun startSession(context: Context) {
            try {
                val intent = Intent(context, TranslatorService::class.java).setAction(ACTION_START)
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                // v1.7.1-FGS-LIFECYCLE-FIX-01: 배경(안경 1탭)에서 FGS 기동이 거부되면 세션 상태를 룰백하고 안내한다
                Log.w(TAG, "통역 서비스 시작 실패: ${e.message}")
                TranslatorRuntime.onServiceStartFailed("지금은 배경에서 통역을 시작할 수 없어요 — 폰 앱을 열어 다시 시작해 주세요")
            }
        }

        fun stopSession(context: Context) {
            try {
                context.stopService(Intent(context, TranslatorService::class.java))
            } catch (_: Exception) {
            }
        }

        /** TTS 요청 — 기본 OFF, 재생 중 마이크 게이트. v1.2: 속도·이어폰 전용 지원. v1.4 #5: 현지어 TTS·목소리·속도
         *  v1.6-REPLY-SPEAKER-TTS-01: 스피커 버튼은 `force=true` 로 TTS 설정 OFF 여도 **현지어 답변 발음**을 읽어 준다.
         *  재생을 시작했으면 true, 못 했으면 false(호출부는 자동 화자 전환으로 폴백). */
        fun speak(
            context: Context,
            text: String,
            rate: Float = 1.0f,
            lang: String = "ko",
            pitch: Float = 1.0f,
            fallbackText: String = "",
            force: Boolean = false,
            /** v1.8 #4↔#10: 문장 단위 이어 읽기 — true 면 QUEUE_ADD(현재 읽는 문장 뒤에 쌓는다) */
            append: Boolean = false
        ): Boolean {
            val svc = instance ?: return false
            val rt = TranslatorRuntime
            // v1.5-CALL-MODE-01: 통화 중에는 기본 차단 — 전화 통역 모드를 명시적으로 켠 세션만 허용
            if ((!rt.prefs.ttsOn && !force) || (rt.echoGuard.callActive && !rt.echoGuard.callTranslationMode) || text.isBlank()) return false
            // v1.2: 이어폰 전용 — 블루투스 이어폰이 없으면 스피커로 내보내지 않는다
            val btOut = svc.hasBluetoothAudioOutput()
            earbudReady = btOut
            if (rt.prefs.earbudOnly && !btOut) {
                rt.notice = "이어폰이 연결되지 않아 읽지 않았어요 — 이어폰을 연결하거나 설정에서 이어폰 전용을 끄세요"
                rt.notifyListenersMain()
                return false
            }
            val now = System.currentTimeMillis()
            rt.echoGuard.onTtsStart(now)
            if (!append) rt.turnMachine.handle(TurnEvent.TTS_START)
            rt.sendStatus()
            rt.notifyListeners()
            svc.requestAudioFocus(true)
            val epoch = svc.ttsEpoch
            svc.mainHandler.post {
                // v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 정지·세션 세대 변경(에포크) 뒤에는 늦게 온 요청을 재생하지 않는다
                if (epoch != svc.ttsEpoch) return@post
                svc.doTts(text, rate, lang, pitch, fallbackText, append, createdAtMs = now)
            }
            return true
        }

        /** v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 정지·세션 종료 — 대기 중인 TTS 큐·지연 콜백·오디오 버퍼를 즉시 비운다 */
        fun flushTts(context: Context) {
            try { instance?.flushTtsQueue() } catch (_: Exception) {}
        }

        /** v1.8 #4↔#10: TTS 큐가 완전히 비었는가 — 큐 소진 시에만 에코 게이트 해제 */
        fun ttsPendingCount(context: Context): Int = instance?.ttsPendingUtterances ?: 0

        /** 안경 앱 APK 를 SPP 로 보내기 (수동 펌업 · 자동 펌업 공용) */
        fun pushGlassesApk(context: Context, file: File, release: ReleaseInfo) {
            val rt = TranslatorRuntime
            val link = rt.glassesLink ?: run {
                rt.notice = "안경이 연결되어 있지 않습니다"
                rt.notifyListeners()
                return
            }
            if (rt.linkClientCount() <= 0) {
                rt.notice = "안경이 연결되어 있지 않습니다"
                rt.notifyListeners()
                return
            }
            Thread {
                try {
                    val bytes = file.readBytes()
                    val chunks = ApkTransfer.totalChunks(bytes)
                    val sha = ApkTransfer.sha256Hex(bytes)
                    val info = ApkStartInfo(
                        totalSize = bytes.size.toLong(),
                        totalChunks = chunks,
                        sha256 = sha,
                        versionCode = release.versionCode,
                        versionName = release.versionName
                    )
                    // v1.7.2-APK-PUSH-FAIL-CHECK-01: 큐 넣기 실패(false)를 즉시 감지·중단 + 전체 전송 시간 상한
                    val startedAt = System.currentTimeMillis()
                    val maxTotalMs = 90_000L
                    if (link.broadcast(TranslatorCodec.encodeApkStart(info)) <= 0) throw IllegalStateException("안경 전송 큐에 넣지 못했습니다")
                    for (i in 0 until chunks) {
                        if (rt.linkClientCount() <= 0) throw IllegalStateException("안경 연결이 끊겼습니다")
                        if (System.currentTimeMillis() - startedAt > maxTotalMs) throw IllegalStateException("안경 앱 전송 시간이 너무 오래 걸려 중단했습니다")
                        val b64 = ApkTransfer.encodeChunk(bytes, i)
                        if (link.broadcast(TranslatorCodec.encodeApkChunk(i, b64)) <= 0) throw IllegalStateException("안경 전송 큐가 가득 찼습니다(${i}/${chunks})")
                        if (i % 8 == 0) Thread.sleep(12)
                    }
                    if (link.broadcast(TranslatorCodec.encodeApkEnd()) <= 0) throw IllegalStateException("안경 전송 마무리 큐 실패")
                    // v1.1: 버전 갱신은 안경 `apk_result` 성공 확인 후로 미룬다
                    rt.pendingPushedGlassesVersionCode = release.versionCode
                    rt.notice = "안경 앱 전송 중… 안경 화면의 설치·검증 결과를 기다립니다"
                    rt.notifyListenersMain()
                    Log.i(TAG, "안경 앱 전송 완료: ${file.name} ${chunks}조각")
                } catch (e: Exception) {
                    Log.w(TAG, "안경 앱 전송 실패: ${e.message}")
                    rt.notice = UpdatePolicy.transferFailedText(e.message ?: "")
                    rt.notifyListenersMain()
                }
            }.start()
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val recording = AtomicBoolean(false)
    private var recordThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    @Volatile private var activePath: MicPath = MicPath.PHONE
    /** v1.7.4-RESTART-RACE-MIC-FIX-01: 이 서비스 인스턴스의 고유 토큰 */
    private val serviceToken: Long = nextServiceToken.incrementAndGet()
    /** v1.7.4: 마이크 개방·해제를 직렬화하는 단일 마이크 워커(메인 스레드 대기 금지) */
    private val micWorker: java.util.concurrent.ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(r, "translator-mic").apply { isDaemon = true } }
    /** 이전 AudioRecord release 완료 신호 — 새 레코드 개방 전 워커에서만 최대 250ms 기다린다 */
    @Volatile private var micReleasedLatch: CountDownLatch? = null
    /** v1.7.4-MIC-SOURCE-FALLBACK-RESET-01: 세션 안에서 마지막으로 발화를 잡은 소스 — 일시정지 뒤 재개 때 이 소스부터 */
    @Volatile private var preferredMicSource: Int = -1
    private enum class MicLoopResult { STOPPED, SWITCH_NEXT, MIC_DIED, RESTART_POLICY }

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingTts: PendingTts? = null
    private var ttsInitFailed = false
    private data class PendingTts(val text: String, val rate: Float, val lang: String, val pitch: Float, val fallbackText: String, val append: Boolean, val createdAtMs: Long = 0L)
    /** v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 세션 세대(에포크) — 정지·세션 종료 때 올리고, 이전 에포크의 지연 TTS 요청·onDone 콜백을 모두 무시한다 */
    @Volatile private var ttsEpoch = 0
    /** v1.8 #4↔#10: 아직 재생이 끝나지 않은 TTS 문장 수 — 0 이 되는 순간에만 에코 게이트 해제 */
    private var ttsPendingUtterances = 0
    private val ttsCounter = java.util.concurrent.atomic.AtomicInteger(0)
    private var ttsTimeout: Runnable? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: android.media.AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            try { tts?.stop() } catch (_: Exception) {}
            endTtsGate()
        }
    }

    /** 통역 세션·TTS 동안 오디오 포커스(일시적 duck)를 잡고, 끝나면 반납한다(v1.1 / v1.2 transient TTS) */
    private fun requestAudioFocus(transient: Boolean = false) {
        try {
            val am = audioManager ?: (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.also { audioManager = it }
            am ?: return
            if (focusRequest == null) {
                focusRequest = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setOnAudioFocusChangeListener(focusListener)
                    .setWillPauseWhenDucked(false)
                    .build()
            }
            am.requestAudioFocus(focusRequest!!)
            if (transient) ttsFocusHeld = true
        } catch (_: Exception) {}
    }

    private var ttsFocusHeld = false

    /** v1.2: TTS가 끝나면 블루투스 오디오 포커스를 즉시 반납한다(세션이 꺼져 있을 때) */
    private fun releaseTtsAudioFocus() {
        if (!ttsFocusHeld) return
        ttsFocusHeld = false
        if (!TranslatorRuntime.sessionActive) abandonAudioFocus()
    }

    /** 블루투스 이어폰(일반 A2DP/SCO/BLE) 출력이 연결되어 있는가 */
    private fun hasBluetoothAudioOutput(): Boolean = try {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    } catch (_: Exception) { false }

    private fun abandonAudioFocus() {
        try {
            val am = audioManager ?: (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
            val req = focusRequest
            if (am != null && req != null) am.abandonAudioFocusRequest(req)
        } catch (_: Exception) {}
    }

    override fun onCreate() {
        super.onCreate()
        TranslatorRuntime.init(this)
        // v1.7.4-RESTART-RACE-MIC-FIX-01: 새 서비스 토큰을 런타임에 등록 — 이 토큰이 최신일 때만 세션을 끝낼 수 있다
        TranslatorRuntime.onServiceCreated(serviceToken)
        instance = this
        createChannel()
        initTts()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        TranslatorRuntime.init(this)
        // v1.7.1-FGS-LIFECYCLE-FIX-01: 세션이 없거나 시스템 재시작(intent==null)이면 좀비 알림·마이크를 남기지 않고 닫는다
        if (!TranslatorRuntime.sessionActive || intent == null) {
            Log.i(TAG, "세션 비활성·재시작 인텐트(null) — 통역 서비스를 종료합니다")
            try { cleanupAudio() } catch (_: Exception) {}
            try { stopForegroundCompat() } catch (_: Exception) {}
            stopSelf()
            try { if (TranslatorRuntime.sessionActive) TranslatorRuntime.onServiceStopped(serviceToken) } catch (_: Exception) {}
            return START_NOT_STICKY
        }
        TranslatorRuntime.onServiceCreated(serviceToken)
        try {
            startForeground(NOTIFICATION_ID, buildNotification())
            requestAudioFocus()
            val path = TranslatorRuntime.prefs.micPath
            activePath = path
            if (path.usesGlassesMic) {
                // 안경 앱이 직접 녹음 — 폰 마이크는 열지 않는다
                stopPhoneMic()
            } else {
                startPhoneMic(path)
            }
            TranslatorRuntime.updateGlassesMicRequest()
            return START_STICKY
        } catch (e: Exception) {
            Log.w(TAG, "통역 서비스 시작 오류: ${e.message}")
            // v1.7.1: FGS 기동 예외 — 세션을 룰백하고 안내한다(안경 1탭 뒤 상태 고착 방지)
            try { cleanupAudio() } catch (_: Exception) {}
            try { stopForegroundCompat() } catch (_: Exception) {}
            TranslatorRuntime.onServiceStartFailed("통역 서비스를 시작하지 못했어요 — 폰 앱을 열어 다시 시작해 주세요")
            stopSelf()
            return START_NOT_STICKY
        }
    }

    override fun onDestroy() {
        cleanupAudio()
        abandonAudioFocus()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = null
        ttsReady = false
        // v1.7.4-RESTART-RACE-MIC-FIX-01: 새 서비스 인스턴스가 이미 instance 를 잡았으면 옛 onDestroy 가 지우지 않는다
        if (instance === this) instance = null
        // v1.7.1-FGS-LIFECYCLE-FIX-01 + v1.7.4: 최신 토큰일 때만 런타임 세션을 종료한다(정상 종료 뒤에는 no-op)
        try { TranslatorRuntime.onServiceStopped(serviceToken) } catch (_: Exception) {}
        try { micWorker.shutdown() } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "통역 서비스 onTimeout(startId=$startId, type=$fgsType) — 안전 종료")
        try {
            cleanupAudio()
            TranslatorRuntime.onServiceStopped(serviceToken)
            if (instance === this) instance = null
            stopForegroundCompat()
            stopSelf()
        } catch (_: Exception) {
            try { stopSelf() } catch (_: Exception) {}
        }
    }

    private fun stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
            else @Suppress("DEPRECATION") stopForeground(true)
        } catch (_: Exception) {
        }
    }

    private fun cleanupAudio() {
        // v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 서비스 종료 시 대기 TTS·지연 핸들러·엔진 큐를 즉시 비운다
        try { flushTtsQueue() } catch (_: Exception) {}
        stopPhoneMic()
        try { TranslatorRuntime.glassesLink?.broadcast(TranslatorCodec.encodeMicRequest(false)) } catch (_: Exception) {}
        TranslatorRuntime.glassesMicRequested = false
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "통역 세션", NotificationManager.IMPORTANCE_LOW).apply {
                description = "마이크로 통역하는 동안 유지되는 알림"
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val rt = TranslatorRuntime
        val text = if (rt.idlePaused) com.balni.translator.shared.turn.IdlePausePolicy.NOTIFICATION_PAUSED
        else if (rt.prefs.quietMode) "🤫 조용한 곳 모드 · ${rt.prefs.micPath.label} · ${UiPolicy.turnLabel(rt.turnMachine.turn)}"
        else if (rt.echoGuard.callActive && rt.echoGuard.callTranslationMode) "☎ 전화 통역 모드 · ${UiPolicy.turnLabel(rt.turnMachine.turn)}"
        else "● 통역 중 · ${rt.prefs.micPath.label} · ${UiPolicy.turnLabel(rt.turnMachine.turn)}"
        val pending = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Balni 양방향 통역")
            .setContentText(text)
            .setContentIntent(pending)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    /** v1.4 #21: 무음 대기 진입/재개 때 전경 알림 문구를 바로 갱신한다 */
    fun refreshNotification() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification())
            }
        } catch (_: Exception) {}
    }

    /** TTS 를 끄고 게이트를 바로 푼다 (설정에서 TTS OFF 로 바꿨을 때) */
    fun stopServiceTts() {
        try { tts?.stop() } catch (_: Exception) {}
        endTtsGate()
    }

    /** 안경에 직접 녹음 시작/정지 요청 보내기 */
    fun requestGlassesMic(on: Boolean) {
        try {
            TranslatorRuntime.glassesLink?.broadcast(TranslatorCodec.encodeMicRequest(on))
        } catch (_: Exception) {
        }
    }

    /** v1.8 S2-T02: 세션 중 듣기 범위·대상 언어가 바뀌면 마이크 루프만 다시 열어 VAD·청커를 새 설정으로 만든다(메인 스레드 무대기) */
    fun restartPhoneMicForPolicy() {
        try {
            if (activePath.usesGlassesMic) return
            if (!TranslatorRuntime.sessionActive || TranslatorRuntime.feedbackMicActive) return
            stopPhoneMic()
            startPhoneMic(activePath)
        } catch (e: Exception) {
            Log.w(TAG, "정책 변경 마이크 재시작 실패: ${e.javaClass.simpleName}")
        }
    }

    /** v1.6-VOICE-FEEDBACK-TAB-01: `음성제보` 녹음이 마이크를 쓸 동안 폰 마이크 루프만 잠시 멈춘다(세션 유지) */
    fun suspendPhoneMic() {
        try {
            if (activePath.usesGlassesMic) return
            stopPhoneMic()
        } catch (e: Exception) {
            Log.w(TAG, "음성제보용 마이크 일시 해제 실패: ${e.javaClass.simpleName}")
        }
    }

    /** v1.6: `음성제보` 녹음이 끝나면 폰 마이크 루프를 다시 연다 */
    fun resumePhoneMic() {
        try {
            if (activePath.usesGlassesMic) {
                TranslatorRuntime.updateGlassesMicRequest()
                return
            }
            if (TranslatorRuntime.sessionActive && !recording.get() && !TranslatorRuntime.feedbackMicActive) startPhoneMic(activePath)
        } catch (e: Exception) {
            Log.w(TAG, "음성제보 뒤 마이크 재개 실패: ${e.javaClass.simpleName}")
        }
    }

    // ── 폰 마이크 / HFP 루프 ───────────────────────────────────────────

    private fun startPhoneMic(path: MicPath) {
        if (recording.get()) return
        recording.set(true)
        val gen = micGeneration.incrementAndGet()
        // v1.7.4-RESTART-RACE-MIC-FIX-01: 마이크 개방·해제는 단일 마이크 워커에서 직렬화한다.
        //  이전 AudioRecord release 완료(latch)를 워커에서만 최대 250ms 기다린다 — 메인 스레드는 절대 대기하지 않는다.
        micWorker.execute {
            val prev = micReleasedLatch
            if (prev != null) {
                try { prev.await(MicReleaseLatchPolicy.MAX_WAIT_MS, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {}
            }
            if (!recording.get() || gen != micGeneration.get()) return@execute
            micReleasedLatch = CountDownLatch(1)
            micLoop(path, gen)
        }
    }

    private fun stopPhoneMic() {
        recording.set(false)
        // v1.7.2-SUSPEND-MIC-NONBLOCK-01: 메인 스레드 join(500) 제거 — 비동기 stop + 세대 토큰으로 즉시 반환(<50ms)
        micGeneration.incrementAndGet()
        val rec = audioRecord
        audioRecord = null
        // v1.7.4: stop/release 는 마이크 워커에서 직렬 실행하고 완료되면 latch 를 센다(메인 스레드 무대기)
        try {
            micWorker.execute {
                try { rec?.stop() } catch (_: Exception) {}
                try { rec?.release() } catch (_: Exception) {}
                micReleasedLatch?.countDown()
                releaseScoOnly()
            }
        } catch (_: Exception) {
            try { rec?.stop() } catch (_: Exception) {}
            try { rec?.release() } catch (_: Exception) {}
            micReleasedLatch?.countDown()
            releaseScoOnly()
        }
        recordThread = null
    }

    private var activeMicSource: Int = MicSourcePolicy.SRC_VOICE_RECOGNITION
    private val micGeneration = java.util.concurrent.atomic.AtomicInteger(0)

    private fun releaseScoOnly() {
        if (activePath == MicPath.HFP) {
            try {
                val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                am?.stopBluetoothSco()
                am?.isBluetoothScoOn = false
                am?.mode = AudioManager.MODE_NORMAL
            } catch (_: Exception) {}
        }
    }

    private fun releaseRecordAndSco() {
        val rec = audioRecord
        audioRecord = null
        try { rec?.release() } catch (_: Exception) {}
        releaseScoOnly()
    }

    @SuppressLint("MissingPermission")
    private fun micLoop(path: MicPath, gen: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (path == MicPath.HFP) {
            try {
                am?.mode = AudioManager.MODE_IN_COMMUNICATION
                am?.startBluetoothSco()
                am?.isBluetoothScoOn = true
            } catch (e: Exception) {
                Log.w(TAG, "HFP/SCO 시작 실패: ${e.message}")
            }
        }
        val rt = TranslatorRuntime
        // v1.7.2-MIC-LEVEL-METER-AND-SOURCE-P0-01: 기기별 저이득 VOICE_RECOGNITION 대신 MIC 선택/자동 폴백
        // v1.7.3-VAD-NOISEFLOOR-SPIKE-TABLET-FIX-01: `주변 전체`(WIDE) 모드는 원거리·외부 스피커에 유리한 MIC 우선
        val sourceMode = rt.prefs.micSourceMode
        val wideRange = ListenRangePolicy.normalize(rt.prefs.listeningRange) == ListenRangePolicy.WIDE
        val sources = MicSourcePolicy.sourcesFor(sourceMode, hfp = path == MicPath.HFP, wide = wideRange)
        val minBuf = AudioRecord.getMinBufferSize(PcmAudio.DEFAULT_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // v1.7.4-MIC-SOURCE-FALLBACK-RESET-01: 일시정지 뒤 재개 때 마지막으로 발화를 잡은 소스부터 시작 — 원소스 회귀 방지
        var idx = MicSourceFallbackPolicy.startIndex(sources, preferredMicSource)
        var recoveries = 0
        while (recording.get() && gen == micGeneration.get() && idx < sources.size) {
            val source = sources[idx]
            activeMicSource = source
            val rec = try {
                AudioRecord(
                    source,
                    PcmAudio.DEFAULT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf, 12800)
                )
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord 생성 실패(${MicSourcePolicy.sourceLabel(source)}): ${e.message}")
                null
            }
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                try { rec?.release() } catch (_: Exception) {}
                if (idx + 1 < sources.size) { idx++; continue }
                recording.set(false)
                mainHandler.post {
                    rt.notice = "폰 마이크를 열지 못했습니다 — 마이크 권한을 확인해 주세요"
                    rt.notifyListeners()
                }
                micReleasedLatch?.countDown()
                return
            }
            audioRecord = rec
            try {
                rec.startRecording()
            } catch (e: Exception) {
                Log.w(TAG, "녹음 시작 실패: ${e.message}")
                try { rec.release() } catch (_: Exception) {}
                if (audioRecord === rec) audioRecord = null
                if (idx + 1 < sources.size) { idx++; continue }
                recording.set(false)
                micReleasedLatch?.countDown()
                return
            }
            val result = runMicCapture(rec, path, source, sourceMode, gen, wideRange)
            try { rec.stop() } catch (_: Exception) {}
            if (audioRecord === rec) audioRecord = null
            try { rec.release() } catch (_: Exception) {}
            micReleasedLatch?.countDown()
            if (result == MicLoopResult.SWITCH_NEXT) {
                if (idx + 1 < sources.size) { idx++; continue }
                break
            }
            if (result == MicLoopResult.RESTART_POLICY) {
                // v1.8 S2-T02: 듣기 범위·대상 언어 변경 — 같은 소스로 VAD·청커만 새 설정으로 다시 시작
                continue
            }
            if (result == MicLoopResult.MIC_DIED) {
                // v1.7.4-MIC-DEATH-RECOVER-01: rec.read<0/예외 — 같은 세대·녹음 중이면 자동 재개(최대 MAX_RECOVER 회)
                if (MicDeathPolicy.shouldRecover(recoveries, recording.get(), gen == micGeneration.get())) {
                    recoveries++
                    Log.w(TAG, "마이크 오류 감지 — 자동 재개($recoveries/${MicDeathPolicy.MAX_RECOVER})")
                    mainHandler.post {
                        rt.notice = MicDeathPolicy.NOTICE_RECOVERED
                        rt.notifyListeners()
                    }
                    continue
                }
                recording.set(false)
                mainHandler.post {
                    rt.notice = MicDeathPolicy.NOTICE_FAILED
                    rt.notifyListeners()
                }
                break
            }
            break
        }
        micReleasedLatch?.countDown()
        releaseScoOnly()
    }

    /** 마이크 캡처 본체 — SWITCH_NEXT(자동 폴백) · MIC_DIED(read<0/예외 복구 대상) · STOPPED */
    @SuppressLint("MissingPermission")
    private fun runMicCapture(rec: AudioRecord, path: MicPath, source: Int, sourceMode: MicSourceMode, gen: Int, wideRange: Boolean = false): MicLoopResult {
        val rt = TranslatorRuntime
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        // v1.4 #19: 듣기 범위 프리셋 — VAD 문턱·발화 종료 대기·최대 발화 길이 (v1.7.2: 독일어·일본어는 종료 무음 1.1초)
        val listenLang = rt.currentListenLang()
        val listenRangeKey = rt.prefs.listeningRange
        val range = ListenRangePolicy.vadParams(listenRangeKey, listenLang)
        val vad = AdaptiveVadDetector(
            baseThresholdRms = range.baseThresholdRms,
            noiseMultiplier = range.noiseMultiplier,
            endSilenceMs = range.endSilenceMs,
            minSpeechMs = range.minSpeechMs,
            // v1.5-DATA-SAVER-01: 데이터 절약 중에는 발화 상한을 15초로 줄인다
            maxUtteranceMs = com.balni.translator.shared.audio.DataSaverPolicy.maxUtteranceMs(rt.prefs.dataSaverOn, range.maxUtteranceMs),
            // v1.7.4-NOISY-ENV-SNR-GATE-01: SNR 2프레임 연속 게이트(50ms 서브프레임 × 2 = 100ms)
            snrGateFrames = NoisyEnvPolicy.SNR_GATE_FRAMES
        )
        val buf = ByteArray(3200) // 100ms
        val drainBuf = ByteArray(3200)
        var out: ByteArrayOutputStream? = null
        var utteranceTurn = rt.turnMachine.turn
        // v1.7-FAST-SPEECH-STREAM-CHUNK-01 ②: 긴 연속 발화를 호흡 틈(4.5초 뒤)에서 앞부분부터 먼저 보낸다
        // v1.7.2-GERMAN-LONG-SPLIT-FIX-01: 독일어·일본어는 최소 분할 8.5초·문장 끝 우선
        // v1.8 #4 v1.7.4-SIMULTANEOUS-STREAM-A-01: 1:1·주변 전체는 짧은 슬라이딩 구간(1.5초 · dip 120ms · ratio 0.70 · max 4초)
        val chunkSpec = ListenRangePolicy.chunkSpec(listenLang)
        val chunker = UtteranceChunker(
            minChunkMs = chunkSpec.minChunkMs,
            dipFramesMs = chunkSpec.dipFramesMs,
            dipRatio = chunkSpec.dipRatio,
            maxChunkMs = chunkSpec.maxChunkMs
        )
        // v1.7.1-CHUNK-DROP-FIX-01: 같은 발화 안의 조각 번호(0 = 첫 조각)와 뒷조각을 계속 듣는 중인가
        var utterancePart = 0
        var continuingUtterance = false
        var lockDrainFrames = 0
        var idleSoundStreak = 0
        // v1.7.2-TRANSLATING-CAPTURE-DROP-FIX-01: 번역 중 시작한 다음 발화가 결과가 먼저 와도 끝까지 수신
        var captureArmedWhileTranslating = false
        // v1.7.2-MIC-LEVEL-METER-AND-SOURCE-P0-01: 저이득 자동 폴백 측정 + 실시간 음량 보고
        var elapsedMs = 0
        var maxRmsSoFar = 0.0
        var lastMeterAt = 0L
        var lastMeterRms = -1
        // v1.7.4-SOFT-VOICE-GAIN-THRESHOLD-01: 소프트 게인(1~6×) · 실제 300ms 프리롤 링버퍼
        val preroll = PrerollBuffer(300)
        var rawNoise = SoftGainPolicy.INITIAL_RAW_NOISE
        // v1.7.4-CHUNKER-TAIL-SILENCE-REQ-01: 이번 버퍼에서 문턱을 넘은 유성 시간 — 꼬리 침묵만 있는 final 차단
        var voicedMsInBuffer = 0
        // v1.7.4-NOISY-ENV-SNR-GATE-01: 이번 발화 버퍼의 프레임 RMS(평탄 지속 소음 판정)
        val segmentRms = ArrayList<Double>()
        var utteranceFlatNoise = false
        // v1.7.4-MIC-SOURCE-FALLBACK-RESET-01: 이 소스에서 발화가 한 번이라도 잡혔는가(약한 이득 폴백 판정용)
        var sawSpeechInSource = false
        var micDied = false

        fun releaseChunkLatch() { micReleasedLatch?.countDown() }

        fun postChunk(bytes: ByteArray) {
            val part = utterancePart++
            val turn = utteranceTurn
            continuingUtterance = true
            if (bytes.size >= PcmAudio.BYTES_PER_MS * 250) {
                mainHandler.post { rt.onUtteranceChunk(turn, bytes, PcmAudio.DEFAULT_SAMPLE_RATE, part) }
            }
        }

        fun postFinal(bytes: ByteArray) {
            val part = utterancePart
            val turn = utteranceTurn
            utterancePart = 0
            continuingUtterance = false
            if (bytes.size >= PcmAudio.BYTES_PER_MS * 250) {
                mainHandler.post { rt.onUtterance(turn, bytes, PcmAudio.DEFAULT_SAMPLE_RATE, part) }
            }
        }

        fun resetCapture() {
            vad.reset()
            chunker.reset()
            out = null
            utterancePart = 0
            continuingUtterance = false
            captureArmedWhileTranslating = false
            voicedMsInBuffer = 0
            segmentRms.clear()
            utteranceFlatNoise = false
            preroll.clear()
            rt.onMicSpeechActivity(false)
        }

        fun reportMeter(rms: Double, speaking: Boolean, nowMs: Long) {
            if (nowMs - lastMeterAt < 120L) return
            lastMeterAt = nowMs
            val quant = (rms / 5).toInt() * 5
            if (quant == lastMeterRms && !speaking) return
            lastMeterRms = quant
            val th = vad.currentThreshold()
            val state = com.balni.translator.shared.v172.MicMeterPolicy.captureState(
                sessionActive = rt.sessionActive,
                idlePaused = rt.idlePaused,
                feedbackMicActive = rt.feedbackMicActive,
                micShouldBeOpen = rt.turnMachine.micShouldBeOpen(),
                pendingRequest = rt.pendingRequest,
                readingLocked = rt.echoGuard.isReadingLocked(nowMs),
                ttsPlaying = rt.echoGuard.ttsPlaying,
                callActive = rt.echoGuard.callActive,
                speaking = speaking || vad.speaking,
                rms = rms,
                threshold = th,
                translating = rt.turnMachine.state == TurnState.TRANSLATING
            )
            rt.updateMicMeter(
                rms, th, state, MicSourcePolicy.sourceLabel(activeMicSource),
                vad.noiseFloor, vad.maxNoiseFloor, vad.thresholdCapped
            )
        }

        /** 50ms 서브프레임 하나를 처리한다 — 게인 적용 → VAD → 프리롤/버퍼/청커 → 꼬리 침묵·평탄 소음 차단 */
        fun processFrame(off: Int, n: Int) {
            val frameMs = (n / PcmAudio.BYTES_PER_MS).coerceAtLeast(10)
            val rawRms = PcmAudio.rms(buf, off, n)
            // v1.7.4: 게인 도메인 1개 — VAD·RMS·전송 PCM·폴백 판정 모두 이 증폭값을 쓴다
            val gain = SoftGainPolicy.gainFor(rawNoise)
            val gained = SoftGainPolicy.applyGain(buf, off, n, gain)
            val rms = PcmAudio.rms(gained, 0, gained.size)
            // v1.8-GEMINI-LIVE-TRANSLATE-WS-01: Live 모드면 게인 적용 PCM 을 20ms 프레임으로 서버에 바로 올린다
            rt.feedLiveAudio(gained, 0, gained.size)
            rawNoise = SoftGainPolicy.trackNoise(rawNoise, rawRms, vad.speaking)
            val ev = vad.onFrame(rms, frameMs)
            // v1.7.3-CONTINUOUS-TRANSLATE-DEFER-REPLY-01: 상대 발화가 계속되는 중인지 런타임에 보고(중간엔 답변힌트 억제)
            rt.onMicSpeechActivity(vad.speaking)
            val nowMs = System.currentTimeMillis()
            reportMeter(rms, ev == AdaptiveVadDetector.Event.SPEECH_START, nowMs)
            when (ev) {
                AdaptiveVadDetector.Event.SPEECH_START -> {
                    sawSpeechInSource = true
                    preferredMicSource = source
                    utteranceTurn = rt.turnMachine.turn
                    out = ByteArrayOutputStream()
                    // v1.7.4: 디지털 무음 150ms 대신 실제 프리롤 300ms 를 앞에 붙인다(첫 음절 손실 방지)
                    val pre = preroll.snapshot()
                    if (pre.isNotEmpty()) out!!.write(pre)
                    out!!.write(gained)
                    chunker.reset()
                    utterancePart = 0
                    continuingUtterance = false
                    captureArmedWhileTranslating = false
                    voicedMsInBuffer = frameMs
                    segmentRms.clear()
                    segmentRms.add(rms)
                    utteranceFlatNoise = false
                }
                AdaptiveVadDetector.Event.UTTERANCE_END, AdaptiveVadDetector.Event.TOO_LONG -> {
                    val bytes = out?.toByteArray()
                    vad.reset()
                    chunker.reset()
                    out = null
                    captureArmedWhileTranslating = false
                    if (bytes != null) {
                        val tailVerdict = NoisyEnvPolicy.analyze(segmentRms, frameMs)
                        if (utteranceFlatNoise || NoisyEnvPolicy.shouldDrop(tailVerdict)) {
                            // v1.7.4-NOISY-ENV-SNR-GATE-01: 평탄 지속 소음은 Gemini 로 보내지 않는다
                            if (tailVerdict.isFlatNoise) vad.applyFlatNoiseCeiling(tailVerdict.meanRms)
                            mainHandler.post {
                                rt.notice = NoisyEnvPolicy.NOISY_NOTICE
                                rt.notifyListenersMain()
                            }
                            utterancePart = 0
                            continuingUtterance = false
                        } else if (ChunkerTailPolicy.shouldSendFinal(voicedMsInBuffer, utterancePart)) {
                            postFinal(bytes)
                        } else {
                            // v1.7.4-CHUNKER-TAIL-SILENCE-REQ-01: chunk 뒤 남은 침묵(0.4~0.8초)은 final 로 중복 전송하지 않는다
                            utterancePart = 0
                            continuingUtterance = false
                        }
                    } else {
                        utterancePart = 0
                        continuingUtterance = false
                    }
                    voicedMsInBuffer = 0
                    segmentRms.clear()
                    utteranceFlatNoise = false
                }
                else -> if (vad.speaking && out != null) {
                    out!!.write(gained)
                    if (rms >= vad.currentThreshold()) voicedMsInBuffer += frameMs
                    segmentRms.add(rms)
                    // v1.7 ②: 4.5초를 넘긴 발화에 180ms 짧은 호흡·에너지 저하 틈이 오면 앞부분을 먼저 보낸다(25초 대기 방지)
                    // v1.8 #4: VAD 가 종료 대기(무음) 중인 프레임에서는 dip 을 세지 않는다(꼬리 침묵에서 먼저 잘리는 문제 방지)
                    if (chunker.onFrame(rms, frameMs, vad.currentThreshold(), inSilence = vad.silenceMsNow > 0)) {
                        val verdict = NoisyEnvPolicy.analyze(segmentRms, frameMs)
                        if ((utterancePart > 0 && utteranceFlatNoise) || NoisyEnvPolicy.shouldDrop(verdict)) {
                            // v1.7.4-NOISY-ENV-SNR-GATE-01: 평탄 지속 소음 chunk 도 전송 차단 + 세션 적응 상한
                            utteranceFlatNoise = true
                            if (verdict.isFlatNoise) vad.applyFlatNoiseCeiling(verdict.meanRms)
                            mainHandler.post {
                                rt.notice = NoisyEnvPolicy.NOISY_NOTICE
                                rt.notifyListenersMain()
                            }
                            out = ByteArrayOutputStream()
                            voicedMsInBuffer = 0
                            segmentRms.clear()
                            utterancePart++
                            continuingUtterance = true
                        } else {
                            val bytes = out!!.toByteArray()
                            out = ByteArrayOutputStream()
                            postChunk(bytes)
                            voicedMsInBuffer = 0
                            segmentRms.clear()
                        }
                    }
                }
            }
            // 다음 SPEECH_START 때 앞에 붙일 실제 프리롤 — 지금 처리한 프레임(게인 적용본)을 링버퍼에 보관
            preroll.push(gained, 0, gained.size, frameMs)
        }

        try {
            while (recording.get() && gen == micGeneration.get()) {
                // v1.8 S2-T02: 세션 중 듣기 범위·대상 언어가 바뀌으면 VAD·청커를 새 설정으로 다시 만든다
                if (rt.prefs.listeningRange != listenRangeKey || rt.currentListenLang() != listenLang) {
                    if (vad.speaking || out != null) resetCapture()
                    rt.onMicSpeechActivity(false)
                    releaseChunkLatch()
                    return MicLoopResult.RESTART_POLICY
                }
                val now = System.currentTimeMillis()
                // v1.4 #21: 무음 자동 일시정지 — 마이크는 읽기만 하면서 소리 감지 때 재개한다
                if (rt.idlePaused) {
                    if (vad.speaking || out != null) resetCapture()
                    try {
                        val n = rec.read(drainBuf, 0, drainBuf.size)
                        if (n > 0) {
                            val rms = PcmAudio.rms(drainBuf, 0, n) * SoftGainPolicy.gainFor(rawNoise)
                            reportMeter(rms, false, now)
                            if (rms >= com.balni.translator.shared.turn.IdlePausePolicy.RESUME_SOUND_RMS) idleSoundStreak++ else idleSoundStreak = 0
                            if (com.balni.translator.shared.turn.IdlePausePolicy.soundResume(idleSoundStreak, rms)) {
                                idleSoundStreak = 0
                                mainHandler.post { rt.resumeFromIdle() }
                            }
                        } else Thread.sleep(20)
                    } catch (_: Exception) { Thread.sleep(30) }
                    continue
                }
                idleSoundStreak = 0
                val mode = try { am?.mode ?: 0 } catch (_: Exception) { 0 }
                if (path == MicPath.HFP) {
                    // 우리가 HFP 를 위해 MODE_IN_COMMUNICATION 을 쓴 것과 진짜 통화(MODE_IN_CALL)를 구분
                    rt.echoGuard.onCallActive(mode == AudioManager.MODE_IN_CALL, now)
                } else {
                    // v1.7.2-CALL-MODE-SHORT-CALL-OFF-01: 첫 5초 틱 전에 끝나는 짧은 통화도 종료 전이에서 바로 자동 OFF
                    val wasCallActive = rt.echoGuard.callActive
                    rt.echoGuard.onAudioMode(mode, now)
                    if (wasCallActive && !rt.echoGuard.callActive && rt.prefs.callTranslationMode) {
                        mainHandler.post { rt.onCallEndedAutoOff() }
                    }
                }
                // v1.7.1: 같은 발화의 뒷조각을 이어 듣는 동안에는 읽기 잠금만 허용(읽기 소리 에코 방지는 TTS·통화로 유지)
                val baseAllowed = rt.sessionActive && !rt.idlePaused && !rt.feedbackMicActive &&
                    (rt.echoGuard.canOpenMic(now) || (!rt.echoGuard.ttsPlaying && !rt.echoGuard.callActive && rt.echoGuard.isReadingLocked(now)))
                val normalMic = baseAllowed && rt.turnMachine.micShouldBeOpen() && !rt.pendingRequest
                // v1.7.1-UTTERANCE-QUEUE-FIX-01: 번역 중(TRANSLATING)에도 마이크를 닫지 않고 다음 발화를 VAD 로 모아 큐에 넣는다
                val translatingMic = baseAllowed && rt.pendingRequest && rt.turnMachine.state == TurnState.TRANSLATING
                // v1.7.1-CHUNK-DROP-FIX-01: 분할한 같은 발화의 뒷부분은 번역이 끝날 때까지 계속 모은다(버리지 않는다)
                val continuingMic = baseAllowed && continuingUtterance && vad.speaking && out != null
                // v1.7.2-TRANSLATING-CAPTURE-DROP-FIX-01: 번역 중 시작한 다음 발화는 결과가 먼저 와도 끝까지 받는다
                if (MicCapturePolicy.shouldArm(translatingMic, vad.speaking, out != null)) captureArmedWhileTranslating = true
                val armedMic = baseAllowed && MicCapturePolicy.shouldKeep(captureArmedWhileTranslating, vad.speaking, out != null)
                if (!(normalMic || translatingMic || continuingMic || armedMic)) {
                    if (vad.speaking || out != null) resetCapture()
                    // v1.1: 잠금·번역 중 들어온 소리는 계속 읽어 버린다 — 해제 직후 400ms 묵은 버퍼가 올라가지 않게
                    try {
                        val dn = rec.read(drainBuf, 0, drainBuf.size)
                        lockDrainFrames++
                        if (dn <= 0) Thread.sleep(20)
                    } catch (_: Exception) {
                        Thread.sleep(30)
                    }
                    continue
                }
                lockDrainFrames = 0
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) {
                    if (n < 0) { micDied = true; break } else continue
                }
                // v1.7.2: 자동 폴백 측정(음성 인식이 아예 0 이득이면 MIC 로 전환) — v1.7.4: 게인 도메인·발화 있었을 때만 약한 이득 폴백
                elapsedMs += (n / PcmAudio.BYTES_PER_MS).coerceAtLeast(10)
                val rmsNow = PcmAudio.rms(buf, 0, n) * SoftGainPolicy.gainFor(rawNoise)
                if (rmsNow > maxRmsSoFar) maxRmsSoFar = rmsNow
                if (MicSourceFallbackPolicy.allowed(sawSpeechInSource, maxRmsSoFar) &&
                    MicSourcePolicy.shouldFallbackToMic(sourceMode, source, elapsedMs, maxRmsSoFar, hfp = path == MicPath.HFP, wide = wideRange)) {
                    Log.i(TAG, "폰 마이크 저이득/약한 이득 감지 — 다음 소스로 자동 전환")
                    if (out != null || vad.speaking) resetCapture()
                    rt.onMicSpeechActivity(false)
                    return MicLoopResult.SWITCH_NEXT
                }
                // v1.7.4: 100ms 블록을 50ms 서브프레임 2개로 나눠 VAD 처리 — SNR 2프레임 게이트(100ms)·"Yes"(150ms) 감지
                if (n >= 3200) {
                    processFrame(0, 1600)
                    processFrame(1600, 1600)
                } else if (n > 1600) {
                    processFrame(0, 1600)
                    processFrame(1600, n - 1600)
                } else {
                    processFrame(0, n)
                }
                // 잠금·턴 전환이 일어나면 다음 루프에서 걸러진다
            }
        } catch (e: Exception) {
            if (recording.get() && gen == micGeneration.get()) {
                Log.w(TAG, "마이크 루프 오류 — 복구 대상: ${e.message}")
                micDied = true
            } else if (recording.get()) {
                Log.w(TAG, "마이크 루프 오류: ${e.message}")
            }
        }
        releaseChunkLatch()
        rt.onMicSpeechActivity(false)
        return if (micDied && recording.get() && gen == micGeneration.get()) MicLoopResult.MIC_DIED else MicLoopResult.STOPPED
    }

    // ── TTS (기본 OFF) ────────────────────────────────────────────────

    private fun initTts() {
        try {
            tts = TextToSpeech(this) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                ttsInitFailed = !ttsReady
                if (ttsReady) {
                    tts?.language = Locale.KOREAN
                    try {
                        // v1.2: 블루투스 이어폰으로 바로 나가게 미디어/음성 속성
                        tts?.setAudioAttributes(
                            android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                    } catch (_: Exception) {}
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) { mainHandler.post { onTtsUtteranceDone(utteranceId) } }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) { mainHandler.post { onTtsUtteranceDone(utteranceId) } }
                        override fun onError(utteranceId: String?, errorCode: Int) { mainHandler.post { onTtsUtteranceDone(utteranceId) } }
                    })
                    // v1.8 S2-T03: TTS 초기화 전에 들어온 첫 번역 문장을 준비되자마자 읽는다
                    pendingTts?.let { p ->
                        pendingTts = null
                        val epoch = ttsEpoch
                        mainHandler.post {
                            if (epoch == ttsEpoch) doTts(p.text, p.rate, p.lang, p.pitch, p.fallbackText, p.append, createdAtMs = p.createdAtMs)
                        }
                    }
                } else {
                    pendingTts = null
                    endTtsGate()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "TTS 초기화 실패: ${e.message}")
            ttsInitFailed = true
        }
    }

    /** v1.8 #4↔#10: 문장 하나가 끝났다 — 큐에 남은 문장이 0 일 때만 에코 게이트를 해제한다 */
    private fun onTtsUtteranceDone(utteranceId: String?) {
        // v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 정지·세션 세대 변경 뒤 늦게 오는 onDone 은 무시한다(재생 0건 유지)
        if (utteranceId != null && !TtsQueueTtlPolicy.isCurrentEpoch(utteranceId, ttsEpoch)) return
        ttsPendingUtterances = (ttsPendingUtterances - 1).coerceAtLeast(0)
        if (TtsTimeoutPolicy.shouldEndGate(ttsPendingUtterances)) endTtsGate()
    }

    /** v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 대기 TTS·지연 핸들러·엔진 큐를 지금 즉시 비운다 */
    fun flushTtsQueue() {
        ttsEpoch += 1
        pendingTts = null
        ttsPendingUtterances = 0
        ttsTimeout?.let { mainHandler.removeCallbacks(it) }
        ttsTimeout = null
        try { tts?.stop() } catch (_: Exception) {}
        releaseTtsAudioFocus()
    }

    private fun doTts(text: String, rate: Float = 1.0f, lang: String = "ko", pitch: Float = 1.0f, fallbackText: String = "", append: Boolean = false, createdAtMs: Long = 0L) {
        // v1.8.1 STOP-FLUSH-TTS-QUEUE-01: 생성 시각 기준 TTL 을 넘긴(오래 밀린) 문장은 재생하지 않고 버린다
        if (TtsQueueTtlPolicy.isStale(createdAtMs, System.currentTimeMillis())) {
            if (!append) {
                ttsPendingUtterances = 0
                endTtsGate()
            }
            return
        }
        val engine = tts
        if (!ttsReady || engine == null) {
            // v1.8 S2-T03: 초기화가 끝나기 전(200~800ms)이면 버리지 않고 보관 — onInit 성공 콜백에서 1회 재생
            //  (2초 안에 준비되지 않으면 포기하고 게이트를 열어 무한 LOCKED 방지)
            if (!ttsInitFailed && tts != null && pendingTts == null) {
                pendingTts = PendingTts(text, rate, lang, pitch, fallbackText, append, createdAtMs)
                val epoch = ttsEpoch
                mainHandler.postDelayed({
                    if (epoch != ttsEpoch) return@postDelayed
                    if (pendingTts != null) {
                        pendingTts = null
                        endTtsGate()
                    }
                }, 2_000L)
                return
            }
            endTtsGate()
            return
        }
        // v1.4 #5: 현지어 TTS — 그 언어 목소리가 없으면 한글 발음으로 폴백한다
        var say = text
        try {
            val tag = if (lang == "ko") "ko-KR" else com.balni.translator.shared.text.TtsVoice.localeTag(lang)
            val locale = Locale.forLanguageTag(tag)
            val avail = engine.setLanguage(locale)
            if (avail == TextToSpeech.LANG_MISSING_DATA || avail == TextToSpeech.LANG_NOT_SUPPORTED) {
                if (lang != "ko" && fallbackText.isNotBlank()) {
                    say = fallbackText
                    engine.setLanguage(Locale.KOREAN)
                    TranslatorRuntime.notice = "이 기기에 ${com.balni.translator.shared.text.TtsVoice.localeName(lang)} 목소리가 없어 한글 발음으로 읽었어요"
                    TranslatorRuntime.notifyListenersMain()
                } else {
                    engine.setLanguage(Locale.KOREAN)
                }
            }
        } catch (_: Exception) {}
        val id = TtsQueueTtlPolicy.utteranceId(ttsEpoch, ttsCounter.incrementAndGet())
        ttsPendingUtterances += 1
        if (!append) {
            // QUEUE_FLUSH 는 이전 문장을 버리므로 남은 문장 수를 이번 것 하나로 맞춘다
            ttsPendingUtterances = 1
            ttsTimeout?.let { mainHandler.removeCallbacks(it) }
            // v1.8 S2-T04: 155자+ 장문에서 타임아웃이 먼저 끝나 게이트가 열리던 25초 상한 → 60초
            val epoch = ttsEpoch
            val timeout = Runnable {
                if (epoch != ttsEpoch) return@Runnable
                ttsPendingUtterances = 0
                endTtsGate()
            }
            ttsTimeout = timeout
            mainHandler.postDelayed(timeout, TtsTimeoutPolicy.timeoutMs(say.length, rate))
        }
        try {
            // v1.8.7: 배속 1.65× 까지 TTS 에 전달(0.5~2.0 클램프)
            engine.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
            engine.setPitch(pitch.coerceIn(0.5f, 1.6f))
            engine.speak(say, if (append) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, id)
        } catch (_: Exception) {
            ttsPendingUtterances = (ttsPendingUtterances - 1).coerceAtLeast(0)
            if (TtsTimeoutPolicy.shouldEndGate(ttsPendingUtterances)) endTtsGate()
        }
    }

    private fun endTtsGate() {
        mainHandler.post {
            ttsTimeout?.let { mainHandler.removeCallbacks(it) }
            ttsTimeout = null
            ttsPendingUtterances = 0
            releaseTtsAudioFocus()
            val rt = TranslatorRuntime
            // v1.8 S2-T05: 블루투스(A2DP) 출력이면 실제 소리가 150~400ms 늦게 끝난다 — 쿨다운에 250ms 가산
            rt.echoGuard.onTtsEnd(System.currentTimeMillis(), hasBluetoothAudioOutput())
            rt.turnMachine.handle(TurnEvent.TTS_END)
            rt.refreshMicState()
            // v1.6-AUTO-TURN-HANDOFF-10S-01: 답장 TTS 가 끝났으면 0.4초 에코 가드 뒤 상대방 차례로 자동 전환
            rt.onTtsFinishedForHandoff()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
