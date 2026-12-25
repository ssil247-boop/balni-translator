package com.balni.translator.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.balni.translator.shared.audio.AdaptiveVadDetector
import com.balni.translator.shared.audio.PcmAudio
import com.balni.translator.shared.feedback.VoiceFeedbackMeta
import com.balni.translator.shared.feedback.VoiceFeedbackPolicy
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

/** v1.6-VOICE-FEEDBACK-TAB-01: `음성제보` 탭 상태 */
enum class FeedbackRecordState { IDLE, LISTENING, REVIEW, SAVING, SAVED, ERROR }

/**
 * v1.6-VOICE-FEEDBACK-TAB-01: **폰 앱 `음성제보` 탭**의 녹음·음성인식·저장 담당.
 *
 * · 탭을 열거나 `🎤 음성제보 시작`을 누르면 [TranslatorRuntime.beginFeedbackMic] 로 **통역 마이크를 일시 해제**
 *   (폰 마이크 루프 정지 · 안경 `mic_req off`)한 뒤, 이 제보 전용 녹음을 시작한다 → 마이크 충돌 방지.
 * · **Android 13(API 33)+**: `AudioRecord`(16kHz mono PCM16)가 마이크를 단독 점유해 녹음하고, 같은 PCM 을
 *   `ParcelFileDescriptor` 파이프(`EXTRA_AUDIO_SOURCE`)로 기기 `SpeechRecognizer` 에 흘려 실시간 STT 를 받는다
 *   (Chrome 이 쓰는 것과 같은 방식 — 인식기가 따로 마이크를 열지 않는다).
 *   · 녹음이 끝나면 같은 PCM 을 `M4aAudioEncoder` 로 **`.m4a`(AAC)** 로 로컬 저장.
 * · API 32 이하: `SpeechRecognizer` 가 직접 마이크를 쓰고, `onBufferReceived` PCM 이 오면 함께 저장(없으면 글만).
 * · **`"음성제보"` 또는 `"음성저장"`** 이 STT 글에 나오면 자동으로 녹음을 끝내고 **로컬 저장**
 *   (`filesDir/voice_feedback/translator_feedback_<epoch>.json|.m4a`). 수동 **저장/취소** 버튼도 있다.
 * · 저장된 제보는 앱을 종료할 때 [TranslatorFeedbackScheduler] 가 비공개 GitHub `translator-feedback/` 로 올린다.
 */
object TranslatorVoiceFeedback {

    private const val TAG = "VoiceFeedback"
    private const val SILENCE_END_MS = 2_500
    private val main = Handler(Looper.getMainLooper())

    @Volatile var state: FeedbackRecordState = FeedbackRecordState.IDLE
        private set
    @Volatile var statusText: String = "탭을 열면 바로 듣습니다 — 개선사항을 말해 주세요"
        private set
    @Volatile var partialText: String = ""
        private set
    @Volatile var lastSavedText: String = ""
        private set
    @Volatile var lastSavedAt: Long = 0L
        private set
    @Volatile var lastSavedHadAudio: Boolean = false
        private set
    @Volatile var lastErrorText: String = ""
        private set

    private var gen = 0
    private var recorder: FeedbackRecorder? = null
    private var pendingPcm: ByteArray? = null
    private var pendingText: String = ""
    private var pendingEngine: String = VoiceFeedbackMeta.STT_ENGINE_NONE
    private var autoSaveRequested = false
    private var autoTriggered = false
    private var appContext: Context? = null

    private fun notifyUi() {
        try { TranslatorRuntime.notifyListenersMain() } catch (_: Exception) {}
    }

    val isListening: Boolean get() = state == FeedbackRecordState.LISTENING
    val isReview: Boolean get() = state == FeedbackRecordState.REVIEW

    private fun feedbackDir(context: Context): File =
        File(context.applicationContext.filesDir, VoiceFeedbackPolicy.DIR_NAME).apply { mkdirs() }

