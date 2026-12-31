package com.balni.translator.phone

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import android.util.Log
import com.balni.translator.shared.v18.LiveAudioFramer
import com.balni.translator.shared.v18.LiveAudioPolicy
import com.balni.translator.shared.v18.LiveEndpointPolicy
import com.balni.translator.shared.v18.LiveProtocol
import com.balni.translator.shared.v18.LiveServerEvent
import com.balni.translator.shared.v18.LiveSessionPolicy
import com.balni.translator.shared.v18.WebSocketFrameCodec
import com.balni.translator.shared.v182.LiveLowLatencyPolicy
import com.balni.translator.shared.v183.LiveCloseReasonPolicy
import com.balni.translator.shared.v184.LiveSetupOrderPolicy
import com.balni.translator.shared.v185.BoundedSendQueue
import com.balni.translator.shared.v185.LiveAudioBacklogPolicy
import com.balni.translator.shared.v185.LiveSendQueuePolicy
import com.balni.translator.shared.v186.LiveAudioTuningV186
import com.balni.translator.shared.v186.LiveSpeechRatePolicy
import com.balni.translator.shared.v187.LiveOutputBufferV187
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.PlaybackParams

/**
 * v1.8 `v1.8-GEMINI-LIVE-TRANSLATE-WS-01` — **Gemini Live 동시통역 WebSocket 클라이언트** (폰 앱).
 *
 *  · 외부 라이브러리 없이 `SSLSocket` 위에 RFC 6455 WebSocket 을 직접 구현한다([WebSocketFrameCodec], [LiveProtocol]).
 *  · API 키는 URL 이 아니라 업그레이드 요청의 `x-goog-api-key` 헤더로만 보낸다([LiveEndpointPolicy]).
 *  · 100ms(3,200바이트 · v1.8.3 `LIVE-CHUNK-100MS-OFFICIAL-01`) 16kHz PCM 조각을 base64 로 감싸 `realtimeInput.audio` 로 보내고,
 *    서버의 텍스트 자막·24kHz PCM 오디오·goAway·세션 재개 핸들·오류를 [Listener] 로 알린다.
 *  · 실제 Google Live 엔드포인트와의 연결·음질은 이 작업 환경에서 키가 없어 미확인이다(프로토콜·프레이밍은 JVM 테스트로 검증).
 */
