package com.balni.translator.glasses

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import com.balni.translator.shared.protocol.MicChunk

/**
 * **안경 앱 직접 녹음** — 로키드 안경의 마이크를 16kHz 모노 PCM 으로 읽어 블루투스 SPP 로 폰에 보낸다.
 *
 * · 폰 설정의 마이크 경로가 `안경 직접 녹음` 일 때만 폰이 `mic_req on:true` 를 보낸다.
 * · 100ms(3,200바이트) 조각을 Base64 JSON(`mic_chunk`)으로 보낸다 — 32KB/s, SPP 2.1Mbps 안.
 * · 실기기 미확인: 안경에서 `AudioRecord` 가 마이크를 잡을 수 있는지·배터리 소모는 실측 전이다.
 * · 정지·오류·화면 종료 시 `AudioRecord` 를 즉시 반납한다.
 */
class GlassesMicRecorder(
    private val client: BluetoothClient,
    private val onState: (Boolean) -> Unit = {},
    private val onError: (String) -> Unit = {}
) {
    companion object {
        private const val TAG = "GlassesMicRecorder"
        const val SAMPLE_RATE = 16000
        /** v1.7.2-GLASSES-MIC-CHUNK-OPT-01: 100ms → 200ms(6,400바이트) — JSON·SPP flush 빈도 절반 */
        const val CHUNK_BYTES = 6400
    }

    @Volatile private var running = false
    private var record: AudioRecord? = null
    private var thread: Thread? = null

    val isRunning: Boolean get() = running

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) {
            onError("안경 마이크를 열 수 없습니다 (버퍼 오류)")
            return false
        }
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, CHUNK_BYTES * 4)
            )
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord 생성 실패: ${e.message}")
            onError("안경 마이크를 열지 못했습니다: ${e.message}")
            return false
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            try { rec.release() } catch (_: Exception) {}
            onError("안경 마이크가 초기화되지 않았습니다")
            return false
        }
        record = rec
        running = true
        try {
            rec.startRecording()
        } catch (e: Exception) {
            Log.w(TAG, "녹음 시작 실패: ${e.message}")
            running = false
            try { rec.release() } catch (_: Exception) {}
            record = null
            onError("안경 마이크 녹음을 시작하지 못했습니다")
            return false
        }
        client.sendMicStart(SAMPLE_RATE)
        onState(true)
        thread = Thread { loop(rec) }.also { it.start() }
        return true
    }

    private fun loop(rec: AudioRecord) {
        val buf = ByteArray(CHUNK_BYTES)
        var seq = 0
        try {
            while (running) {
                var filled = 0
                while (filled < CHUNK_BYTES && running) {
                    val n = try { rec.read(buf, filled, CHUNK_BYTES - filled) } catch (_: Exception) { -1 }
                    if (n < 0) break
                    if (n == 0) continue
                    filled += n
                }
                if (!running) break
                if (filled > 0) {
                    val bytes = if (filled == CHUNK_BYTES) buf else buf.copyOf(filled)
                    val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    val ok = client.sendMicChunk(MicChunk(seq = seq, sampleRate = SAMPLE_RATE, data = b64, final = false))
                    seq++
                    if (!ok) break
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "녹음 루프 오류: ${e.message}")
        } finally {
            releaseInternal(sendStop = true)
        }
    }

    fun stop() {
        if (!running && record == null) return
        running = false
        try { record?.stop() } catch (_: Exception) {}
        // v1.2 P2-15: UI 스레드에서 join(400ms) 대기하지 않는다 — 워커 종료 대기는 배경에서
        val t = thread
        thread = null
        if (t != null && t !== Thread.currentThread()) {
            try { Thread { try { t.join(400) } catch (_: Exception) {} }.start() } catch (_: Exception) {}
        }
        releaseInternal(sendStop = true)
    }

    private fun releaseInternal(sendStop: Boolean) {
        val wasRunning = running || record != null
        running = false
        try { record?.release() } catch (_: Exception) {}
        record = null
        if (sendStop && wasRunning) {
            try { client.sendMicStop() } catch (_: Exception) {}
            onState(false)
        }
    }

    fun canRecord(context: android.content.Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
}