    /** 로컬에 남아 있는 업로드 대기 음성제보 수 */
    fun pendingCount(context: Context): Int = try {
        feedbackDir(context).listFiles()?.filter { it.isFile }?.map { it.name }?.let { VoiceFeedbackPolicy.pendingJsonNames(it).size } ?: 0
    } catch (_: Exception) { 0 }

    fun pendingAudioCount(context: Context): Int = try {
        feedbackDir(context).listFiles()?.count { it.isFile && it.name.endsWith(".m4a") } ?: 0
    } catch (_: Exception) { 0 }

    /** 탭 열기·`🎤 음성제보 시작` — 통역 마이크를 잠시 풀고 제보 듣기 시작 */
    fun start(context: Context): Boolean {
        val app = context.applicationContext ?: context
        appContext = app
        if (state == FeedbackRecordState.LISTENING) return true
        if (state == FeedbackRecordState.SAVING) return false
        val micOk = try {
            ContextCompatCheck.hasRecordAudio(app)
        } catch (_: Exception) { false }
        if (!micOk) {
            state = FeedbackRecordState.ERROR
            lastErrorText = "마이크 권한이 필요합니다 — 권한을 허용해 주세요"
            statusText = lastErrorText
            notifyUi()
            return false
        }
        pendingPcm = null
        pendingText = ""
        autoSaveRequested = false
        autoTriggered = false
        partialText = ""
        lastErrorText = ""
        state = FeedbackRecordState.LISTENING
        statusText = "듣는 중… 개선사항을 말하고 '음성제보' 또는 '음성저장'이라고 말하세요"
        // 통역 마이크 일시 해제 — 폰 마이크 루프 정지 + 안경 mic_req off, 통역 세션 상태는 유지
        TranslatorRuntime.beginFeedbackMic()
        val myGen = ++gen
        val rec = FeedbackRecorder(
            context = app,
            gen = myGen,
            onPartial = { text -> main.post { if (myGen == gen) handlePartial(text) } },
            onFinal = { text, engine -> main.post { if (myGen == gen) handleFinal(text, engine) } },
            onError = { msg -> main.post { if (myGen == gen) handleError(msg) } }
        )
        recorder = rec
        val started = try { rec.start() } catch (e: Exception) {
            Log.w(TAG, "제보 녹음 시작 실패: ${e.javaClass.simpleName}")
            false
        }
        if (!started) {
            recorder = null
            state = FeedbackRecordState.ERROR
            lastErrorText = "음성제보 녹음을 시작하지 못했어요 — 마이크 권한·다른 앱의 마이크 사용을 확인해 주세요"
            statusText = lastErrorText
            TranslatorRuntime.endFeedbackMic()
        }
        notifyUi()
        return started
    }

    /** 듣기만 끝내기 — 말이 있으면 검토(저장/취소) 상태로 */
    fun stopListening() {
        if (state != FeedbackRecordState.LISTENING) return
        statusText = "말을 정리하는 중…"
        notifyUi()
        recorder?.stop()
    }

    /** `💾 저장` — 듣는 중이면 끝내며 저장, 검토 중이면 보관한 녹음을 저장 */
    fun saveNow(context: Context) {
        val app = context.applicationContext ?: context
        when (state) {
            FeedbackRecordState.LISTENING -> {
                autoSaveRequested = true
                statusText = "저장하는 중…"
                notifyUi()
                recorder?.stop()
            }
            FeedbackRecordState.REVIEW -> persist(app, pendingPcm, pendingText, pendingEngine, auto = false)
            else -> {}
        }
    }

    /** `✕ 취소` — 지금 녹음/보관분을 버리고 마이크를 돌려준다 */
    fun cancel() {
        gen++
        recorder?.abort()
        recorder = null
        pendingPcm = null
        pendingText = ""
        autoSaveRequested = false
        autoTriggered = false
        if (state == FeedbackRecordState.LISTENING || state == FeedbackRecordState.REVIEW) {
            state = FeedbackRecordState.IDLE
            statusText = "음성제보를 취소했어요"
            partialText = ""
            TranslatorRuntime.endFeedbackMic()
        }
        notifyUi()
    }

