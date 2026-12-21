package com.balni.translator.phone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Log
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
 * · 모든 `writer` 전송은 `synchronized` — 자막·상태·펌업 조각이 섞이지 않는다.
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
    }

    private class Session(val socket: BluetoothSocket, val writer: BufferedWriter, val address: String)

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
                    val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
                    val session = Session(socket, writer, address)
                    sessions.add(session)
                    onClientChanged?.invoke()
                    // 접속 직후 한 번만 replayJson 을 보낸다 — hello 때 Runtime 이 상태·자막을 다시 보내 중복을 막는다(v1.1)
                    replayJson?.let { sendTo(writer, it); replayJson = null }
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
                try { session.socket.close() } catch (_: Exception) {}
                onClientChanged?.invoke()
                Log.i(TAG, "안경 연결 종료 (남은 ${sessions.size}대)")
            }
        }.start()
    }

    /** 모든 안경에 한 줄 보내기 — 보낸 대수 */
    fun broadcast(json: String): Int {
        val snapshot = sessions.toList()
        var sent = 0
        for (s in snapshot) {
            if (sendTo(s.writer, json)) sent++ else sessions.remove(s)
        }
        return sent
    }

    /** 지금 상태를 보내고 다음 접속 때 다시 보낼 수 있게 기억한다 */
    fun broadcastAndRemember(json: String): Int {
        replayJson = json
        return broadcast(json)
    }

    private fun sendTo(writer: BufferedWriter, json: String): Boolean = try {
        synchronized(writer) {
            writer.write(json)
            writer.newLine()
            writer.flush()
        }
        true
    } catch (e: Exception) {
        Log.w(TAG, "전송 실패: ${e.message}")
        false
    }

    fun stop() {
        running = false
        try { secureServer?.close() } catch (_: Exception) {}
        try { insecureServer?.close() } catch (_: Exception) {}
        secureServer = null
        insecureServer = null
        for (s in sessions.toList()) {
            try { s.socket.close() } catch (_: Exception) {}
        }
        sessions.clear()
        onClientChanged?.invoke()
        Log.i(TAG, "SPP 서버 종료")
    }
}