class GeminiLiveClient(
    private val apiKey: String,
    private val targetLang: String,
    private val sourceLang: String = "ko",
    private val listener: Listener,
    /** v1.8.6 ③: 오디오 프레임 길이(ms) — 기본 100ms(3,200B) · 50ms 실험 토글 시 1,600B */
    private val frameMs: Int = LiveAudioTuningV186.NORMAL_CHUNK_MS,
    /** v1.8.6 ③: 재생 백로그 상한(ms) — 기본 300ms(설정 토글 OFF 면 600ms) */
    private val maxBacklogMs: Long = LiveAudioTuningV186.MAX_BACKLOG_MS
) {
    interface Listener {
        fun onSetupComplete()
        fun onText(text: String, turnComplete: Boolean)
        fun onAudio(base64: String, mimeType: String)
        fun onGoAway(timeLeftMs: Long)
        fun onResumption(handle: String)
        fun onError(code: Int, message: String)
        fun onClosed(reason: String)
        /** v1.8.5 B5 `FOREIGN-REALTIME-VOICE-AND-KO-TEXT-01`: 입력 원문 전사(`inputTranscription`) 조각 */
        fun onInput(text: String) {}
        /** v1.8.5 B4: 서버 끼어들기(`interrupted`) — 이전 응답의 오디오·자막을 폐기 */
        fun onInterrupted() {}
    }

    companion object {
        private const val TAG = "GeminiLive"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 180_000
    }

    @Volatile private var running = false
    @Volatile private var setupSent = false
    private var socket: SSLSocket? = null
    @Volatile private var out: OutputStream? = null
    private val writeLock = Any()
    private val stateLock = Any()
    /** v1.8.6 ③: `frameMs`(100% 50ms 실험 토글) → 프레임 바이트(16kHz 16bit 모노 = 32B/ms) */
    private val framer = LiveAudioFramer(frameMs * LiveAudioPolicy.BYTES_PER_MS)
    /**
     * v1.8.2 `LIVE-AUDIO-LOW-LATENCY-01`: 출력 버퍼가 ~83ms 로 작아지면 AudioTrack.write 가 자주 블록된다 —
     * 수신(자막) 스레드를 막지 않도록 오디오 재생만 전용 단일 스레드로 넘긴다(순서 보장).
     */
    private val audioPlayback = Executors.newSingleThreadExecutor { r ->
        Thread(r, "gemini-live-audio").apply { isDaemon = true }
    }
    /**
     * v1.8.5 B6 `FOREIGN-REALTIME-VOICE-AND-KO-TEXT-01`: 마이크 캡처 스레드가 소켓 write/flush 에서 블록되지 않게
     * 유한 큐(8프레임 = 0.8초)에 넣기만 하고 **전용 송신 스레드**(`gemini-live-send`)가 쓴다. 가득 차면 가장 오래된 프레임을 버린다.
     */
    private val sendQueue = BoundedSendQueue<String>(LiveSendQueuePolicy.CAPACITY_FRAMES)
    @Volatile private var senderRunning = false
    private var senderThread: Thread? = null
    /** v1.8.5 B3: 재생 대기 오디오 백로그(디코드될 PCM 바이트 추정) — 600ms 넘으면 가장 오래된 조각을 건너뛴다 */
    private val audioBacklogBytes = AtomicLong(0L)
    private val audioPendingChunks = AtomicInteger(0)
    /** v1.8.5 B4: 끼어들기(interrupted)로 이전 응답 오디오를 버리기 위한 세대 */
    @Volatile private var audioEpoch = 0
    @Volatile var droppedAudioChunks: Int = 0
        private set
    /** 송신 큐가 가득 차 버린 오래된 프레임 수 */
    val droppedSendFrames: Int get() = sendQueue.droppedTotal
    /** v1.8.6 ④: 지금 대기 중인 재생 오디오 백로그(ms) — 폰 상태 줄 지연 계측용 */
    fun backlogMs(): Long = LiveAudioBacklogPolicy.msForBytes(audioBacklogBytes.get())
    @Volatile var resumptionHandle: String = ""
        private set
    @Volatile var setupComplete: Boolean = false
        private set

    fun connect(handle: String = "") {
        if (running) return
        if (!LiveEndpointPolicy.isSafeEndpoint(LiveEndpointPolicy.WS_ENDPOINT, apiKey)) {
            listener.onError(400, "허용되지 않은 Live 엔드포인트입니다")
            return
        }
        // v1.8.4 `LIVE-SETUP-FIRST-GATE-01`: 새 연결은 항상 setup 이전 상태에서 시작한다
        synchronized(stateLock) {
            setupSent = false
            setupComplete = false
            framer.clear()
        }
        running = true
        Thread({ runLoop(handle) }, "gemini-live-ws").apply { isDaemon = true }.start()
    }

    private fun runLoop(handle: String) {
        var reason = ""
        try {
            // v1.8.4 `LIVE-SETUP-FIRST-GATE-01`: 실행 시작 시 setup 게이트를 반드시 닫아 둔다
            synchronized(stateLock) {
                setupSent = false
                setupComplete = false
                framer.clear()
            }
            // v1.8.2 `GEMINI-LIVE-WSS-URL-FIX-01`: java.net.URL 은 `wss://` 프로토콜을 모른다(MalformedURLException: unknown protocol: wss).
            //  java.net.URI 기반 [LiveEndpointPolicy.parseEndpoint] 로 호스트·포트·경로를 나누어 읽는다.
            val endpoint = LiveEndpointPolicy.parseEndpoint()
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val raw = (factory.createSocket(endpoint.host, endpoint.port) as SSLSocket).apply {
                soTimeout = CONNECT_TIMEOUT_MS
                try {
                    // 인증서 호스트 이름 검증 + SNI 를 명시(URI 파싱한 호스트를 그대로 쓴다)
                    val params = sslParameters
                    params.endpointIdentificationAlgorithm = "HTTPS"
                    params.serverNames = listOf(SNIHostName(endpoint.host))
                    sslParameters = params
                } catch (_: Exception) {}
            }
            raw.startHandshake()
            raw.soTimeout = READ_TIMEOUT_MS
            socket = raw
            val wsKey = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val wsKeyB64 = Base64.encodeToString(wsKey, Base64.NO_WRAP)
            val request = LiveEndpointPolicy.buildUpgradeRequest(apiKey, wsKeyB64)
            val o = raw.outputStream
            synchronized(writeLock) {
                o.write(request.toByteArray(Charsets.US_ASCII))
                o.flush()
            }
            // v1.8.4 `LIVE-SETUP-FIRST-GATE-01`: out 은 setup 을 실제로 쓴 뒤에만 연다 — 그 전에는 마이크 스레드가 아무것도 못 보낸다
            val input = BufferedInputStream(raw.inputStream, 32 * 1024)
            val headers = readHttpHeaders(input)
            val firstLine = headers.lineSequence().firstOrNull().orEmpty()
            // v1.8.2: 업그레이드 응답 코드를 URI 파서와 같은 규칙으로 읽는다(101 Switching Protocols 만 성공)
            val code = LiveEndpointPolicy.httpStatusOf(firstLine)
            if (!LiveEndpointPolicy.isUpgradeAccepted(firstLine)) {
                Log.w(TAG, "Live 업그레이드 거부: HTTP $code")
                listener.onError(code, "Live WebSocket 업그레이드 실패: ${firstLine.take(80)}")
                reason = "upgrade_failed"
                return
            }
            Log.i(TAG, "Live 업그레이드 성공: HTTP $code · ${endpoint.host}:${endpoint.port}${endpoint.path.take(40)}")
            val setup = if (handle.isBlank()) LiveProtocol.buildSetupMessage(targetLang, sourceLang)
            else LiveProtocol.buildResumeSetupMessage(targetLang, handle, sourceLang)
            // v1.8.4 `LIVE-SETUP-FIRST-GATE-01` (실기기 100% 확정 `1007: First message in the stream must be a setup message`):
            //  · setup 프레임을 writeLock 안에서 소켓 o 에 **직접** 기록(FIN|OP_TEXT 0x81 · 마스킹)
            //  · 다 쓴 뒤에야 setupSent 를 true 로, out 도 그때 연다 — 그 전에는 feedAudio 가 0건을 보낸다
            //  · setupComplete 를 받은 뒤에야 오디오 전송을 연다(handleServerMessage)
            val setupMask = ByteArray(4).also { SecureRandom().nextBytes(it) }
            val setupFrame = WebSocketFrameCodec.encodeClientFrame(
                WebSocketFrameCodec.OP_TEXT, setup.toByteArray(Charsets.UTF_8), setupMask
            )
            synchronized(writeLock) {
                o.write(setupFrame)
                o.flush()
                synchronized(stateLock) {
                    setupSent = true
                    out = o
                }
            }
            Log.i(TAG, "Live setup 전송: ${setupFrame.size}B · setupComplete 대기")
            // v1.8.5 B6: setup 을 직접 쓴 뒤에야 전용 송신 스레드를 연다 — 이후 오디오 프레임은 이 큐를 거친다
            senderRunning = true
            senderThread = Thread({ sendLoop() }, "gemini-live-send").apply { isDaemon = true }.also { it.start() }
            val assembler = WebSocketFrameCodec.MessageAssembler()
            while (running) {
                val frame = WebSocketFrameCodec.readServerFrame(input) ?: break
                when (frame.opcode) {
                    WebSocketFrameCodec.OP_PING -> sendFrame(WebSocketFrameCodec.OP_PONG, frame.payload)
                    WebSocketFrameCodec.OP_CLOSE -> {
                        // v1.8.1: 종료 코드(1000 정상 · 1008 정책/120초 무입력 등)를 읽어 사유로 남긴다
                        // v1.8.3-LIVE-CLOSE-REASON-VISIBLE-01: 코드 뒤 UTF-8 사유(Google 이 보내는 정확한 필드 오류)를 버리지 않는다
                        val closeCode = closeCodeOf(frame.payload)
                        val detail = closeReasonOf(frame.payload)
                        reason = LiveCloseReasonPolicy.closeReasonString(closeCode, detail)
                        if (closeCode > 0 && closeCode != 1000) {
                            listener.onError(closeCode, LiveCloseReasonPolicy.closeErrorMessage(closeCode, detail))
                        }
                        break
                    }
                    WebSocketFrameCodec.OP_PONG -> {}
                    else -> {
                        val msg = assembler.accept(frame) ?: continue
                        val (op, payload) = msg
                        when (op) {
                            WebSocketFrameCodec.OP_TEXT, WebSocketFrameCodec.OP_BINARY ->
                                handleServerMessage(String(payload, Charsets.UTF_8))
                            WebSocketFrameCodec.OP_PING -> sendFrame(WebSocketFrameCodec.OP_PONG, payload)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            reason = "${e.javaClass.simpleName}: ${e.message.orEmpty().take(120)}"
            Log.w(TAG, "Live 연결 오류: $reason")
            // v1.8.2 `GEMINI-LIVE-WSS-URL-FIX-01`: 예외를 조용히 삼키지 않는다 — 코드 0(전송 계층 오류)으로 리스너에 반드시 알린다
            try {
                listener.onError(0, LiveSessionPolicy.exceptionMessage(e))
            } catch (_: Exception) {}
        } finally {
            running = false
            senderRunning = false
            sendQueue.clear()
            // v1.8.6 ⑦: `gemini-live-send` 가 `poll` 의 `lock.wait` 안에 있을 때 interrupt 가 와도 이제 크래시하지 않는다
            //  (BoundedSendQueue.poll 이 InterruptedException 을 잡아 null 반환 → sendLoop 정상 종료)
            try { senderThread?.interrupt() } catch (_: Exception) {}
            senderThread = null
            synchronized(stateLock) {
                setupSent = false
                setupComplete = false
                framer.clear()
            }
            out = null
            try { audioPlayback.shutdownNow() } catch (_: Exception) {}
            try { socket?.close() } catch (_: Exception) {}
            socket = null
            listener.onClosed(reason)
        }
    }

    /** RFC 6455 Close 페이로드 앞 2바이트(빅엔디언) = 종료 코드. 없으면 0 */
    private fun closeCodeOf(payload: ByteArray): Int {
        if (payload.size < 2) return 0
        return ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
    }

    /**
     * v1.8.3 `LIVE-CLOSE-REASON-VISIBLE-01`: Close 페이로드 앞 2바이트 코드 뒤의 UTF-8 사유.
     * 길이 > 2 일 때만 읽고, 제어문자·개행 정리 후 최대 160자([LiveCloseReasonPolicy.closeReasonOf]).
     */
    private fun closeReasonOf(payload: ByteArray): String = LiveCloseReasonPolicy.closeReasonOf(payload)

    private fun readHttpHeaders(input: InputStream): String {
        val sb = StringBuilder()
        var last4 = 0
        while (sb.length < 16_384) {
            val b = input.read()
            if (b < 0) break
            sb.append(b.toChar())
            last4 = (last4 shl 8) or (b and 0xFF)
            if (last4 == 0x0D0A0D0A) break
        }
        return sb.toString()
    }

    private fun handleServerMessage(json: String) {
        val ev: LiveServerEvent = LiveProtocol.parseServerMessage(json)
        if (ev.setupComplete) {
            // v1.8.4 `LIVE-SETUP-FIRST-GATE-01`: setupComplete 직후 깨끗한 첫 100ms 오디오 프레임부터 연다
            synchronized(stateLock) {
                framer.clear()
                setupComplete = true
            }
            listener.onSetupComplete()
        }
        if (ev.isError) listener.onError(ev.errorCode, ev.errorMessage)
        if (ev.goAwayTimeLeftMs >= 0L) listener.onGoAway(ev.goAwayTimeLeftMs)
        if (ev.resumptionHandle.isNotBlank()) {
            resumptionHandle = ev.resumptionHandle
            listener.onResumption(ev.resumptionHandle)
        }
        if (ev.interrupted) {
            // v1.8.5 B4: 끼어들기 — 대기 중인 이전 응답 오디오를 버리도록 세대를 올리고 리스너에 알린다
            audioEpoch++
            listener.onInterrupted()
        }
        // v1.8.5 B5: 입력 원문 전사(상대 외국어 · 내 말 한국어 원문)
        if (ev.inputText.isNotBlank()) listener.onInput(ev.inputText)
        if (ev.text.isNotBlank() || ev.turnComplete) listener.onText(ev.text, ev.turnComplete)
        if (ev.hasAudio) {
            // v1.8.2 `LIVE-AUDIO-LOW-LATENCY-01`: 오디오 재생(write 블록)이 수신 스레드를 막아 자막이 늦어지지 않게 전용 스레드로 넘긴다
            // v1.8.5 B3: 재생 백로그가 600ms 를 넘으면 가장 오래된 조각을 건너뛴다 — 음성이 자막 뒤로 밀리지 않게
            val audio = ev.audioBase64
            val mime = ev.audioMime
            val chunkBytes = LiveAudioBacklogPolicy.base64DecodedSize(audio.length)
            val epoch = audioEpoch
            audioBacklogBytes.addAndGet(chunkBytes)
            audioPendingChunks.incrementAndGet()
            try {
                audioPlayback.execute {
                    try {
                        val newer = audioPendingChunks.decrementAndGet()
                        val aheadMs = LiveAudioBacklogPolicy.msForBytes(audioBacklogBytes.get() - chunkBytes)
                        if (epoch != audioEpoch) {
                            // 끼어들기로 폐기된 응답의 오디오 — 재생하지 않는다
                        } else if (LiveAudioBacklogPolicy.shouldDropBacklog(aheadMs, maxMs = maxBacklogMs, hasNewer = newer > 0)) {
                            droppedAudioChunks++
                            Log.w(TAG, "Live 오디오 백로그 ${aheadMs}ms > ${maxBacklogMs}ms — 오래된 조각 ${chunkBytes}B 건너뜀")
                        } else {
                            listener.onAudio(audio, mime)
                        }
                    } catch (_: Exception) {
                    } finally {
                        audioBacklogBytes.addAndGet(-chunkBytes)
                    }
                }
            } catch (_: Exception) {
                // v1.8.6 ⑦: 연결이 닫힌 뒤(shutdownNow) 들어온 조각은 RejectedExecutionException — 버린다(수신 스레드에서 재생하지 않는다)
                audioPendingChunks.decrementAndGet()
                audioBacklogBytes.addAndGet(-chunkBytes)
            }
        }
    }

    /** 폰 마이크 PCM(16kHz)을 100ms(3,200바이트) 프레임으로 잘라 전송한다 */
    fun sendAudio(pcm: ByteArray, offset: Int = 0, length: Int = pcm.size - offset) {
        // v1.8.4 `LIVE-SETUP-FIRST-GATE-01`: setup 을 쓰기 전(setupSent=false)·setupComplete 전에는 오디오 프레임을 0건 보낸다
        val frames = synchronized(stateLock) {
            if (out == null) return
            if (!LiveSetupOrderPolicy.canSendAudio(running, setupSent, setupComplete)) return
            framer.push(pcm, offset, length)
        }
        for (f in frames) {
            sendTextFrame(LiveProtocol.buildAudioMessage(Base64.encodeToString(f, Base64.NO_WRAP)))
        }
    }

    // v1.8.3 `LIVE-NO-TEXT-INPUT-GUARD-01`: 공식 live-translate 는 오디오 입력만 지원한다
    //  — Live 세션으로 텍스트를 보내는 sendText 경로를 제거했다(직접 입력은 기존 번역 방식으로).

    fun close() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
    }

    fun isRunning(): Boolean = running

    private fun sendTextFrame(json: String) {
        // v1.8.5 B6 `FOREIGN-REALTIME-VOICE-AND-KO-TEXT-01`: 마이크 스레드는 **큐에 넣기만** 한다(소켓 write 블로킹 0).
        //  가득 차면(8프레임=0.8초) 가장 오래된 프레임을 버린다 — 발화 앞부분이 아니라 지금 소리에 맞춘다
        sendQueue.offer(json)
    }

    /** v1.8.5 B6: 전용 송신 스레드 — 큐에서 꺼내 소켓으로 쓴다. 어떤 예외도 앱을 죽이지 않는다(v1.8.6 ⑦) */
    private fun sendLoop() {
        try {
            while (senderRunning) {
                val json = sendQueue.poll(250L) ?: continue
                sendFrame(WebSocketFrameCodec.OP_TEXT, json.toByteArray(Charsets.UTF_8))
            }
        } catch (_: Throwable) {
            // 인터럽트·소켓 오류로 송신 스레드만 조용히 끝낸다 — 전역 UncaughtExceptionHandler 로 새지 않게
        }
    }

    private fun sendFrame(opcode: Int, payload: ByteArray) {
        val o = out ?: return
        val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
        val bytes = WebSocketFrameCodec.encodeClientFrame(opcode, payload, mask)
        synchronized(writeLock) {
            try {
                o.write(bytes)
                o.flush()
            } catch (e: Exception) {
                Log.w(TAG, "Live 전송 실패: ${e.javaClass.simpleName}")
            }
        }
    }
}

/**
 * Live 서버가 보내는 24kHz PCM 오디오를 바로 재생하는 스트리밍 AudioTrack.
 * 실기기 오디오 출력은 미확인(키·기기 없음).
 */
class LiveAudioPlayer(private val context: Context? = null) {
    private val lock = Any()
    private var track: AudioTrack? = null
    private var sampleRate: Int = LiveAudioPolicy.OUTPUT_SAMPLE_RATE

    /** v1.8.1 `STOP-FLUSH-TTS-QUEUE-01`: 정지·세션 종료 뒤에는 늦게 온 오디오 콜백도 재생하지 않는다 */
    @Volatile private var released = false
    /** v1.8.6 ⑤: 번역 음성 배속 — AudioTrack.setPlaybackParams(setSpeed(rate).setPitch(1.0f)) · 미지원/예외 시 1.0× */
    @Volatile var speechRate: Float = 1.0f
        set(value) {
            field = LiveSpeechRatePolicy.safeRate(value, true)
            synchronized(lock) { track?.let { applySpeedLocked(it) } }
        }
    /** 배속 적용 성공 여부 — false 면 1.0× 폴백 */
    @Volatile var speedSupported: Boolean = true
        private set
    /** v1.8.6 ⑧: 폰 내장 스피커 고정 여부(내 말 턴 · '폰 스피커만') */
    @Volatile private var preferBuiltinSpeaker = false
    /** 폰 스피커 라우팅 실패 시 음소거 폴백 */
    @Volatile private var routingFailedMuted = false
    /** v1.8.6 ⑧: 지금 이 플레이어가 폰 내장 스피커로 고정돼 있는가 */
    fun prefersBuiltinSpeaker(): Boolean = preferBuiltinSpeaker

    /** v1.8.6 ⑧: 출력 라우팅 — `true` 면 폰 내장 스피커(TYPE_BUILTIN_SPEAKER), `false` 면 기본(안경 BT) */
    fun configureOutput(preferBuiltin: Boolean) {
        synchronized(lock) {
            if (preferBuiltinSpeaker == preferBuiltin) return
            preferBuiltinSpeaker = preferBuiltin
            routingFailedMuted = false
            // 라우팅이 바뀌면 트랙을 새로 만든다(다음 play 에서 applyRoutingLocked 로 폰 스피커/기본 출력을 다시 고정)
            releaseTrackLocked()
        }
    }

    fun play(base64Pcm: String, mimeType: String) {
        if (released) return
        val bytes = try { Base64.decode(base64Pcm, Base64.DEFAULT) } catch (_: Exception) { return }
        if (bytes.isEmpty()) return
        val rate = Regex("rate=(\\d+)").find(mimeType)?.groupValues?.get(1)?.toIntOrNull() ?: LiveAudioPolicy.OUTPUT_SAMPLE_RATE
        synchronized(lock) {
            if (released || routingFailedMuted) return
            ensureTrackLocked(rate)
            val t = track ?: return
            try {
                t.write(bytes, 0, bytes.size)
                if (t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
            } catch (e: Exception) {
                Log.w("LiveAudio", "재생 실패: ${e.message}")
                // v1.8.6 ⑦: 중지·해제된 트랙 재사용(IllegalStateException) → 트랙을 버리고 다음 조각에서 새로 만든다
                if (e is IllegalStateException) releaseTrackLocked()
            }
        }
    }

    private fun ensureTrackLocked(rate: Int) {
        if (track != null && sampleRate == rate) return
        releaseTrackLocked()
        sampleRate = rate
        track = try {
            val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                // v1.8.7 ③: 재생 시작 버퍼 최소화 — v1.8.2 83ms(rate/12) → 약 42ms(rate/24), 기기 minBuf 하한 유지
                .setBufferSizeInBytes(LiveOutputBufferV187.outputBufferBytes(rate, minBuf))
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) { null }
        val t = track ?: return
        applySpeedLocked(t)
        applyRoutingLocked(t)
    }

    /** v1.8.6 ⑤: PlaybackParams — 배속은 재생 속도만 올리고 음높이는 유지(pitch 1.0). 예외/미지원이면 1.0× */
    private fun applySpeedLocked(t: AudioTrack) {
        val req = LiveSpeechRatePolicy.safeRate(speechRate, true)
        try {
            t.playbackParams = PlaybackParams().setSpeed(req).setPitch(1.0f)
            speedSupported = true
        } catch (_: Exception) {
            speedSupported = false
            try {
                t.playbackParams = PlaybackParams().setSpeed(LiveSpeechRatePolicy.FALLBACK_RATE).setPitch(1.0f)
            } catch (_: Exception) {}
        }
    }

    /** v1.8.6 ⑧: 폰 내장 스피커 고정 — 기기에 내장 스피커가 없거나 거부하면 음소거 폴백(안경 스피커로 새지 않는다) */
    private fun applyRoutingLocked(t: AudioTrack) {
        try {
            if (preferBuiltinSpeaker) {
                val dev = builtinSpeaker()
                val ok = dev != null && t.setPreferredDevice(dev)
                routingFailedMuted = !ok
                if (!ok) Log.w("LiveAudio", "폰 스피커 라우팅 실패 — 음소거 폴백")
            }
            // preferBuiltinSpeaker=false 는 새 트랙의 기본 출력(안경 BT) 그대로 — 따로 해제할 필요 없다
        } catch (_: Exception) {
            routingFailedMuted = preferBuiltinSpeaker
        }
    }

    private fun builtinSpeaker(): AudioDeviceInfo? {
        val ctx = context ?: return null
        return try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        } catch (_: Exception) { null }
    }

    /**
     * v1.8.1: 즉시 재생 중지 + 버퍼 비우기 — 정지·폴백·세션 종료 시 뒤늦은 오디오 버스트를 막는다.
     * v1.8.6 ⑦: `stop()` 을 부르지 않는다 — stop 뒤 같은 트랙에 write 하면 기기에 따라 IllegalStateException 으로 죽는다.
     *  pause + flush 만 하고 다음 조각에서 play() 로 이어 간다(락으로 오디오 스레드와 동시 접근 차단).
     */
    fun flush() {
        synchronized(lock) {
            val t = track ?: return
            try { t.pause() } catch (_: Exception) {}
            try { t.flush() } catch (_: Exception) {}
        }
    }

    fun release() {
        synchronized(lock) {
            released = true
            val t = track
            if (t != null) {
                try { t.pause() } catch (_: Exception) {}
                try { t.flush() } catch (_: Exception) {}
            }
            releaseTrackLocked()
        }
    }

    private fun releaseTrackLocked() {
        val t = track ?: return
        try { t.stop() } catch (_: Exception) {}
        try { t.release() } catch (_: Exception) {}
        track = null
    }
}