    /** 탭을 떠날 때 — 듣는 중이면 취소(마이크 반납), 검토 중이면 그대로 둔다 */
    fun onLeaveTab() {
        if (state == FeedbackRecordState.LISTENING) cancel()
    }

    private fun handlePartial(text: String) {
        if (state != FeedbackRecordState.LISTENING) return
        partialText = text
        if (!autoTriggered && VoiceFeedbackPolicy.containsSavePhrase(text)) {
            autoTriggered = true
            autoSaveRequested = true
            statusText = "'음성제보'를 들었어요 — 자동 저장합니다"
            recorder?.stop()
        } else if (!autoTriggered) {
            statusText = "듣는 중… (말이 끝나면 확인을 묻습니다)"
        }
        notifyUi()
    }

    private fun handleFinal(text: String, engine: String) {
        if (state != FeedbackRecordState.LISTENING) return
        val rec = recorder
        recorder = null
        val pcm = try { rec?.collectPcm() } catch (_: Exception) { null }
        val raw = text.trim().ifBlank { partialText.trim() }
        val hasAudio = pcm != null && pcm.size >= PcmAudio.BYTES_PER_MS * VoiceFeedbackPolicy.MIN_RECORD_MS
        val trigger = autoTriggered || VoiceFeedbackPolicy.containsSavePhrase(raw)
        if (trigger || autoSaveRequested) {
            if (raw.isBlank() && !hasAudio) {
                state = FeedbackRecordState.ERROR
                lastErrorText = "말소리를 듣지 못했어요 — 다시 말해 주세요"
                statusText = lastErrorText
                TranslatorRuntime.endFeedbackMic()
                notifyUi()
                return
            }
            val app = appContext ?: return
            persist(app, pcm, raw, engine, auto = trigger)
            return
        }
        if (raw.isBlank() && !hasAudio) {
            state = FeedbackRecordState.ERROR
            lastErrorText = "말소리를 듣지 못했어요 — 다시 말해 주세요"
            statusText = lastErrorText
            TranslatorRuntime.endFeedbackMic()
            notifyUi()
            return
        }
        pendingPcm = pcm
        pendingText = raw
        pendingEngine = engine
        partialText = raw
        state = FeedbackRecordState.REVIEW
        statusText = "말이 끝났어요 — [💾 저장]을 누르거나 [✕ 취소]를 눌러 주세요"
        // 더 이상 마이크를 쓰지 않으므로 통역 마이크를 바로 돌려준다
        TranslatorRuntime.endFeedbackMic()
        notifyUi()
    }

    private fun handleError(message: String) {
        if (state != FeedbackRecordState.LISTENING) return
        recorder?.abort()
        recorder = null
        state = FeedbackRecordState.ERROR
        lastErrorText = message.ifBlank { "음성제보를 듣지 못했어요 — 다시 시도해 주세요" }
        statusText = lastErrorText
        TranslatorRuntime.endFeedbackMic()
        notifyUi()
    }

