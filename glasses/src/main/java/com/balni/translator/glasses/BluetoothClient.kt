package com.balni.translator.glasses

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Log
import com.balni.translator.shared.protocol.ApkChunkInfo
import com.balni.translator.shared.protocol.ApkResult
import com.balni.translator.shared.protocol.ApkStartInfo
import com.balni.translator.shared.protocol.GlassesVersion
import com.balni.translator.shared.protocol.MicChunk
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.ReplyMessage
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TapMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.update.ApkTransfer
import com.balni.translator.shared.update.ReleaseManifest
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID

/**
 * 폰(블루투스 SPP 서버)에 붙는 안경 쪽 클라이언트 — Balni 내비·유튜브영상번역과 같은 방식이다.
 *
 * · **본드(페어링) 기기만** 접속한다 — `bondedDevices` 중 `bondState == BOND_BONDED` 인 기기만 후보.
 * · **secure RFCOMM 우선**, 실패하면 insecure, 그래도 안 되면 채널 1 폴백(검증된 순서).
 * · 전송 writer 는 `synchronized` — 자막·상태·터치·오디오 조각이 서로 섞이지 않는다.
 * · 접속하면 `hello` + `version_info` 를 보내 폰이 세션·펌업 여부를 판단한다.
 * · 수신: `subtitle` / `status` / `clear` / `mic_req`(안경 직접 녹음 시작·정지) / `apk_*`.
 * · 송신: `tap` / `longpress` / `toggle` / `mic_chunk` / `apk_result`.
 */
