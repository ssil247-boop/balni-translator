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
import com.balni.translator.shared.v18.WebSocketFrameCodec
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import javax.net.ssl.SSLSocket

/**
 * v1.8 `v1.8-GEMINI-LIVE-TRANSLATE-WS-01` — **Gemini Live 동시통역 WebSocket 클라이언트** (폰 앱).
 *
 *  · 외부 라이브러리 없이 `SSLSocket` 위에 RFC 6455 WebSocket 을 직접 구현한다([WebSocketFrameCodec], [LiveProtocol]).
 *  · API 키는 URL 이 아니라 업그레이드 요청의 `x-goog-api-key` 헤더로만 보낸다([LiveEndpointPolicy]).
 *  · 20ms(640바이트) 16kHz PCM 조각을 base64 로 감싸 `realtimeInput.audio` 로 보내고,
 *    서버의 텍스트 자막·24kHz PCM 오디오·goAway·세션 재개 핸들·오류를 [Listener] 로 알린다.
 *  · 실제 Google Live 엔드포인트와의 연결·음질은 이 작업 환경에서 키가 없어 미확인이다(프로토콜·프레이밍은 JVM 테스트로 검증).
 */
class GeminiLiveClient(
    private val apiKey: String,
    private val targetLang: String,
    private val sourceLang: String = "ko",
    private val listener: Listener
) {
    interface Listener {
        fun onSetupComplete()
        fun onText(text: String, turnComplete: Boolean)
        fun onAudio(base64: String, mimeType: String)
        fun onGoAway(timeLeftMs: Long)
        fun onResumption(handle: String)
        fun onError(code: Int, message: String)
        fun onClosed(reason: String)
    }

    companion object {
        private const val TAG = "GeminiLive"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 180_000
    }

    @Volatile private var running = false
    private var socket: SSLSocket? = null
    @Volatile private var out: OutputStream? = null
    private val writeLock = Any()
    private val framer = LiveAudioFramer()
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
        running = true
        Thread({ runLoop(handle) }, "gemini-live-ws").apply { isDaemon = true }.start()
    }

    private fun runLoop(handle: String) {
        var reason = ""
        try {
            val url = URL(LiveEndpointPolicy.WS_ENDPOINT)
            val raw = Socket().let { s ->
                val factory = javax.net.ssl.SSLSocketFactory.getDefault()
                val plain = factory.createSocket(url.host, 443)
                plain as SSLSocket
            }
            raw.soTimeout = CONNECT_TIMEOUT_MS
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
            out = o
            val input = BufferedInputStream(raw.inputStream, 32 * 1024)
            val headers = readHttpHeaders(input)
            val firstLine = headers.lineSequence().firstOrNull().orEmpty()
            if (!firstLine.contains(" 101")) {
                val code = Regex("HTTP/1\\.[01] (\\d{3})").find(firstLine)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                listener.onError(code, "Live WebSocket 업그레이드 실패: ${firstLine.take(80)}")
                reason = "upgrade_failed"
                return
            }
            val setup = if (handle.isBlank()) LiveProtocol.buildSetupMessage(targetLang, sourceLang)
            else LiveProtocol.buildResumeSetupMessage(targetLang, handle, sourceLang)
            sendTextFrame(setup)
            val assembler = WebSocketFrameCodec.MessageAssembler()
            while (running) {
                val frame = WebSocketFrameCodec.readServerFrame(input) ?: break
                when (frame.opcode) {
                    WebSocketFrameCodec.OP_PING -> sendFrame(WebSocketFrameCodec.OP_PONG, frame.payload)
                    WebSocketFrameCodec.OP_CLOSE -> {
                        // v1.8.1: 종료 코드(1000 정상 · 1008 정책/120초 무입력 등)를 읽어 사유로 남긴다
                        val closeCode = closeCodeOf(frame.payload)
                        reason = if (closeCode > 0) "close:$closeCode" else "server_close"
                        if (closeCode > 0 && closeCode != 1000) {
                            listener.onError(closeCode, "Live WebSocket 종료 코드 $closeCode")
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
        } finally {
            running = false
            out = null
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
            setupComplete = true
            listener.onSetupComplete()
        }
        if (ev.isError) listener.onError(ev.errorCode, ev.errorMessage)
        if (ev.goAwayTimeLeftMs >= 0L) listener.onGoAway(ev.goAwayTimeLeftMs)
        if (ev.resumptionHandle.isNotBlank()) {
            resumptionHandle = ev.resumptionHandle
            listener.onResumption(ev.resumptionHandle)
        }
        if (ev.text.isNotBlank() || ev.turnComplete) listener.onText(ev.text, ev.turnComplete)
        if (ev.hasAudio) listener.onAudio(ev.audioBase64, ev.audioMime)
    }

    /** 폰 마이크 PCM(16kHz)을 20ms 프레임으로 잘라 전송한다 */
    fun sendAudio(pcm: ByteArray, offset: Int = 0, length: Int = pcm.size - offset) {
        if (!running || out == null) return
        val frames = framer.push(pcm, offset, length)
        for (f in frames) {
            sendTextFrame(LiveProtocol.buildAudioMessage(Base64.encodeToString(f, Base64.NO_WRAP)))
        }
    }

    fun sendText(text: String) {
        if (text.isBlank()) return
        sendTextFrame(LiveProtocol.buildTextMessage(text))
    }

    fun close() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
    }

    fun isRunning(): Boolean = running

    private fun sendTextFrame(json: String) = sendFrame(WebSocketFrameCodec.OP_TEXT, json.toByteArray(Charsets.UTF_8))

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
class LiveAudioPlayer {
    private var track: AudioTrack? = null
    private var sampleRate: Int = LiveAudioPolicy.OUTPUT_SAMPLE_RATE

    /** v1.8.1 `STOP-FLUSH-TTS-QUEUE-01`: 정지·세션 종료 뒤에는 늦게 온 오디오 콜백도 재생하지 않는다 */
    @Volatile private var released = false

    fun play(base64Pcm: String, mimeType: String) {
        if (released) return
        val bytes = try { Base64.decode(base64Pcm, Base64.DEFAULT) } catch (_: Exception) { return }
        if (bytes.isEmpty()) return
        val rate = Regex("rate=(\\d+)").find(mimeType)?.groupValues?.get(1)?.toIntOrNull() ?: LiveAudioPolicy.OUTPUT_SAMPLE_RATE
        ensureTrack(rate)
        val t = track ?: return
        if (released) return
        try {
            t.write(bytes, 0, bytes.size)
            if (t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
        } catch (e: Exception) {
            Log.w("LiveAudio", "재생 실패: ${e.message}")
        }
    }

    private fun ensureTrack(rate: Int) {
        if (track != null && sampleRate == rate) return
        releaseTrack()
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
                .setBufferSizeInBytes(maxOf(minBuf, rate * 2 / 5))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) { null }
    }

    /** v1.8.1: 즉시 재생 중지 + 버퍼 비우기 — 정지·폴백·세션 종료 시 뒤늦은 오디오 버스트를 막는다 */
    fun flush() {
        try { track?.pause() } catch (_: Exception) {}
        try { track?.flush() } catch (_: Exception) {}
        try { track?.stop() } catch (_: Exception) {}
    }

    fun release() {
        released = true
        flush()
        releaseTrack()
    }

    private fun releaseTrack() {
        try { track?.stop() } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        track = null
    }
}