    private fun persist(context: Context, pcm: ByteArray?, sttRaw: String, engine: String, auto: Boolean) {
        val app = context.applicationContext ?: context
        state = FeedbackRecordState.SAVING
        statusText = if (auto) "음성제보를 자동 저장하는 중…" else "음성제보를 저장하는 중…"
        notifyUi()
        Thread {
            var ok = false
            var hasAudio = false
            var savedText = ""
            try {
                val dir = feedbackDir(app)
                val epoch = System.currentTimeMillis()
                val usePcm = if (pcm != null && pcm.size >= PcmAudio.BYTES_PER_MS * VoiceFeedbackPolicy.MIN_RECORD_MS) pcm else null
                if (usePcm != null) {
                    val out = File(dir, VoiceFeedbackPolicy.fileNameOf(epoch, "m4a"))
                    if (M4aAudioEncoder.encodePcmToM4a(usePcm, out)) hasAudio = true
                }
                savedText = VoiceFeedbackPolicy.sttForSave(sttRaw)
                val audioMs = if (hasAudio && usePcm != null) usePcm.size * 1000L / (PcmAudio.DEFAULT_SAMPLE_RATE * 2) else 0L
                val json = VoiceFeedbackPolicy.buildJson(
                    VoiceFeedbackMeta(
                        epochMs = epoch,
                        appVersion = BuildConfig.VERSION_NAME,
                        sttText = savedText,
                        hasAudio = hasAudio,
                        audioMs = audioMs,
                        sttEngine = engine,
                        autoSaved = auto,
                        note = if (!hasAudio) "audio_missing" else ""
                    )
                )
                File(dir, VoiceFeedbackPolicy.fileNameOf(epoch, "json")).writeText(json, Charsets.UTF_8)
                VoiceFeedbackPolicy.pruneLocal(dir)
                ok = true
                lastSavedAt = epoch
                lastSavedHadAudio = hasAudio
            } catch (e: Exception) {
                Log.w(TAG, "음성제보 저장 실패: ${e.javaClass.simpleName}")
            }
            main.post {
                pendingPcm = null
                pendingText = ""
                autoSaveRequested = false
                autoTriggered = false
                TranslatorRuntime.endFeedbackMic()
                if (ok) {
                    state = FeedbackRecordState.SAVED
                    lastSavedText = savedText
                    lastErrorText = ""
                    partialText = savedText
                    statusText = when {
                        auto && hasAudio -> "✅ 음성제보 자동 저장 — 글 + 음성(.m4a)"
                        auto -> "✅ 음성제보 자동 저장 — 글만(STT)"
                        hasAudio -> "✅ 음성제보 저장 — 글 + 음성(.m4a)"
                        else -> "✅ 음성제보 저장 — 글만(STT)"
                    }
                } else {
                    state = FeedbackRecordState.ERROR
                    lastErrorText = "음성제보를 저장하지 못했어요 — 저장 공간을 확인해 주세요"
                    statusText = lastErrorText
                }
                notifyUi()
            }
        }.apply { isDaemon = true; start() }
    }

