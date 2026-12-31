package com.balni.translator.glasses

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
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
import com.balni.translator.shared.hud.BrightnessSyncPolicy
import com.balni.translator.shared.hud.EcoModePolicy
import com.balni.translator.shared.update.ApkTransfer
import com.balni.translator.shared.v174.SubtitleWaitingPolicy
import com.balni.translator.shared.v186.GlassesBrightnessCurveV186
import com.balni.translator.shared.v187.HudDiagV187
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
        private const val BATTERY_STALE_MS = 300_000L
    }

    private lateinit var hudView: HudView
    private lateinit var btClient: BluetoothClient
    private lateinit var micRecorder: GlassesMicRecorder
    private var launchingExternal = false
    private var shuttingDown = false
    private var pendingMicStart = false
    private val handler = Handler(Looper.getMainLooper())
    private var exitRunnable: Runnable? = null
    private var lastLongPressAt = 0L
    private var exitConfirmAt = 0L
    private var lowBatteryWarned = false
    /** v1.4 #22: 저전력(≤15%)·배터리 절약 모드·자동 슬립 밝기 상태 */
    private var lowBatteryActive = false
    private var sleeping = false
    private var lastHudActivityAt = 0L
    private var batteryAtElapsed = 0L
    private var lastSentBattery = -1

    private val sleepRunnable = Runnable {
        val state = hudView.state
        val idleMs = SystemClock.elapsedRealtime() - lastHudActivityAt
        val can = EcoModePolicy.canSleep(
            ecoOn = state.ecoModeForHud(),
            idleMs = idleMs,
            hasSubtitle = state.subtitle != null,
            hasReply = state.replyOptions().isNotEmpty(),
            hasNotice = state.noticeForHud().isNotBlank(),
            locked = state.status?.locked ?: false,
            closing = state.closingMessage.isNotBlank(),
            outdoor = state.outdoorModeForHud()
        )
        if (can && !sleeping) {
            sleeping = true
            // v1.8.4 `GLASSES-PERIODIC-REDRAW-01`: 잠들면 주기 갱신을 멈춘다
            hudView.periodicRedrawAllowed = false
            applyBrightness()
        }
    }
    private val batteryStaleCheck = object : Runnable {
        override fun run() {
            // v1.2: 5분 넘게 배터리 보고가 없으면 `--%` 로 표시한다
            if (batteryAtElapsed > 0L && SystemClock.elapsedRealtime() - batteryAtElapsed > BATTERY_STALE_MS) {
                batteryAtElapsed = 0L
                hudView.state = hudView.state.withBattery(-1)
            }
            handler.postDelayed(this, 30_000L)
        }
    }
    private val exitConfirmReset = Runnable {
        if (SystemClock.elapsedRealtime() - exitConfirmAt >= 2_400L) {
            hudView.state = hudView.state.copy(notice = "")
        }
    }

    private val clearSubtitleRunnable = Runnable {
        hudView.state = hudView.state.cleared()
        lastHudActivityAt = SystemClock.elapsedRealtime()
        scheduleSleep()
    }
    private val clearStatusRunnable = Runnable {
        hudView.state = hudView.state.copy(statusText = "", notice = "")
        lastHudActivityAt = SystemClock.elapsedRealtime()
        scheduleSleep()
    }

    /** 안경 시스템 기본 밝기 원값 — v1.8 #16: Balni 내비의 BrightnessSyncPolicy 와 동일하게 시스템 밝기를 읽어 창 밝기를 연동한다 */
    private var lastSystemBrightnessRaw: Int = -1
    private var baseBrightnessObserver: ContentObserver? = null
    /** v1.8.7 ④: 마지막으로 계산한 목표 밝기 — 진단 줄에 표시 */
    @Volatile private var lastTargetBrightness: Float = -1f

    private fun readSystemBrightness(): Int {
        return try {
            val raw = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
            if (raw > 0) raw else {
                val f = Settings.System.getFloat(contentResolver, "screen_brightness_float", -1f)
                if (f > 0f) kotlin.math.round(f * 255f).toInt() else -1
            }
        } catch (_: Exception) { -1 }
    }

    private fun startBaseBrightnessSync() {
        try {
            applyBrightness()
            if (baseBrightnessObserver == null) {
                val obs = object : ContentObserver(mainHandler) {
                    override fun onChange(selfChange: Boolean) {
                        val raw = readSystemBrightness()
                        if (BrightnessSyncPolicy.changed(lastSystemBrightnessRaw, raw)) applyBrightness()
                    }
                }
                baseBrightnessObserver = obs
                contentResolver.registerContentObserver(Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), true, obs)
                contentResolver.registerContentObserver(Settings.System.getUriFor("screen_brightness_float"), true, obs)
            }
        } catch (_: Exception) {}
    }

    private fun stopBaseBrightnessSync() {
        try { baseBrightnessObserver?.let { contentResolver.unregisterContentObserver(it) } } catch (_: Exception) {}
        baseBrightnessObserver = null
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * v1.8 #16: 화면 밝기 — Balni 내비(rokid-maps)와 동일하게 안경 시스템 기본 밝기(`Settings.System.SCREEN_BRIGHTNESS`)를
     * 따른다. 시스템 값을 못 읽을 때만 EcoModePolicy 폴백(저전력 > 배터리 절약 > 야간)을 쓴다.
     * 그 위에 이 앱의 프리셋(절전 0.02 · 저전력 0.2 · 야외 1.0 · 배터리 절약 0.5 상한)을 얹는다 — MicroLED 잔광 최소화.
     */
    private fun applyBrightness() {
        try {
            val eco = hudView.state.ecoModeForHud()
            val outdoorNow = hudView.state.outdoorModeForHud()
            // v1.5-BRIGHT-OUTDOOR-01: 야외 프리셋 폴백 — 시스템 밝기를 못 읽을 때만
            // v1.8.5 H1: 수면(잠듦)은 폴백 밝기도 더 낮추지 않는다(0.02 암흑 밝기 제거) — `sleeping = false` 로 계산
            // v1.8.6 ⑥ D2 `GLASSES-GREEN-RECT-REMAINING-3-AB-01`: 폴백 밝기를 Balni 내비 HudBrightnessPolicy 곡선과 맞춘다 —
            //  일출 후 주간 1.0 · 일출 전/일몰 후 야간 0.40 (v1.8.5 까지 EcoModePolicy 폴백 0.5)
            val calNow = java.util.Calendar.getInstance()
            val minuteOfDay = calNow.get(java.util.Calendar.HOUR_OF_DAY) * 60 + calNow.get(java.util.Calendar.MINUTE)
            val naviFallback = GlassesBrightnessCurveV186.fallbackBrightness(minuteOfDay, calNow.get(java.util.Calendar.DAY_OF_YEAR))
            val fallback = when {
                outdoorNow && !lowBatteryActive -> EcoModePolicy.BRIGHTNESS_OUTDOOR
                lowBatteryActive -> EcoModePolicy.BRIGHTNESS_LOW_BATTERY
                else -> naviFallback
            }
            val sysRaw = readSystemBrightness()
            val target = BrightnessSyncPolicy.target(
                systemRaw = sysRaw,
                fallback = fallback,
                ecoOn = eco,
                sleeping = sleeping,
                lowBattery = lowBatteryActive,
                outdoor = outdoorNow && !sleeping && !lowBatteryActive
            )
            if (target < 0f) {
                window.attributes = window.attributes.apply {
                    screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
                return
            }
            lastSystemBrightnessRaw = sysRaw
            lastTargetBrightness = target
            val lp = window.attributes
            if (BrightnessSyncPolicy.needsApply(lp.screenBrightness, target)) {
                lp.screenBrightness = target
                window.attributes = lp
            }
            updateDiagLine()
        } catch (_: Exception) {}
    }

    /** v1.8.7 ④ `GLASSES-GREEN-RECT-DEEP-DIFF-01`: 진단 모드가 `info` 일 때 실제 창·뷰 런타임 값 한 줄을 HudView 에 넘긴다 */
    private fun updateDiagLine() {
        try {
            if (!HudDiagV187.showInfo(hudView.state.diagModeForHud())) {
                if (hudView.diagLine.isNotEmpty()) hudView.diagLine = ""
                return
            }
            val lp = window.attributes
            hudView.diagLine = HudDiagV187.formatLine(
                screenBrightness = lp.screenBrightness,
                targetBrightness = lastTargetBrightness,
                windowFlags = lp.flags,
                viewLayerType = hudView.layerType,
                decorFormat = lp.format,
                hardwareAccelerated = hudView.isHardwareAccelerated,
                litRatioPct = -1,
                screenWidth = hudView.width,
                screenHeight = hudView.height
            )
            hudView.invalidate()
        } catch (_: Exception) {}
    }

    /** 활동(새 자막·답장·안내·탭)이 있으면 슬립에서 바로 깨우고 9초 뒤 슬립을 예약한다 */
    private fun touchHudActivity() {
        lastHudActivityAt = SystemClock.elapsedRealtime()
        if (sleeping) {
            sleeping = false
            // v1.8.4 `GLASSES-PERIODIC-REDRAW-01`: 깨면 주기 갱신 재개
            hudView.periodicRedrawAllowed = true
            applyBrightness()
        }
        scheduleSleep()
    }

    private fun scheduleSleep() {
        handler.removeCallbacks(sleepRunnable)
        if (sleeping) return
        // v1.5: 야외 프리셋은 슬립 30초, 기본 eco 는 9초
        if (hudView.state.outdoorModeForHud()) {
            handler.postDelayed(sleepRunnable, EcoModePolicy.SLEEP_AFTER_OUTDOOR_MS)
        } else if (hudView.state.ecoModeForHud()) {
            handler.postDelayed(sleepRunnable, EcoModePolicy.SLEEP_AFTER_MS)
        }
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
                    batteryAtElapsed = SystemClock.elapsedRealtime()
                    hudView.state = hudView.state.withBattery(pct)
                    sendBatteryThrottled(pct)
                    // v1.1: 저전력(≤15%) 경고 + 자동 절전(낮은 밝기) — v1.4 #22: 밝기 우선순위 통일
                    if (pct <= 15) {
                        if (!lowBatteryWarned) {
                            lowBatteryWarned = true
                            hudView.state = hudView.state.withNotice("⚠ 배터리 ${pct}% — 충전이 필요합니다")
                        }
                        lowBatteryActive = true
                    } else {
                        lowBatteryWarned = false
                        lowBatteryActive = false
                    }
                    applyBrightness()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v1.8.5 `GLASSES-GREEN-NOISE-NEXT-CHECK-01` (D4): 창 표면 포맷을 불투명(OPAQUE)으로 강제하던 호출을 제거 —
        //  Balni 내비에는 없던 호출이었다. v1.8.2·v1.8.4 에서 잔광 변화가 없었고, 내비와 1:1 로 맞춘다.
        // v1.8 #16: Balni 내비와 1:1 동일 — 창·데코 뷰 배경을 따로 칠하지 않는다(테마 windowBackground #000000 + HudView bgPaint drawRect).
        setContentView(R.layout.activity_hud)
        goFullscreen()
        // v1.8.2: Balni 내비(HudWakeController.applyWakeFlags)와 동일 — 잠금 화면 위 표시·화면 켜기 플래그
        //  (내비처럼 안경이 잠겨 있을 때 키가드 뒤 합성 상태로 보이지 않게 한다)
        applyWakeFlags()
        hudView = findViewById(R.id.hudView)
        // v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01: 대기 화면 구석에 실제 설치 버전을 작게 표시 — 구버전 설치 여부를 눈으로 확인
        hudView.state = hudView.state.copy(
            appVersionLabel = SubtitleWaitingPolicy.versionLabel(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        )

        hudView.onSingleTap = { tapX, tapY ->
            // v1.4 #22: 잠들어 있었으면 1탭으로 즉시 깨운다
            if (sleeping) touchHudActivity()
            val state = hudView.state
            if (state.touchLocked) {
                // 터치 잠금 — 젖은 손·빗물 오작동 방지 (길게 두 번으로만 해제)
                hudView.state = state.withNotice("🔒 터치 잠금 — 길게 두 번으로 해제")
            } else {
                val replyCount = state.replyOptions().size
                val speakerIdx = hudView.hitTestSpeaker(tapX, tapY)
                val sub = state.subtitle
                if (speakerIdx >= 0 && replyCount > 0 && state.replyPicked() < 0) {
                    // v1.6-REPLY-SPEAKER-TTS-01: 답장 항목 스피커 버튼 = 그 답변 현지어 TTS + 상대 차례 자동 전환
                    btClient.sendTap(TapMessage.KIND_SPEAK, speakerIdx)
                } else if (sub != null && sub.pages > 1 && sub.page < sub.pages) {
                    // 여러 페이지면 다음 페이지 우선
                    btClient.sendTap(TapMessage.KIND_NEXT)
                } else if (state.status?.locked == true) {
                    // 읽기 잠금·TTS 잠금 — 1탭 = 재개(잠금 해제)
                    btClient.sendTap(TapMessage.KIND_RESUME)
                } else if (replyCount > 0 && state.replyPicked() < 0) {
                    // v1.6-GLASSES-TAP-SPEAKER-SWAP-01: 답장 대기(10→0 카운트) 중 안경테 원터치 = 나 ↔ 상대 화자 즉시 전환
                    //  (v1.3 의 1탭 선택 순환 KIND_PICK 은 음성 선택·폰 버튼이 대신한다)
                    btClient.sendTap(TapMessage.KIND_TOGGLE)
                } else {
                    // v1.3 #4: 일반 번역 중 안경테 1탭 = 나 ↔ 상대 즉시 수동 전환
                    btClient.sendTap(TapMessage.KIND_TOGGLE)
                }
            }
        }
        hudView.onLongPress = {
            if (sleeping) touchHudActivity()
            val now = SystemClock.elapsedRealtime()
            if (now - lastLongPressAt in 0..1_500L) {
                // 길게 두 번 — 터치 잠금 ON/OFF
                lastLongPressAt = 0L
                val locked = !hudView.state.touchLocked
                hudView.state = hudView.state.withTouchLocked(locked)
                if (locked) hudView.state = hudView.state.withNotice("🔒 터치 잠금 켜짐 — 길게 두 번으로 해제")
            } else {
                lastLongPressAt = now
                if (!hudView.state.touchLocked) {
                    if (hudView.state.replyOptions().isNotEmpty() && hudView.state.replyPicked() < 0) {
                        // v1.3 #4: 답장 표시 중 길게 누르기 = 내 턴(직접 말하기)으로 즉시 전환
                        btClient.sendTap(TapMessage.KIND_ME)
                    } else {
                        btClient.sendLongPress()
                    }
                }
            }
        }
        hudView.onDoubleTap = { requestExit() }

        btClient = BluetoothClient(
            context = this,
            onSubtitle = { message -> runOnUiThread { showSubtitle(message) } },
            onStatus = { status -> runOnUiThread { applyStatus(status) } },
            onConnection = { connected ->
                runOnUiThread {
                    hudView.state = hudView.state.copy(btConnected = connected)
                    if (!connected) {
                        micRecorder.stop()
                    } else {
                        val pct = hudView.state.batteryPercent
                        if (pct in 0..100) sendBatteryThrottled(pct, force = true)
                    }
                }
            },
            onClear = {
                runOnUiThread {
                    // v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01: 세션 중 방금 받은 자막을 조기 clear 로 지우지 않는다(레이스 가드)
                    val st = hudView.state
                    if (SubtitleWaitingPolicy.shouldIgnoreClear(st.sessionActiveForHud(), st.subtitleShownAtElapsed, SystemClock.elapsedRealtime())) {
                        return@runOnUiThread
                    }
                    handler.removeCallbacks(clearSubtitleRunnable)
                    hudView.state = hudView.state.cleared()
                    lastHudActivityAt = SystemClock.elapsedRealtime()
                    scheduleSleep()
                }
            },
            onReply = { message ->
                runOnUiThread {
                    // v1.8 S2-T06: clear_reply(message==null)는 자막 자동 소멸 타이머를 취소하지 않는다
                    if (message != null) handler.removeCallbacks(clearSubtitleRunnable)
                    hudView.state = hudView.state.withReply(message).withReplySelected(message?.selected?.coerceAtLeast(0) ?: 0)
                    touchHudActivity()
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
        requestPermissions()
        // v1.8.6 ⑥ D10 `GLASSES-GREEN-RECT-REMAINING-3-AB-01`: Balni 내비와 동일하게 부가 초기화(배터리 읽기·주기 점검·
        //  밝기 동기화·Bluetooth 시작)를 첫 프레임(대기 화면)이 그려진 뒤 `window.decorView.post { ... }` 로 미룬다 —
        //  onCreate 동기 실행이 첫 프레임 패널 초기화에 끼어들지 않게(내비 runDeferredInit 과 같은 순서).
        try {
            window.decorView.post { runDeferredInit() }
            hudView.postInvalidate()
        } catch (_: Exception) {
            runDeferredInit()
        }
    }

    /** v1.8.6 ⑥ D10: 첫 프레임 이후 부가 초기화 — 항목마다 예외를 격리한다(내비 runDeferredInit 과 동일). */
    private fun runDeferredInit() {
        try { sendStickyBattery() } catch (_: Exception) {}
        try { handler.postDelayed(batteryStaleCheck, 30_000L) } catch (_: Exception) {}
        // v1.8 #16: 안경 시스템 기본 밝기 실시간 연동 시작(내비와 동일)
        try { startBaseBrightnessSync() } catch (_: Exception) {}
        try { btClient.start() } catch (_: Exception) {}
    }

    /** v1.2: 안경 배터리 % 를 폰 상태줄에도 보이게 보고한다 */
    private fun sendBatteryThrottled(pct: Int, force: Boolean = false) {
        if (pct !in 0..100) return
        if (!force && pct == lastSentBattery) return
        lastSentBattery = pct
        try {
            if (btClient.isConnected()) btClient.sendBattery(pct)
        } catch (_: Exception) {}
    }

    private fun sendStickyBattery() {
        try {
            val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra("level", -1) ?: -1
            val scale = intent?.getIntExtra("scale", 100) ?: 100
            if (level >= 0 && scale > 0) {
                val pct = (level * 100 / scale).coerceIn(0, 100)
                batteryAtElapsed = SystemClock.elapsedRealtime()
                hudView.state = hudView.state.withBattery(pct)
            }
        } catch (_: Exception) {
        }
    }

    private fun showSubtitle(message: SubtitleMessage) {
        handler.removeCallbacks(clearSubtitleRunnable)
        handler.removeCallbacks(clearStatusRunnable)
        // 새 자막이 오면 이전 답장 제안은 지운다 — 새 답장은 바로 뒤 `reply` 메시지로 온다
        // v1.7-REPLY-WAIT-PAGE-KEEP-01: 같은 턴의 다음 페이지(page>1)면 withSubtitle 이 답장 제안을 그대로 유지한다
        hudView.state = hudView.state.withSubtitle(message, SystemClock.elapsedRealtime())
        touchHudActivity()
        val duration = message.durationMs.takeIf { it > 0 } ?: 8000L
        handler.postDelayed(clearSubtitleRunnable, duration)
        // 자막 원문은 로그에 남기지 않는다(v1.1) — 모드와 글자 수만
        Log.d(TAG, "자막 표시: [${message.mode}] ${message.main.length}자 (${duration}ms)")
    }

    private fun applyStatus(status: StatusMessage) {
        handler.removeCallbacks(clearStatusRunnable)
        hudView.state = hudView.state.withStatus(status)
        // v1.7.4: 폰이 세션 종료를 알리면(새 폰 앱의 sa=false) 남은 번역을 바로 지운다
        if (!status.sessionActive && hudView.state.subtitle != null) {
            hudView.state = hudView.state.cleared()
        }
        // v1.4 #22: 배터리 절약 모드가 켜지거나 꺼지면 밝기를 바로 맞춘다
        applyBrightness()
        // v1.8.7 ④: 진단 모드(진단 줄/검정 비트맵/밝은 패턴) 변경을 즉시 반영
        updateDiagLine()
        hudView.invalidate()
        // v1.4 #22: 20분 휴식 배지 — 2.5초만 보여 주고 스스로 사라진다
        if (status.rest) {
            hudView.state = hudView.state.withNotice(EcoModePolicy.REST_BADGE_LINE)
            handler.postDelayed(clearStatusRunnable, EcoModePolicy.REST_BADGE_MS)
            return
        }
        if (status.text.isNotBlank() || status.eco || status.outdoor || status.quiet) {
            touchHudActivity()
        }
        if (status.text.isNotBlank()) {
            handler.postDelayed(clearStatusRunnable, STATUS_SHOW_MS)
        } else {
            scheduleSleep()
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
            // v1.1: 알 수 없는 출처 설치 권한 확인 — 없으면 설정 화면으로 안내
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                hudView.state = hudView.state.withNotice("안경 앱 설치를 허용해 주세요 — 설정에서 이 앱의 설치 허용을 켜고 다시 받으세요")
                val settings = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .setData(android.net.Uri.parse("package:$packageName"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                launchingExternal = true
                startActivity(settings)
                return
            }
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
            requestExit()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** 두 번 탭·ENTER 한 번 더 = 종료 (젖은 손 오작동 방지, 2.4초 안에 두 번) */
    private fun requestExit() {
        val now = SystemClock.elapsedRealtime()
        if (now - exitConfirmAt <= 2_400L) {
            exitConfirmAt = 0L
            shutdown()
            return
        }
        exitConfirmAt = now
        hudView.state = hudView.state.withNotice("종료하려면 두 번 탭 한 번 더")
        handler.removeCallbacks(exitConfirmReset)
        handler.postDelayed(exitConfirmReset, 2_500L)
    }

    override fun onStart() {
        super.onStart()
        // v1.8.4 `GLASSES-PERIODIC-REDRAW-01`: 화면이 보일 때만 주기 갱신(잠들었으면 쉼)
        hudView.periodicRedrawAllowed = !sleeping
        exitRunnable?.let { handler.removeCallbacks(it) }
        exitRunnable = null
        launchingExternal = false
    }

    /** v1.8.7 ④: 돌아올 때 실제 창 상태로 진단 줄을 다시 채운다 */
    override fun onResume() {
        super.onResume()
        updateDiagLine()
    }

    override fun onStop() {
        super.onStop()
        // v1.8.4 `GLASSES-PERIODIC-REDRAW-01`: 화면이 가려지면 주기 갱신 중지
        hudView.periodicRedrawAllowed = false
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
        // v1.8.4 `GLASSES-PERIODIC-REDRAW-01`: 주기 갱신 콜백을 깔끔하게 제거
        try { hudView.periodicRedrawAllowed = false } catch (_: Exception) {}
        try { stopBaseBrightnessSync() } catch (_: Exception) {}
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

    /**
     * v1.8.2: `Balni 내비`(rokid-maps) HudWakeController.applyWakeFlags 와 동일 —
     * API 27+ `setShowWhenLocked(true)` · `setTurnScreenOn(true)` + 구형 폴백 플래그. 실패해도 앱은 계속.
     */
    @Suppress("DEPRECATION")
    private fun applyWakeFlags() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
            }
        } catch (_: Exception) {}
        try {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        } catch (_: Exception) {}
    }
}
