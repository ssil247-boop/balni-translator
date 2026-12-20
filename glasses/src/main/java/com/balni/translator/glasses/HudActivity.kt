package com.balni.translator.glasses

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TapMessage
import com.balni.translator.shared.update.ApkTransfer
import java.io.File

/**
 * 안경 앱 본 화면 — 폰이 보내는 번역을 480×640 **#00FF66 단색 녹색 HUD** 로 그린다.
 *
 *  · 상단/중앙: 상대 말 한국어 번역 또는 내가 읽을 한글 발음 (30px 3줄 / 긴급 24px 3줄)
 *  · 하단 스트립: 숫자·금액·시간·게이트 + 연결/마이크/턴/잠금 + 배터리
 *  · 한 번 탭 = 폰에 `tap resume`(읽기 잠금 해제·다음 페이지·스트립 확인)
 *  · 길게 누르기 = `longpress`(상대 말 듣기로 전환) · 두 번 탭/KEYCODE_ENTER = 종료
 *  · 폰이 `mic_req` 를 보내면(마이크 경로 = 안경 직접 녹음) 안경 마이크로 16kHz PCM 을 보낸다 — 실기기 미확인
 */
class HudActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "TranslatorHud"
        private const val RC_BT = 200
        private const val RC_MIC = 201
        private const val ROKID_DOUBLE_BACK_ACTION = "com.rokid.glass.homekey.doubleback"
        private const val CLOSING_MESSAGE = "Balni 양방향 통역을 종료합니다"
        private const val CLOSING_MS = 1_500L
        private const val EXIT_ON_STOP_DELAY_MS = 400L
        private const val STATUS_SHOW_MS = 8_000L
    }

    private lateinit var hudView: HudView
    private lateinit var btClient: BluetoothClient
    private lateinit var micRecorder: GlassesMicRecorder
    private var launchingExternal = false
    private var shuttingDown = false
    private var pendingMicStart = false
    private val handler = Handler(Looper.getMainLooper())
    private var exitRunnable: Runnable? = null

    private val clearSubtitleRunnable = Runnable {
        hudView.state = hudView.state.cleared()
    }
    private val clearStatusRunnable = Runnable {
        hudView.state = hudView.state.copy(statusText = "", notice = "")
    }

    private val doubleBackReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ROKID_DOUBLE_BACK_ACTION) shutdown()
        }
    }

    /** 안경 자체 배터리 — 하단 스트립 배터리 박스에 쓴다 */
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                val level = intent.getIntExtra("level", -1)
                val scale = intent.getIntExtra("scale", 100)
                if (level >= 0 && scale > 0) {
                    val pct = (level * 100 / scale).coerceIn(0, 100)
                    hudView.state = hudView.state.withBattery(pct)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hud)
        goFullscreen()
        hudView = findViewById(R.id.hudView)

        hudView.onSingleTap = {
            // 읽기 잠금 중이면 재개, 여러 페이지면 다음 페이지, 그 밖에는 스트립 확인 — 폰이 최종 판단
            val state = hudView.state
            val kind = when {
                state.subtitle?.mode == HudMode.MY_PRON && state.status?.locked == true -> TapMessage.KIND_RESUME
                state.subtitle != null && state.subtitle.pages > 1 && state.subtitle.page < state.subtitle.pages -> TapMessage.KIND_NEXT
                state.stripForHud().isNotBlank() -> TapMessage.KIND_CONFIRM
                else -> TapMessage.KIND_RESUME
            }
            if (kind == TapMessage.KIND_CONFIRM) {
                hudView.state = hudView.state.confirmStrip()
                handler.removeCallbacks(clearStatusRunnable)
                handler.postDelayed(clearSubtitleRunnable, 4_000L)
            }
            btClient.sendTap(kind)
        }
        hudView.onLongPress = { btClient.sendLongPress() }
        hudView.onDoubleTap = { shutdown() }

        btClient = BluetoothClient(
            context = this,
            onSubtitle = { message -> runOnUiThread { showSubtitle(message) } },
            onStatus = { status -> runOnUiThread { applyStatus(status) } },
            onConnection = { connected ->
                runOnUiThread {
                    hudView.state = hudView.state.copy(btConnected = connected)
                    if (!connected) micRecorder.stop()
                }
            },
            onClear = {
                runOnUiThread {
                    handler.removeCallbacks(clearSubtitleRunnable)
                    hudView.state = hudView.state.cleared()
                }
            },
            onMicRequest = { on -> runOnUiThread { handleMicRequest(on) } },
            onApkProgress = { sent, total ->
                runOnUiThread { hudView.state = hudView.state.withNotice("안경 앱 업데이트 중 ${ApkTransfer.progressPercent(sent, total)}%") }
            },
            onApkReady = { file, info ->
                runOnUiThread {
                    hudView.state = hudView.state.withNotice("안경 앱 v${info.versionName} 준비 완료 — 설치 화면")
                    installApk(file)
                }
            },
            onApkFailed = { reason ->
                runOnUiThread { hudView.state = hudView.state.withNotice("안경 앱 받기 실패: $reason") }
            },
            appVersionCode = BuildConfig.VERSION_CODE,
            appVersionName = BuildConfig.VERSION_NAME
        )
        micRecorder = GlassesMicRecorder(
            client = btClient,
            onState = { on -> runOnUiThread { hudView.state = hudView.state.withMicStreaming(on) } },
            onError = { msg -> runOnUiThread { hudView.state = hudView.state.withNotice(msg) } }
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(doubleBackReceiver, IntentFilter(ROKID_DOUBLE_BACK_ACTION), Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(doubleBackReceiver, IntentFilter(ROKID_DOUBLE_BACK_ACTION))
            registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }
        sendStickyBattery()
        requestPermissions()
        btClient.start()
    }

    private fun sendStickyBattery() {
        try {
            val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra("level", -1) ?: -1
            val scale = intent?.getIntExtra("scale", 100) ?: 100
            if (level >= 0 && scale > 0) hudView.state = hudView.state.withBattery((level * 100 / scale).coerceIn(0, 100))
        } catch (_: Exception) {
        }
    }

    private fun showSubtitle(message: SubtitleMessage) {
        handler.removeCallbacks(clearSubtitleRunnable)
        handler.removeCallbacks(clearStatusRunnable)
        hudView.state = hudView.state.withSubtitle(message)
        val duration = message.durationMs.takeIf { it > 0 } ?: 8000L
        handler.postDelayed(clearSubtitleRunnable, duration)
        Log.d(TAG, "자막 표시: [${message.mode}] ${message.main.take(24)} (${duration}ms)")
    }

    private fun applyStatus(status: StatusMessage) {
        handler.removeCallbacks(clearStatusRunnable)
        hudView.state = hudView.state.withStatus(status)
        if (status.text.isNotBlank()) {
            handler.postDelayed(clearStatusRunnable, STATUS_SHOW_MS)
        }
    }

    private fun handleMicRequest(on: Boolean) {
        if (!on) {
            pendingMicStart = false
            micRecorder.stop()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingMicStart = true
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), RC_MIC)
            return
        }
        val started = micRecorder.start()
        if (!started) hudView.state = hudView.state.withNotice("안경 마이크를 열지 못했어요 — 설정에서 마이크를 '폰 마이크'로 바꿔 주세요")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == RC_MIC && pendingMicStart) {
            pendingMicStart = false
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (granted) {
                if (!micRecorder.start()) {
                    hudView.state = hudView.state.withNotice("안경 마이크를 열지 못했어요 — 폰 마이크로 바꿔 주세요")
                }
            } else {
                hudView.state = hudView.state.withNotice("안경 마이크 권한이 필요해요 — 폰 마이크로 바꿔 주세요")
            }
        }
    }

    private fun installApk(file: File) {
        try {
            launchingExternal = true
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            Log.i(TAG, "안경 앱 설치 화면을 열었습니다: ${file.name}")
        } catch (e: Exception) {
            launchingExternal = false
            Log.e(TAG, "설치 화면을 열지 못했습니다: ${e.message}")
            hudView.state = hudView.state.withNotice("설치 화면을 열지 못했습니다 — 폰에서 다시 보내 주세요")
        }
    }

    private fun requestPermissions() {
        val needed = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                needed.add(Manifest.permission.BLUETOOTH_CONNECT)
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)
                needed.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (needed.isNotEmpty()) ActivityCompat.requestPermissions(this, needed.toTypedArray(), RC_BT)
    }

    override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
        if (event != null && event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER) {
            shutdown()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        exitRunnable?.let { handler.removeCallbacks(it) }
        exitRunnable = null
        launchingExternal = false
    }

    override fun onStop() {
        super.onStop()
        if (launchingExternal || isFinishing) return
        val runnable = Runnable { shutdown(showMessage = false) }
        exitRunnable = runnable
        handler.postDelayed(runnable, EXIT_ON_STOP_DELAY_MS)
    }

    private fun shutdown(showMessage: Boolean = true) {
        if (shuttingDown) return
        shuttingDown = true
        exitRunnable?.let { handler.removeCallbacks(it) }
        try { micRecorder.stop() } catch (_: Exception) {}
        if (showMessage) {
            hudView.state = hudView.state.copy(closingMessage = CLOSING_MESSAGE)
            handler.postDelayed({ finishNow() }, CLOSING_MS)
        } else {
            finishNow()
        }
    }

    private fun finishNow() {
        btClient.stop()
        finishAndRemoveTask()
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    override fun onDestroy() {
        try { unregisterReceiver(doubleBackReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
        handler.removeCallbacksAndMessages(null)
        try { micRecorder.stop() } catch (_: Exception) {}
        btClient.stop()
        super.onDestroy()
    }

    private fun goFullscreen() {
        try { window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } catch (_: Exception) {}
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.decorView.windowInsetsController?.let { ctrl ->
                    ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
        } catch (_: Exception) {}
        try {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        } catch (_: Exception) {}
    }
}