    private object ContextCompatCheck {
        fun hasRecordAudio(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}

/**
 * v1.6-VOICE-FEEDBACK-TAB-01: 한 번의 음성제보 녹음 세션 — AudioRecord(PCM) + SpeechRecognizer(STT).
 * 콜백(onPartial/onFinal/onError)은 모두 메인 스레드로 post 된다.
 */
private class FeedbackRecorder(
    private val context: Context,
    private val gen: Int,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String, String) -> Unit,
    private val onError: (String) -> Unit
) {
    private val tag = "VoiceFeedbackRec"
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val pcm = ByteArrayOutputStream()
    private val maxPcmBytes = PcmAudio.DEFAULT_SAMPLE_RATE * 2 * 30

    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private var recognizer: SpeechRecognizer? = null
    private var readPfd: ParcelFileDescriptor? = null
    @Volatile private var writeStream: OutputStream? = null
    private val usePipe: Boolean = Build.VERSION.SDK_INT >= 33

    @Volatile private var active = false
    @Volatile private var finished = false
    @Volatile private var lastPartial = ""
    @Volatile private var streamErrors = 0
    private var finalizeTask: Runnable? = null

    private val engine: String
        get() = if (usePipe) VoiceFeedbackMeta.STT_ENGINE_PIPE else VoiceFeedbackMeta.STT_ENGINE_SYSTEM

    fun start(): Boolean {
        // active 를 먼저 켜 둔 뒤 AudioRecord 루프를 시작한다(루프가 바로 종료되지 않게)
        active = true
        if (usePipe) {
            try {
                val pipe = ParcelFileDescriptor.createPipe()
                readPfd = pipe[0]
                writeStream = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
            } catch (e: Exception) {
                Log.w(tag, "파이프 준비 실패: ${e.javaClass.simpleName}")
                cleanupPipe()
                active = false
                return false
            }
        }
        val sttAvailable = try { SpeechRecognizer.isRecognitionAvailable(context) } catch (_: Exception) { false }
        if (sttAvailable) {
            startRecognizer()
        } else if (!usePipe) {
            active = false
            return false
        }
        if (usePipe) {
            if (!startAudioRecord()) {
                active = false
                destroyRecognizer()
                cleanupPipe()
                return false
            }
        } else if (recognizer == null) {
            active = false
            return false
        }
        return true
    }

    private fun startRecognizer() {
        try {
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = sr
            sr.setRecognitionListener(listener)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ko-KR")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_BIASING_STRINGS,
                    ArrayList(VoiceFeedbackPolicy.SAVE_PHRASES + listOf("음성 제보", "음성 저장"))
                )
                if (usePipe) {
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readPfd)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, PcmAudio.DEFAULT_SAMPLE_RATE)
                } else {
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
                }
            }
            sr.startListening(intent)
        } catch (e: Exception) {
            Log.w(tag, "음성인식 시작 실패: ${e.javaClass.simpleName}")
            destroyRecognizer()
        }
    }

    private fun startAudioRecord(): Boolean {
        val minBuf = try {
            AudioRecord.getMinBufferSize(PcmAudio.DEFAULT_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        } catch (_: Exception) { -1 }
        if (minBuf <= 0) return false
        var rec: AudioRecord? = null
        for (src in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            val r = try {
                AudioRecord(src, PcmAudio.DEFAULT_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf * 2, 6400))
            } catch (_: Exception) { null } ?: continue
            if (r.state == AudioRecord.STATE_INITIALIZED) { rec = r; break }
            try { r.release() } catch (_: Exception) {}
        }
        if (rec == null) return false
        try { rec.startRecording() } catch (_: Exception) {
            try { rec.release() } catch (_: Exception) {}
            return false
        }
        record = rec
        thread = Thread { audioLoop(rec) }.apply { isDaemon = true; start() }
        return true
    }

    private fun audioLoop(rec: AudioRecord) {
        val vad = AdaptiveVadDetector(
            baseThresholdRms = 250.0,
            noiseMultiplier = 2.2,
            endSilenceMs = 2_500,
            minSpeechMs = 200,
            maxUtteranceMs = VoiceFeedbackPolicy.MAX_RECORD_MS.toInt()
        )
        val buf = ByteArray(3200)
        var totalMs = 0
        while (active) {
            val n = try { rec.read(buf, 0, buf.size) } catch (_: Exception) { -1 }
            if (n < 0) break
            if (n == 0) continue
            synchronized(lock) { if (pcm.size() + n <= maxPcmBytes) pcm.write(buf, 0, n) }
            if (writeStream != null) {
                try {
                    writeStream?.write(buf, 0, n)
                    writeStream?.flush()
                } catch (_: Exception) {
                    streamErrors++
                }
            }
            val frameMs = (n / PcmAudio.BYTES_PER_MS).coerceAtLeast(10)
            totalMs += frameMs
            val ev = try { vad.onFrame(PcmAudio.rms(buf, 0, n), frameMs) } catch (_: Exception) { AdaptiveVadDetector.Event.NONE }
            if (ev == AdaptiveVadDetector.Event.UTTERANCE_END || ev == AdaptiveVadDetector.Event.TOO_LONG || totalMs >= VoiceFeedbackPolicy.MAX_RECORD_MS) {
                main.post { stopInternal() }
                break
            }
        }
    }

    /** 녹음을 끝내고 인식기 마무리(final)를 기다린다 — 메인 스레드 */
    fun stop() {
        if (finished) return
        if (!active) {
            finish(lastPartial)
            return
        }
        active = false
        stopAudioRecord()
        closePipeWrite()
        try { recognizer?.stopListening() } catch (_: Exception) {}
        finalizeTask?.let { main.removeCallbacks(it) }
        val task = Runnable {
            if (!finished) finish(lastPartial)
        }
        finalizeTask = task
        main.postDelayed(task, 1_000L)
    }

    private fun stopInternal() {
        if (!active) return
        active = false
        stopAudioRecord()
        closePipeWrite()
        try { recognizer?.stopListening() } catch (_: Exception) {}
        finalizeTask?.let { main.removeCallbacks(it) }
        val task = Runnable { if (!finished) finish(lastPartial) }
        finalizeTask = task
        main.postDelayed(task, 900L)
    }

    /** 콜백 없이 즉시 버린다 */
    fun abort() {
        finished = true
        active = false
        finalizeTask?.let { main.removeCallbacks(it) }
        stopAudioRecord()
        destroyRecognizer()
        closePipeWrite()
        closePipeRead()
    }

    fun collectPcm(): ByteArray? = synchronized(lock) { if (pcm.size() > 0) pcm.toByteArray() else null }

    private fun finish(text: String) {
        if (finished) return
        finished = true
        active = false
        finalizeTask?.let { main.removeCallbacks(it) }
        stopAudioRecord()
        destroyRecognizer()
        closePipeWrite()
        closePipeRead()
        onFinal(text.trim(), engine)
    }

    private fun stopAudioRecord() {
        val rec = record
        record = null
        active = false
        try { rec?.stop() } catch (_: Exception) {}
        try { thread?.join(250L) } catch (_: Exception) {}
        thread = null
        try { rec?.release() } catch (_: Exception) {}
    }

    private fun destroyRecognizer() {
        val sr = recognizer
        recognizer = null
        try { sr?.cancel() } catch (_: Exception) {}
        try { sr?.destroy() } catch (_: Exception) {}
    }

    private fun closePipeWrite() {
        val ws = writeStream
        writeStream = null
        try { ws?.close() } catch (_: Exception) {}
    }

    private fun closePipeRead() {
        val p = readPfd
        readPfd = null
        try { p?.close() } catch (_: Exception) {}
    }

    private fun cleanupPipe() {
        closePipeWrite()
        closePipeRead()
    }

    private fun bestOf(results: Bundle?): String {
        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return ""
        return list.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {
            // API 32 이하(직접 인식 모드)에서 인식기가 원시 PCM 을 넘겨주면 .m4a 로 함께 저장한다
            if (!usePipe && buffer != null && buffer.isNotEmpty()) {
                synchronized(lock) { if (pcm.size() + buffer.size <= maxPcmBytes) pcm.write(buffer) }
            }
        }
        override fun onEndOfSpeech() {}
        override fun onError(error: Int) {
            if (finished) return
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    finished = true
                    active = false
                    stopAudioRecord()
                    destroyRecognizer()
                    closePipeWrite()
                    closePipeRead()
                    onError("마이크 권한이 필요합니다 — 권한을 허용해 주세요")
                }
                else -> finish(lastPartial)
            }
        }
        override fun onResults(results: Bundle?) {
            val best = bestOf(results)
            finish(best.ifBlank { lastPartial })
        }
        override fun onPartialResults(partialResults: Bundle?) {
            val best = bestOf(partialResults)
            if (best.isNotBlank() && best != lastPartial) {
                lastPartial = best
                onPartial(best)
            }
        }
        override fun onSegmentResults(segmentResults: Bundle) {
            val best = bestOf(segmentResults)
            if (best.isNotBlank()) {
                lastPartial = (lastPartial + " " + best).trim()
                onPartial(lastPartial)
            }
        }
        override fun onEndOfSegmentedSession() {
            finish(lastPartial)
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