class BluetoothClient(
    private val context: Context,
    private val onSubtitle: (SubtitleMessage) -> Unit,
    private val onStatus: (StatusMessage) -> Unit = {},
    private val onConnection: (Boolean) -> Unit,
    private val onClear: () -> Unit = {},
    private val onReply: (ReplyMessage?) -> Unit = {},
    private val onMicRequest: (Boolean) -> Unit = {},
    private val onApkProgress: (sentChunks: Int, totalChunks: Int) -> Unit = { _, _ -> },
    private val onApkReady: (File, ApkStartInfo) -> Unit = { _, _ -> },
    private val onApkFailed: (String) -> Unit = {},
    private val appVersionCode: Int = 0,
    private val appVersionName: String = ""
) {
    companion object {
        private const val TAG = "TranslatorBtClient"
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val RECONNECT_DELAY_MS = 2_500L
        private const val UPDATE_FILE_NAME = "balni-translator-glasses-update.apk"
        /** 폰이 마이크 경로를 안경 직접 녹음으로 바꾸면 이 크기의 PCM 조각이 올라온다(100ms) */
        const val MAX_LINE_CHARS = 65_536
    }

    @Volatile private var running = false
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var writer: BufferedWriter? = null

    private var apkOut: BufferedOutputStream? = null
    private var apkFile: File? = null
    private var apkInfo: ApkStartInfo? = null
    private var apkChunks = 0

    /** 연결된 폰의 주소 — 로그·검증용(휴대폰 번호 아님) */
    @Volatile var connectedAddress: String = ""
        private set

    fun start() {
        if (running) return
        running = true
        Thread { connectLoop() }.start()
    }

    fun stop() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        writer = null
        connectedAddress = ""
        closeApkReceiver()
        onConnection(false)
    }

    /** 본드(페어링) 기기만 — 폰(주요 기기 클래스 0x200) 먼저, 없으면 본드 기기 전체 */
    @SuppressLint("MissingPermission")
    fun bondedCandidates(adapter: BluetoothAdapter): List<BluetoothDevice> {
        val bonded = try { adapter.bondedDevices?.toList() ?: emptyList() } catch (_: Exception) { emptyList() }
        val verified = bonded.filter {
            try { it.bondState == BluetoothDevice.BOND_BONDED } catch (_: Exception) { false }
        }
        val phones = verified.filter {
            try { it.bluetoothClass?.majorDeviceClass == 0x200 } catch (_: Exception) { false }
        }
        return if (phones.isNotEmpty()) phones else verified
    }

    @SuppressLint("MissingPermission")
    private fun connectLoop() {
        val adapter: BluetoothAdapter? =
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter == null) {
            Log.w(TAG, "블루투스 없음")
            return
        }
        while (running) {
            // v1.1: 권한(BLUETOOTH_CONNECT) 허용 전에 adapter.isEnabled 가 예외를 던져 연결 스레드가 죽지 않게 try 안으로 넣는다
            val adapterEnabled = try { adapter.isEnabled } catch (_: Exception) { false }
            if (!adapterEnabled) {
                Thread.sleep(RECONNECT_DELAY_MS)
                continue
            }
            try { adapter.cancelDiscovery() } catch (_: Exception) {}
            val candidates = bondedCandidates(adapter)
            var connected = false
            for (device in candidates) {
                if (!running) break
                val s = tryConnect(device)
                if (s != null) {
                    socket = s
                    connectedAddress = try { device.address } catch (_: Exception) { "" }
                    writer = BufferedWriter(OutputStreamWriter(s.outputStream, Charsets.UTF_8))
                    connected = true
                    onConnection(true)
                    sendHello()
                    sendVersionInfo()
                    Log.i(TAG, "폰 연결됨(본드 검증): ${safeName(device)}")
                    readLoop(s)
                    try { s.close() } catch (_: Exception) {}
                    socket = null
                    writer = null
                    connectedAddress = ""
                    onConnection(false)
                    break
                }
            }
            if (!connected && running) Thread.sleep(RECONNECT_DELAY_MS)
        }
    }

    @SuppressLint("MissingPermission")
    private fun safeName(device: BluetoothDevice): String = try { device.name ?: device.address } catch (_: Exception) { "?" }

    /** secure 우선 → insecure → 채널 1 리플렉션 폴백 */
    @SuppressLint("MissingPermission")
    private fun tryConnect(device: BluetoothDevice): BluetoothSocket? {
        val attempts = listOf<Pair<String, () -> BluetoothSocket>>(
            "secure" to { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            "insecure" to { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            "channel1" to {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                m.invoke(device, 1) as BluetoothSocket
            }
        )
        for ((label, attempt) in attempts) {
            if (!running) break
            try {
                val s = attempt()
                s.connect()
                return s
            } catch (e: Exception) {
                Log.w(TAG, "$label 연결 시도 실패: ${e.message}")
            }
        }
        return null
    }

    private fun readLoop(socket: BluetoothSocket) {
        try {
            val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8), 32 * 1024)
            while (running) {
                val line = reader.readLine() ?: break
                if (line.length > MAX_LINE_CHARS) continue
                when (TranslatorCodec.typeOf(line)) {
                    Protocol.MessageType.SUBTITLE -> TranslatorCodec.decodeSubtitle(line)?.let(onSubtitle)
                    Protocol.MessageType.STATUS -> TranslatorCodec.decodeStatus(line)?.let(onStatus)
                    Protocol.MessageType.CLEAR -> onClear()
                    Protocol.MessageType.REPLY -> onReply(TranslatorCodec.decodeReply(line))
                    Protocol.MessageType.MIC_REQ -> TranslatorCodec.decodeMicRequest(line)?.let(onMicRequest)
                    Protocol.MessageType.APK_START -> startApkReceive(TranslatorCodec.decodeApkStart(line))
                    Protocol.MessageType.APK_CHUNK -> writeApkChunk(TranslatorCodec.decodeApkChunk(line))
                    Protocol.MessageType.APK_END -> finishApkReceive()
                    else -> Log.d(TAG, "무시: 알 수 없는 메시지")
                }
            }
        } catch (e: Exception) {
            if (running) Log.w(TAG, "읽기 종료: ${e.message}")
        } finally {
            closeApkReceiver()
        }
    }

    private fun send(line: String): Boolean {
        val w = writer ?: return false
        return try {
            synchronized(w) {
                w.write(line)
                w.newLine()
                w.flush()
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "전송 실패: ${e.message}")
            false
        }
    }

    fun isConnected(): Boolean = writer != null

    fun sendHello(): Boolean = send(TranslatorCodec.encodeHello())

    fun sendVersionInfo(): Boolean =
        send(TranslatorCodec.encodeVersionInfo(GlassesVersion(appVersionCode, appVersionName)))

    fun sendTap(kind: String = TapMessage.KIND_RESUME, index: Int = -1): Boolean = send(TranslatorCodec.encodeTap(kind, index))

    fun sendLongPress(): Boolean = send(TranslatorCodec.encodeLongPress())

    fun sendToggle(): Boolean = send(TranslatorCodec.encodeToggle())

    fun sendMicStart(sampleRate: Int = 16000): Boolean = send(TranslatorCodec.encodeMicStart(sampleRate))

    fun sendMicChunk(chunk: MicChunk): Boolean = send(TranslatorCodec.encodeMicChunk(chunk))

    fun sendMicStop(): Boolean = send(TranslatorCodec.encodeMicStop())

    /** v1.2: 안경 배터리 % 를 폰에 보고 */
    fun sendBattery(percent: Int): Boolean = send(TranslatorCodec.encodeBattery(percent))

    // ── 안경 앱 무선 펌업 수신 ────────────────────────────────────────

    private fun startApkReceive(info: ApkStartInfo?) {
        if (info == null) {
            Log.w(TAG, "apk_start 해석 실패")
            return
        }
        closeApkReceiver()
        apkInfo = info
        apkChunks = 0
        val file = File(context.cacheDir, UPDATE_FILE_NAME)
        apkFile = file
        apkOut = try {
            BufferedOutputStream(FileOutputStream(file))
        } catch (e: Exception) {
            Log.w(TAG, "APK 파일을 열지 못했습니다: ${e.message}")
            apkFile = null
            null
        }
        Log.i(TAG, "안경 앱 수신 시작 — ${info.totalSize}B / ${info.totalChunks}조각 (v${info.versionCode})")
        onApkProgress(0, info.totalChunks)
    }

    private fun writeApkChunk(chunk: ApkChunkInfo?) {
        if (chunk == null) return
        val out = apkOut ?: return
        val bytes = ApkTransfer.decodeChunk(chunk.data) ?: return
        try {
            out.write(bytes)
        } catch (e: Exception) {
            Log.w(TAG, "APK 조각 쓰기 실패: ${e.message}")
            return
        }
        apkChunks++
        val total = apkInfo?.totalChunks ?: 0
        if (apkChunks % 20 == 0 || apkChunks == total) onApkProgress(apkChunks, total)
    }

    private fun finishApkReceive() {
        val info = apkInfo
        val file = apkFile
        try { apkOut?.flush() } catch (_: Exception) {}
        try { apkOut?.close() } catch (_: Exception) {}
        apkOut = null
        apkFile = null
        apkInfo = null
        val received = apkChunks
        apkChunks = 0
        if (info == null || file == null) {
            sendApkResult(false, "APK 수신 정보가 없습니다")
            onApkFailed("APK 수신 정보가 없습니다")
            return
        }
        if (!file.exists() || file.length() <= 0L) {
            sendApkResult(false, "받은 파일이 비어 있습니다")
            onApkFailed("받은 파일이 비어 있습니다")
            return
        }
        if (info.totalSize > 0 && file.length() != info.totalSize) {
            sendApkResult(false, "크기가 다릅니다 (${file.length()}/${info.totalSize})")
            onApkFailed("크기가 다릅니다")
            return
        }
        val actual = try {
            FileInputStream(file).use { ApkTransfer.sha256Hex(it) }
        } catch (e: Exception) {
            Log.w(TAG, "해시 계산 실패: ${e.message}")
            ""
        }
        if (info.sha256.isNotBlank() && !ReleaseManifest.sha256Matches(info.sha256, actual)) {
            sendApkResult(false, "SHA-256 불일치")
            onApkFailed("SHA-256 불일치 — 다시 받아 주세요")
            file.delete()
            return
        }
        Log.i(TAG, "안경 앱 수신·검증 완료 (${file.length()}B, $received 조각)")
        sendApkResult(true, "안경 앱 준비 완료 (${file.length()}B)")
        onApkReady(file, info)
    }

    private fun sendApkResult(ok: Boolean, message: String) {
        send(TranslatorCodec.encodeApkResult(ApkResult(ok, message)))
    }

    private fun closeApkReceiver() {
        try { apkOut?.close() } catch (_: Exception) {}
        apkOut = null
        apkFile = null
        apkInfo = null
        apkChunks = 0
    }
}
