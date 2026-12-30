package com.balni.translator.phone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Log
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.SppOutboundQueue
import com.balni.translator.shared.protocol.TranslatorCodec
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID

/**
 * 안경과의 블루투스 SPP 서버 — Balni 내비·유튜브영상번역과 같은 구조.
 *
 * · 폰이 서버, 안경이 클라이언트로 접속한다.
 * · **secure RFCOMM 우선**(`listenUsingRfcommWithServiceRecord`), 실패하면 insecure 폴백([insecureFallback]).
 * · **본드(페어링) 기기만** 받는다 — `socket.remoteDevice.bondState == BOND_BONDED` 가 아니면 즉시 닫는다.
 * · 메시지는 JSON 한 줄(`\n` 구분). 안경 직접 녹음 PCM 조각이 올라오므로 한 줄 최대 **65,536자**까지 읽는다.
 * · v1.7.1-SPP-ASYNC-QUEUE-FIX-01: **메인 스레드에서 직접 write/flush 하지 않는다**.
 *   연결마다 송신 스레드 1개 + 유한 큐([SppOutboundQueue])를 두어 [broadcast] 는 큐에 넣기만 한다(ANR 방지).
 *   상태(status)·자막(subtitle)은 아직 안 나간 같은 종류를 **최신값으로 덮어쓰기**하고, APK 조각은 버리지 않도록
 *   자리가 날 때까지 잠시 기다린다(호출부는 백그라운드 전송 스레드).
 *   APK 전송과 상태 송신 락이 분리돼 펌업 중에도 HUD 가 멈추지 않는다.
 * · 같은 본드 주소로 새 세션이 들어오면 **기존 중복 소켓을 닫고** 새 세션만 유지한다.
 * · 새 안경이 접속하면 `[replayJson]`(현재 세션 상태·최근 번역)을 곧바로 다시 보낸다 → 재연결 복원.
 */
class GlassesLink(
    private val context: Context,
    private val onClientChanged: (() -> Unit)? = null,
    private val onMessage: ((String) -> Unit)? = null
) {
    companion object {
        private const val TAG = "TranslatorGlassesLink"
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val SERVICE_NAME_SECURE = "BalniTranslator_S"
        private const val SERVICE_NAME_INSECURE = "BalniTranslator"
        const val MAX_LINE_CHARS = 65_536
        const val GLASSES_BT_NAME = "Glasses_7727"

        /** 메시지 종류 → 큐 종류(상태·자막은 최신값 덮어쓰기, APK 는 blocking) */
        fun kindOf(json: String): SppOutboundQueue.Kind = when (TranslatorCodec.typeOf(json)) {
            Protocol.MessageType.STATUS -> SppOutboundQueue.Kind.STATUS
            Protocol.MessageType.SUBTITLE -> SppOutboundQueue.Kind.SUBTITLE
            Protocol.MessageType.REPLY -> SppOutboundQueue.Kind.REPLY
            Protocol.MessageType.CLEAR -> SppOutboundQueue.Kind.CLEAR
            Protocol.MessageType.MIC_REQ -> SppOutboundQueue.Kind.MIC_REQ
            Protocol.MessageType.APK_START, Protocol.MessageType.APK_END -> SppOutboundQueue.Kind.APK_CTRL
            Protocol.MessageType.APK_CHUNK -> SppOutboundQueue.Kind.APK_CHUNK
            else -> SppOutboundQueue.Kind.OTHER
        }
    }

    /** 연결 하나 — 소켓 + 유한 큐 + 전용 송신 스레드 */
    private class Session(val socket: BluetoothSocket, val address: String) {
        val outbox = SppOutboundQueue(SppOutboundQueue.DEFAULT_CAPACITY)
        @Volatile private var writer: BufferedWriter? = null
        private var thread: Thread? = null

        fun start() {
            writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
            thread = Thread { writeLoop() }.also { it.start() }
        }

        private fun writeLoop() {
            try {
                val w = writer ?: return
                while (true) {
                    val item = outbox.take() ?: break
                    w.write(item.json)
                    w.newLine()
                    w.flush()
                }
            } catch (e: Exception) {
                Log.w(TAG, "전송 실패: ${e.message}")
            } finally {
                close()
            }
        }

        /** 큐를 닫고 소켓을 닫는다 — readLoop 가 끝나며 세션을 정리한다 */
        fun close() {
            outbox.close()
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private val sessions = java.util.Collections.synchronizedList(ArrayList<Session>())
    private var secureServer: BluetoothServerSocket? = null
    private var insecureServer: BluetoothServerSocket? = null

    @Volatile private var running = false

    val clientCount: Int get() = sessions.size
    val isRunning: Boolean get() = running

    /** secure 서버가 열렸는지 — false 면 insecure 폴백으로 동작 */
    @Volatile var secureActive: Boolean = false
        private set

    /** 접속할 때마다 다시 보낼 현재 세션 상태(상태 + 마지막 자막) */
    @Volatile var replayJson: String? = null

    /** v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01: 마지막으로 보낸 자막 원문 — 전송 실패·재연결 뒤 그대로 재전송한다 */
    @Volatile var lastSubtitleJson: String? = null
        private set

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = manager?.adapter
        if (adapter == null) {
            Log.w(TAG, "블루투스를 쓸 수 없습니다")
            running = false
            return
        }
        try {
            secureServer = adapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME_SECURE, SPP_UUID)
            secureActive = true
            acceptLoop(secureServer!!, "Secure")
            Log.i(TAG, "Secure SPP 서버 대기 중")
        } catch (e: Exception) {
            Log.w(TAG, "secure 서버 시작 실패: ${e.message}")
        }
        if (secureServer == null) {
            try {
                insecureServer = adapter.listenUsingInsecureRfcommWithServiceRecord(SERVICE_NAME_INSECURE, SPP_UUID)
                secureActive = false
                acceptLoop(insecureServer!!, "Insecure")
                Log.i(TAG, "Insecure SPP 서버 대기 중(폴백)")
            } catch (e: Exception) {
                Log.w(TAG, "insecure 서버 시작 실패: ${e.message}")
            }
        }
        if (secureServer == null && insecureServer == null) running = false
    }

    /** 본드(페어링) 기기인가 — 안경 본드 검증 */
    @SuppressLint("MissingPermission")
    fun isBondedDevice(device: BluetoothDevice?): Boolean {
        if (device == null) return false
        return try {
            device.bondState == BluetoothDevice.BOND_BONDED
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun acceptLoop(server: BluetoothServerSocket, label: String) {
        Thread {
            while (running) {
                try {
                    val socket = server.accept() ?: continue
                    val device = try { socket.remoteDevice } catch (_: Exception) { null }
                    if (!isBondedDevice(device)) {
                        val addr = try { device?.address } catch (_: Exception) { "?" }
                        Log.w(TAG, "$label 연결 거부 — 본드되지 않은 기기($addr)")
                        try { socket.close() } catch (_: Exception) {}
                        continue
                    }
                    val address = try { device?.address ?: "?" } catch (_: Exception) { "?" }
                    val name = try { device?.name } catch (_: Exception) { null }
                    Log.i(TAG, "$label 연결됨(본드 검증): ${name ?: address}")
                    // v1.7.1-SPP-ASYNC-QUEUE-FIX-01: 같은 본드 주소의 기존(중복) 세션을 먼저 닫는다
                    val stale = snapshot().filter { it.address == address }
                    if (stale.isNotEmpty()) {
                        Log.i(TAG, "같은 본드 주소 중복 세션 정리($address ×${stale.size})")
                        for (old in stale) {
                            sessions.remove(old)
                            old.close()
                        }
                    }
                    val session = Session(socket, address)
                    try {
                        session.start()
                    } catch (e: Exception) {
                        Log.w(TAG, "$label 송신 스레드 시작 실패: ${e.message}")
                        session.close()
                        continue
                    }
                    sessions.add(session)
                    onClientChanged?.invoke()
                    // v1.2 P1-09: 접속 직후 replayJson 전송을 없앴다 — 안경 hello → replaySessionToGlasses() 한 경로로 통일
                    readLoop(session)
                } catch (e: Exception) {
                    if (running) Log.w(TAG, "$label accept 오류: ${e.message}")
                }
            }
        }.start()
    }

    private fun readLoop(session: Session) {
        Thread {
            try {
                val reader = BufferedReader(InputStreamReader(session.socket.inputStream, Charsets.UTF_8), 32 * 1024)
                while (running) {
                    val line = reader.readLine() ?: break
                    if (line.length > MAX_LINE_CHARS) continue
                    // 대화 원문·음성 내용은 로그에 남기지 않는다 — 종류만 디버그
                    Log.d(TAG, "안경 → 폰 메시지 ${line.length}자")
                    onMessage?.invoke(line)
                }
            } catch (_: Exception) {
            } finally {
                sessions.remove(session)
                session.close()
                onClientChanged?.invoke()
                Log.i(TAG, "안경 연결 종료 (남은 ${sessions.size}대)")
            }
        }.start()
    }

    private fun snapshot(): List<Session> = synchronized(sessions) { sessions.toList() }

    /**
     * 모든 안경에 한 줄 보내기 — 실제 전송은 각 세션의 송신 스레드가 한다(여기서는 큐에 넣기만).
     * @return 큐에 들어간 대수
     */
    fun broadcast(json: String): Int {
        val list = snapshot()
        val kind = kindOf(json)
        val prevLastSubtitle = lastSubtitleJson
        if (kind == SppOutboundQueue.Kind.SUBTITLE) lastSubtitleJson = json
        // v1.8 #16-orig N12: 부분 자막("… · 받는 중")은 재연결 재전송 대상에서 제외한다 — 직전 완성 자막을 유지
        if (kind == SppOutboundQueue.Kind.SUBTITLE && com.balni.translator.shared.v18.ReplayPartialPolicy.isPartialSubtitle(json)) {
            lastSubtitleJson = prevLastSubtitle
        }
        val item = SppOutboundQueue.Item(json, kind)
        var sent = 0
        for (s in list) {
            val ok = if (kind == SppOutboundQueue.Kind.APK_CHUNK || kind == SppOutboundQueue.Kind.APK_CTRL) {
                // APK 는 잃으면 안 된다 — 자리가 날 때까지 잠시 기다린다(호출부는 백그라운드 스레드)
                s.outbox.offerBlocking(item)
            } else {
                s.outbox.offer(item)
            }
            if (ok) sent++
        }
        return sent
    }

    /** 지금 상태를 보내고 다음 접속 때 다시 보낼 수 있게 기억한다 */
    fun broadcastAndRemember(json: String): Int {
        // v1.8 #16-orig N12: 스트리밍 부분 자막은 replay 에 넣지 않는다
        if (!com.balni.translator.shared.v18.ReplayPartialPolicy.isPartialSubtitle(json)) replayJson = json
        return broadcast(json)
    }

    /** v1.7.4: 마지막 자막을 다시 보낸다 — 연결 재복구·전송 실패 뒤 안경이 `통역 대기 중` 에 머물지 않게 */
    fun resendLastSubtitle(): Int {
        val json = lastSubtitleJson ?: return 0
        return broadcast(json)
    }

    fun stop() {
        running = false
        try { secureServer?.close() } catch (_: Exception) {}
        try { insecureServer?.close() } catch (_: Exception) {}
        secureServer = null
        insecureServer = null
        for (s in snapshot()) {
            try { s.close() } catch (_: Exception) {}
        }
        sessions.clear()
        onClientChanged?.invoke()
        Log.i(TAG, "SPP 서버 종료")
    }
}
