package com.balni.translator.phone

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.widget.Toast
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.balni.translator.shared.emergency.EmergencyCardPolicy
import com.balni.translator.shared.emergency.MedicalCard
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.hud.BatteryDisplayPolicy
import com.balni.translator.shared.hud.QuietModePolicy
import com.balni.translator.shared.lang.LangRegistry
import com.balni.translator.shared.offline.OfflinePhrasePack
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.engine.TranslationResult
import com.balni.translator.shared.text.PartnerNotice
import com.balni.translator.shared.turn.CallTranslationPolicy
import com.balni.translator.shared.usage.UsageMeter
import java.util.Locale

/**
 * Balni 양방향 통역 — **심플 메인 화면** + 우측 상단 ⚙️ 드롭다운.
 *
 * 메인에 두는 것: 헤더(제목·연결/턴 상태·⚙️) · 언어 쌍(한↔영/일/중) · 시작/종료 · 나/상대 턴 버튼 ·
 *   핵심 결과(원문·한국어 번역·한글 발음·키 스트립) · 직접 입력 · 무료 한도/비용 배지 · 상대에게 보여주기 카드.
 * ⚙️ 안으로: 통역 설정(마이크 경로·글자 크기·TTS·자동 감지·모델·안경 연결·자동 펌업·크래시 기록) ·
 *   API 입력 · 펌업(비밀번호 게이트) · 후원.
 *
 * · `OnBackPressedCallback`(Android API 36) — 설정 화면에서 뒤로 가면 종료가 아니라 ⚙️ 드롭다운으로 돌아온다.
 * · 첫 실행 3고지 다이얼로그(해외 전송 · 무료 키 학습 가능성 · 상대방 녹음/번역 사전 안내).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    /** v1.7.2-MIC-LEVEL-METER-AND-SOURCE-P0-01: 실시간 마이크 입력 음량(RMS) 막대 + 문턱·수집 상태 */
    private lateinit var tvMicMeter: TextView
    /** v1.7-PHONE-BATTERY-DISPLAY-01: 폰 배터리 · 안경 배터리 상시 표시 한 줄 */
    private lateinit var tvBattery: TextView
    private var phoneBatteryPercent: Int = -1
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            phoneBatteryPercent = BatteryDisplayPolicy.percentFrom(
                intent.getIntExtra("level", -1),
                intent.getIntExtra("scale", 100)
            )
            if (!isFinishing && !isDestroyed) refreshUi()
        }
    }
    private lateinit var btnSettings: ImageButton
    private val langButtons = LinkedHashMap<String, Button>()
    private lateinit var tvAutoDetect: TextView
    private lateinit var btnMain: Button
    private lateinit var btnMe: Button
    private lateinit var btnOther: Button
    private lateinit var tvTurnHint: TextView
    private lateinit var tvBadge: TextView
    private lateinit var tvMainResult: TextView
    private lateinit var tvOriginal: TextView
    private lateinit var tvPron: TextView
    private lateinit var tvStrip: TextView
    private lateinit var tvNotice: TextView
    private lateinit var tvMeaning: TextView
    private lateinit var tvHandles: TextView
    private lateinit var tvReplies: TextView
    private lateinit var btnReply1: Button
    private lateinit var btnReply2: Button
    private lateinit var btnLangMore: Button
    private lateinit var etDirectInput: EditText
    private lateinit var btnSendText: Button
    private lateinit var tvUsage: TextView
    private lateinit var tvUsageWarn: TextView
    private lateinit var btnPartnerCard: Button
    private lateinit var btnRetry: Button
    private lateinit var btnOpenSettings: Button
    private lateinit var btnReplay: Button
    private lateinit var btnSaveFav: Button
    private lateinit var scrollView: ScrollView
    private lateinit var cardSummary: LinearLayout
    private lateinit var tvSummary: TextView
    private lateinit var btnSummaryAgain: Button
    private lateinit var btnSummaryClear: Button
    private lateinit var tvFavTitle: TextView
    private lateinit var favRow: LinearLayout
    private var lastFavSig: String = ""

    // v1.4: 복구 문장 · 되묻기 · 최근 요점 · 상대 안내 카드 · 대화 기록
    private lateinit var btnRescue: Button
    private lateinit var rescueBox: LinearLayout
    private val rescueButtons = ArrayList<Button>()
    private lateinit var tvFollowTitle: TextView
    private lateinit var btnFollow1: Button
    private lateinit var btnFollow2: Button
    private lateinit var btnGist: Button
    private lateinit var cardGist: LinearLayout
    private lateinit var tvGist: TextView
    private lateinit var btnHistory: Button
    private lateinit var partnerNoticeCard: LinearLayout
    private lateinit var tvPartnerNotice: TextView
    private lateinit var btnPartnerNoticeShow: Button
    private lateinit var btnPartnerNoticeDismiss: Button

    // v1.5: 조용한 곳 · 야외 · 전화 통역 · 응급 카드 · 오프라인 필수 문장 팩 · 상태줄
    private lateinit var btnQuietMode: Button
    private lateinit var btnOutdoorMode: Button
    private lateinit var btnCallMode: Button
    private lateinit var btnEmergency: Button
    private lateinit var btnOfflinePack: Button
    private lateinit var tvV15Note: TextView

    // v1.6: 통역 / 음성제보 탭 · 음성제보 패널 · 답장 스피커 버튼
    private lateinit var btnTabTranslate: Button
    private lateinit var btnTabFeedback: Button
    private lateinit var contentTranslate: LinearLayout
    private lateinit var contentFeedback: LinearLayout
    private lateinit var tvFeedbackStatus: TextView
    private lateinit var tvFeedbackText: TextView
    private lateinit var btnFeedbackMic: Button
    private lateinit var btnFeedbackSave: Button
    private lateinit var btnFeedbackCancel: Button
    private lateinit var tvFeedbackCount: TextView
    private lateinit var btnReply1Speak: Button
    private lateinit var btnReply2Speak: Button
    private lateinit var btnReplyCustomSpeak: Button
    private var tabFeedbackSelected = false

    private var popup: PopupWindow? = null
    private var partnerDialog: AlertDialog? = null
    private var partnerRotated = false
    private lateinit var root: LinearLayout

    // v1.1 런타임 권한 요청 — RECORD_AUDIO / BLUETOOTH_CONNECT / POST_NOTIFICATIONS
    private var pendingPermissionAction: (() -> Unit)? = null
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val micOk = results[Manifest.permission.RECORD_AUDIO] != false &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val action = pendingPermissionAction
        pendingPermissionAction = null
        if (micOk) {
            // v1.2 P0-05: 권한 허용 후 안경 연결(SPP 서버)이 안 떠 있으면 반드시 다시 기동한다
            TranslatorRuntime.ensureLinkRunning()
            action?.invoke()
        } else {
            TranslatorRuntime.abortSessionForPermission("마이크 권한이 필요합니다 — 설정 → 앱 → 권한에서 마이크를 허용해 주세요")
        }
        refreshUi()
    }

    private fun missingRuntimePermissions(): Array<String> {
        val needed = ArrayList<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return needed.toTypedArray()
    }

    /** 마이크 권한을 확인한 뒤에 [onGranted] 실행 — 거부되면 세션 상태를 동기화한다 */
    private fun ensureRuntimePermissions(onGranted: () -> Unit) {
        val missing = missingRuntimePermissions()
        if (missing.isEmpty()) {
            onGranted()
            return
        }
        pendingPermissionAction = onGranted
        permissionLauncher.launch(missing)
    }

    /** 첫 화면에서 권한을 미리 요청 — 거부해도 크래시 없이 안내만 */
    private fun requestStartupPermissions() {
        val missing = missingRuntimePermissions()
        if (missing.isNotEmpty() && pendingPermissionAction == null) {
            pendingPermissionAction = null
            permissionLauncher.launch(missing)
        }
    }

    private val settingsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            // 하위 설정 화면에서 뒤로가기 → ⚙️ 드롭다운 복귀
            root.post { showSettingsPopup() }
        }
    }

    private val runtimeListener: () -> Unit = {
        if (!isFinishing && !isDestroyed) refreshUi()
    }

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            when {
                popup?.isShowing == true -> popup?.dismiss()
                partnerDialog?.isShowing == true -> { partnerDialog?.dismiss(); partnerDialog = null }
                else -> {
                    if (TranslatorRuntime.sessionActive) {
                        // 통역 중이면 뒤로가기는 화면만 내리고 세션은 전경 서비스에서 계속
                        moveTaskToBack(true)
                    } else {
                        finish()
                    }
                }
            }
        }
    }

    private var wasSecure = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TranslatorRuntime.init(this)
        // v1.8.6 ⑦ `CRASH-FREEZE-GUARD-AND-LOG-01`: 직전 크래시 기록이 새로 있으면 메인 상단에 안내한다(설정 하단 '자가 크래시 기록')
        try {
            val crashNotice = CrashRecorder.restartNotice(this, TranslatorRuntime.prefs.lastCrashNoticeCount)
            if (crashNotice.isNotBlank()) {
                TranslatorRuntime.notice = crashNotice
                TranslatorRuntime.prefs.lastCrashNoticeCount = CrashRecorder.entryCount(this)
            }
        } catch (_: Exception) {
        }
        if (TranslatorRuntime.prefs.secureFlag) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            wasSecure = true
        }
        setContentView(buildRoot())
        onBackPressedDispatcher.addCallback(this, backCallback)
        applyEdgeInsets()
        refreshUi()
        // v1.5-SHARE-IN-01: 다른 앱(위챗·알리페이·메신저)에서 공유한 글을 바로 번역 입력으로 받는다
        handleSharedTextIntent(intent)
        if (!TranslatorRuntime.prefs.onboardingAccepted) showOnboardingDialog()
        // v1.2 P0-05: 첫 설치에는 권한 허용 뒤에 SPP 서버를 기동한다(권한 없이 먼저 띄우면 SecurityException 으로 영구 실패)
        if (TranslatorRuntime.prefs.glassesLinkOn && missingRuntimePermissions().isEmpty()) TranslatorRuntime.startLink()
        root.post { requestStartupPermissions() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSharedTextIntent(intent)
    }

    /** v1.5-SHARE-IN-01: ACTION_SEND(`text/plain`) 공유 글 → 직접 입력 칸 + 바로 번역 */
    private fun handleSharedTextIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        if (intent.type?.startsWith("text/") != true) return
        val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        if (shared.isBlank()) return
        val text = shared.take(2000)
        if (::etDirectInput.isInitialized) {
            etDirectInput.setText(text)
            etDirectInput.setSelection(etDirectInput.text?.length ?: 0)
        }
        TranslatorRuntime.notice = "공유한 글을 받았어요 — 바로 번역합니다"
        ensureRuntimePermissions {
            TranslatorRuntime.submitText(text)
            refreshUi()
        }
    }

    override fun onResume() {
        super.onResume()
        TranslatorRuntime.addListener(runtimeListener)
        // v1.7: 폰 배터리(%) 수신 — ACTION_BATTERY_CHANGED 스티키 브로드캐스트로 바로 채운다
        try {
            val sticky = registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            sticky?.let { batteryReceiver.onReceive(this, it) }
        } catch (_: Exception) {}
        applySecureFlag()
        // v1.2 P2-13: 링크 서비스가 시스템에 의해 종료됐으면 돌아올 때 다시 기동
        if (TranslatorRuntime.prefs.glassesLinkOn) TranslatorRuntime.ensureLinkRunning()
        refreshUi()
    }

    private fun applySecureFlag() {
        val want = TranslatorRuntime.prefs.secureFlag
        if (want && !wasSecure) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            wasSecure = true
        } else if (!want && wasSecure) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            wasSecure = false
        }
    }

    override fun onPause() {
        TranslatorRuntime.removeListener(runtimeListener)
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
        popup?.dismiss()
        super.onPause()
    }

    override fun onDestroy() {
        partnerDialog?.dismiss()
        // v1.6-FEEDBACK-EXIT-UPLOAD-01: 앱을 완전히 닫을 때 저장된 음성제보를 비공개 GitHub 으로 자동 업로드 예약
        if (isFinishing) {
            try { TranslatorFeedbackScheduler.enqueueIfPending(applicationContext) } catch (_: Exception) {}
        }
        super.onDestroy()
    }

    // ── 화면 만들기 ──────────────────────────────────────────────────

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun col(id: Int): Int = ContextCompat.getColor(this, id)

    private fun textView(text: String, sp: Float, colorId: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sp
            setTextColor(col(colorId))
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun buildRoot(): View {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(col(R.color.bg))
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        // ① 헤더
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tvTitle = textView(UiPolicy.APP_TITLE, 20f, R.color.text, bold = true)
        header.addView(tvTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // v1.7-PHONE-BATTERY-DISPLAY-01: 헤더에 폰·안경 배터리(%) 상시 표시 — 안경 미연결/미수신이면 `안경 --%`
        tvBattery = textView("", 12f, R.color.dim, bold = true).apply {
            id = R.id.tvBattery
            setPadding(dp(6), 0, dp(8), 0)
            gravity = Gravity.END
        }
        header.addView(tvBattery, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        btnSettings = ImageButton(this).apply {
            id = R.id.btnSettings
            setImageResource(R.drawable.ic_settings)
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_icon_button)
            contentDescription = "설정"
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { showSettingsPopup() }
        }
        header.addView(btnSettings, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(header)

        tvStatus = textView("", 14f, R.color.dim).apply {
            id = R.id.tvStatus
            setPadding(0, dp(4), 0, dp(8))
        }
        root.addView(tvStatus)
        // v1.7.2: 실시간 마이크 음량 막대 + 현재 문턱 + 수집 상태(듣는 중 / 소리 감지됨 / 일시정지)
        tvMicMeter = textView("", 12.5f, R.color.dim, bold = true).apply {
            id = R.id.tvMicMeter
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(tvMicMeter)

        // v1.8.3 `LIVE-CLOSE-REASON-VISIBLE-01`: 안내·오류·종료 사유를 스크롤 없이 즉시 보도록 메인 화면 상단 고정
        //  (v1.8.2 까지 결과 카드 맨 아래 tvNotice — 대화 카드에 묻혀 스크롤해야만 보였다)
        tvNotice = textView("", 14f, R.color.warn_text, bold = true).apply {
            id = R.id.tvNotice
            setPadding(0, 0, 0, dp(8))
            visibility = View.GONE
        }
        root.addView(tvNotice)

        // v1.6-VOICE-FEEDBACK-TAB-01: [🎤 통역] [🎙 음성제보] 탭
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6))
        }
        btnTabTranslate = chipButton("🎤 통역").apply {
            id = R.id.btnTabTranslate
            setOnClickListener { switchTab(false) }
        }
        btnTabFeedback = chipButton("🎙 음성제보").apply {
            id = R.id.btnTabFeedback
            setOnClickListener { switchTab(true) }
        }
        tabRow.addView(btnTabTranslate, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        tabRow.addView(btnTabFeedback, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        root.addView(tabRow)

        // ② 내용 스크롤
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scrollView = scroll
        val scrollContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(16))
        }
        contentTranslate = content
        scrollContent.addView(content)
        scroll.addView(scrollContent)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ③ 언어 쌍 — v1.2 #1: 자주 쓰는 한↔영/일/중 + 🌐 더 4개만 1행 유지
        content.addView(sectionLabel("언어 쌍"))
        val langRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for ((i, code) in UiPolicy.QUICK_LANGS.withIndex()) {
            val b = chipButton(UiPolicy.langChipText(code))
            b.id = when (code) {
                "en" -> R.id.btnLangEn
                "ja" -> R.id.btnLangJa
                else -> R.id.btnLangZh
            }
            b.setOnClickListener {
                TranslatorRuntime.prefs.targetLang = code
                TranslatorRuntime.onTargetLangChanged()
                refreshUi()
            }
            langRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = if (i == 0) 0 else dp(6)
            })
            langButtons[code] = b
        }
        btnLangMore = chipButton("🌐 더")
        btnLangMore.id = R.id.btnLangMore
        btnLangMore.setOnClickListener { showLanguageDialog() }
        langRow.addView(btnLangMore, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(6)
        })
        content.addView(langRow)
        tvAutoDetect = textView("", 13f, R.color.dim).apply {
            id = R.id.tvAutoDetect
            setPadding(0, dp(6), 0, 0)
        }
        content.addView(tvAutoDetect)

        // v1.4 #20: 통역 중 상대 안내 카드 — 통역 시작 때 상대 언어로 1회 (기본 ON)
        partnerNoticeCard = LinearLayout(this).apply {
            id = R.id.partnerNoticeCard
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            visibility = View.GONE
        }
        tvPartnerNotice = textView("", 15f, R.color.text, bold = true).apply {
            id = R.id.tvPartnerNotice
            setLineSpacing(0f, 1.2f)
        }
        partnerNoticeCard.addView(tvPartnerNotice)
        partnerNoticeCard.addView(textView("통역 전에 상대에게 이 화면을 보여 주세요.", 12.5f, R.color.dim).apply {
            setPadding(0, dp(4), 0, 0)
        })
        val pnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, 0) }
        btnPartnerNoticeShow = Button(this).apply {
            id = R.id.btnPartnerNoticeShow
            text = "👀 " + PartnerNotice.SHOW_BUTTON
            isAllCaps = false
            stateListAnimator = null
            textSize = 14f
            minHeight = dp(48)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.primary))
            }
            setTextColor(col(R.color.on_primary))
            setOnClickListener { showPartnerNoticeDialog() }
        }
        btnPartnerNoticeDismiss = Button(this).apply {
            id = R.id.btnPartnerNoticeDismiss
            text = "확인 — 다시 보지 않기"
            isAllCaps = false
            stateListAnimator = null
            textSize = 13.5f
            minHeight = dp(48)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            setOnClickListener { TranslatorRuntime.dismissPartnerNotice(); refreshUi() }
        }
        pnRow.addView(btnPartnerNoticeShow, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f).apply { marginEnd = dp(6) })
        pnRow.addView(btnPartnerNoticeDismiss, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        partnerNoticeCard.addView(pnRow)
        content.addView(partnerNoticeCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        // ④ 시작/종료
        btnMain = Button(this).apply {
            id = R.id.btnMain
            isAllCaps = false
            stateListAnimator = null
            textSize = 18f
            setTextColor(col(R.color.on_primary))
            minHeight = dp(56)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(col(R.color.primary))
            }
            setOnClickListener {
                if (TranslatorRuntime.sessionActive) {
                    TranslatorRuntime.stopSession()
                    refreshUi()
                } else {
                    ensureRuntimePermissions { TranslatorRuntime.startSession(); refreshUi() }
                }
            }
        }
        content.addView(btnMain, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(14)
        })

        // ⑤ 나/상대 턴 버튼
        val turnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnMe = turnButton()
        btnMe.id = R.id.btnMe
        btnMe.setOnClickListener { ensureRuntimePermissions { TranslatorRuntime.chooseMe(); refreshUi() } }
        btnMe.setOnLongClickListener { ensureRuntimePermissions { TranslatorRuntime.chooseOther(); refreshUi() }; true }
        btnOther = turnButton()
        btnOther.id = R.id.btnOther
        btnOther.setOnClickListener { ensureRuntimePermissions { TranslatorRuntime.chooseOther(); refreshUi() } }
        btnOther.setOnLongClickListener { ensureRuntimePermissions { TranslatorRuntime.chooseOther(); refreshUi() }; true }
        turnRow.addView(btnMe, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginEnd = dp(4) })
        turnRow.addView(btnOther, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginStart = dp(4) })
        content.addView(turnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        tvTurnHint = textView(UiPolicy.TURN_HINT, 13f, R.color.dim).apply {
            id = R.id.tvTurnHint
            setPadding(0, dp(6), 0, 0)
        }
        content.addView(tvTurnHint)

        // ⑥ 핵심 결과 카드
        val card = LinearLayout(this).apply {
            id = R.id.cardResult
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(col(R.color.surface))
                setStroke(dp(1), col(R.color.divider))
            }
        }
        tvBadge = textView("", 13.5f, R.color.primary, bold = true).apply {
            id = R.id.tvBadge
        }
        card.addView(tvBadge)
        tvMainResult = textView("", 24f, R.color.text, bold = true).apply {
            id = R.id.tvMainResult
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(0f, 1.15f)
        }
        card.addView(tvMainResult)
        tvOriginal = textView("", 16f, R.color.dim).apply {
            id = R.id.tvOriginal
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(0f, 1.2f)
        }
        card.addView(tvOriginal)
        tvMeaning = textView("", 14f, R.color.warn_text).apply {
            id = R.id.tvMeaning
            setPadding(0, dp(4), 0, 0)
            visibility = View.GONE
        }
        card.addView(tvMeaning)
        tvHandles = textView("", 13.5f, R.color.primary).apply {
            id = R.id.tvHandles
            setPadding(0, dp(4), 0, 0)
            visibility = View.GONE
            setOnClickListener {
                val h = tvHandles.text?.toString()?.substringAfter("📋 ")?.substringBefore(" ")?.trim().orEmpty()
                if (h.isNotBlank()) {
                    try {
                        val cm = getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("handle", h))
                        Toast.makeText(this@MainActivity, "$h 복사됨", Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {}
                }
            }
        }
        card.addView(tvHandles)
        tvPron = textView("", 17f, R.color.primary, bold = true).apply {
            id = R.id.tvPron
            setPadding(0, dp(4), 0, 0)
        }
        card.addView(tvPron)
        btnReplay = Button(this).apply {
            id = R.id.btnReplay
            text = "🔊 다시 듣기 (느리게)"
            isAllCaps = false
            stateListAnimator = null
            textSize = 14f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minimumHeight = 0
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            visibility = View.GONE
            setOnClickListener { TranslatorRuntime.replayLastSpeechForced(); refreshUi() }
        }
        card.addView(btnReplay, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
        // v1.3 ⑥: 지금 결과를 자주 쓰는 문장으로 원탭 저장(로컬 · 0원)
        btnSaveFav = Button(this).apply {
            id = R.id.btnSaveFav
            text = "★ 자주 쓰는 문장에 저장"
            isAllCaps = false
            stateListAnimator = null
            textSize = 14f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minimumHeight = 0
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            visibility = View.GONE
            setOnClickListener {
                if (TranslatorRuntime.addFavoriteFromLast()) Toast.makeText(this@MainActivity, "자주 쓰는 문장에 저장했어요", Toast.LENGTH_SHORT).show()
                refreshUi()
            }
        }
        card.addView(btnSaveFav, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
        // v1.4 #14: 못 알아들었을 때 1탭 복구 문장 4종 (추천 답변 대기 중에는 비활성)
        btnRescue = Button(this).apply {
            id = R.id.btnRescue
            text = "⚠ 못 알아들었어요"
            isAllCaps = false
            stateListAnimator = null
            textSize = 14f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minimumHeight = 0
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            visibility = View.GONE
            setOnClickListener {
                if (TranslatorRuntime.rescueVisible) TranslatorRuntime.closeRescue() else TranslatorRuntime.requestRescue()
                refreshUi()
            }
        }
        card.addView(btnRescue, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
        rescueBox = LinearLayout(this).apply {
            id = R.id.rescueBox
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
        }
        for (i in 0 until 4) {
            val b = replyButton().apply {
                id = when (i) {
                    0 -> R.id.btnRescue1
                    1 -> R.id.btnRescue2
                    2 -> R.id.btnRescue3
                    else -> R.id.btnRescue4
                }
                visibility = View.GONE
                setOnClickListener { TranslatorRuntime.sendRescuePhrase(i); refreshUi() }
            }
            rescueButtons.add(b)
            rescueBox.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = if (i == 0) 0 else dp(4)
            })
        }
        card.addView(rescueBox)
        // v1.4 #15: 내가 답한 뒤 되묻기 질문 2개
        tvFollowTitle = textView("💬 되묻기 질문 — 탭 하면 바로 보내 드려요", 13.5f, R.color.primary, bold = true).apply {
            id = R.id.tvFollowTitle
            setPadding(0, dp(8), 0, 0)
            visibility = View.GONE
        }
        card.addView(tvFollowTitle)
        btnFollow1 = replyButton().apply { id = R.id.btnFollow1; setOnClickListener { TranslatorRuntime.sendFollowUp(0); refreshUi() } }
        btnFollow2 = replyButton().apply { id = R.id.btnFollow2; setOnClickListener { TranslatorRuntime.sendFollowUp(1); refreshUi() } }
        card.addView(btnFollow1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        card.addView(btnFollow2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        // v1.4 #16: 최근 요점 1탭 보기 (저장 안 함) · v1.4 #4: 대화 기록 말풍선
        val gistRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, 0) }
        btnGist = Button(this).apply {
            id = R.id.btnGist
            text = "📌 최근 요점 보기"
            isAllCaps = false
            stateListAnimator = null
            textSize = 14f
            minimumHeight = 0
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            setOnClickListener { TranslatorRuntime.generateQuickGist(); refreshUi() }
        }
        btnHistory = Button(this).apply {
            id = R.id.btnHistory
            text = "📜 대화 기록"
            isAllCaps = false
            stateListAnimator = null
            textSize = 14f
            minimumHeight = 0
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            setOnClickListener { showHistoryDialog() }
        }
        gistRow.addView(btnGist, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f).apply { marginEnd = dp(6) })
        gistRow.addView(btnHistory, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        card.addView(gistRow)
        tvStrip = textView("", 16f, R.color.hud_green, bold = true).apply {
            id = R.id.tvStrip
            setPadding(0, dp(8), 0, 0)
        }
        card.addView(tvStrip)
        tvReplies = textView("", 14f, R.color.primary, bold = true).apply {
            id = R.id.tvReplies
            setPadding(0, dp(8), 0, 0)
            visibility = View.GONE
            // v1.3: [직접 말하기] 카드일 때 이 줄을 탭하면 완료 처리(음성·안경 1탭과 같은 동작)
            setOnClickListener {
                val idx = TranslatorRuntime.pendingReplies?.options?.indexOfFirst { it.isCustom } ?: -1
                if (idx >= 0) {
                    TranslatorRuntime.pickReply(idx)
                    refreshUi()
                }
            }
        }
        card.addView(tvReplies)
        btnReply1 = replyButton()
        btnReply1.id = R.id.btnReply1
        btnReply1.setOnClickListener { TranslatorRuntime.pickReply(0); refreshUi() }
        btnReply2 = replyButton()
        btnReply2.id = R.id.btnReply2
        btnReply2.setOnClickListener { TranslatorRuntime.pickReply(1); refreshUi() }
        // v1.6-REPLY-SPEAKER-TTS-01: 답장 항목마다 스피커 버튼 — 누르면 현지어 답변 TTS + 상대 차례 자동 전환
        fun speakerButton(id: Int, index: Int): Button = Button(this).apply {
            this.id = id
            text = "🔊"
            isAllCaps = false
            stateListAnimator = null
            textSize = 18f
            minHeight = dp(48)
            contentDescription = "현지어 답변 듣기"
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            visibility = View.GONE
            setOnClickListener { TranslatorRuntime.speakReplyOption(index); refreshUi() }
        }
        btnReply1Speak = speakerButton(R.id.btnReply1Speak, 0)
        btnReply2Speak = speakerButton(R.id.btnReply2Speak, 1)
        val replyRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        replyRow1.addView(btnReply1, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        replyRow1.addView(btnReply1Speak, LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(4) })
        card.addView(replyRow1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
        val replyRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        replyRow2.addView(btnReply2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        replyRow2.addView(btnReply2Speak, LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(4) })
        card.addView(replyRow2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        // [직접 말하기] 3번째 항목도 1·2항과 같은 스피커 버튼
        btnReplyCustomSpeak = Button(this).apply {
            id = R.id.btnReplyCustomSpeak
            text = "🔊 직접 말한 답변 현지어로 듣기"
            isAllCaps = false
            stateListAnimator = null
            textSize = 14f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            visibility = View.GONE
            setOnClickListener {
                val idx = TranslatorRuntime.pendingReplies?.options?.indexOfFirst { it.isCustom } ?: -1
                if (idx >= 0) { TranslatorRuntime.speakReplyOption(idx); refreshUi() }
            }
        }
        card.addView(btnReplyCustomSpeak, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        // v1.8.3: tvNotice 는 메인 화면 상단(root)으로 이동됨
        // v1.2 P0-11: 오류 원터치 복구 — 다시 말하기 / 권한 설정 열기
        btnRetry = Button(this).apply {
            id = R.id.btnRetry
            text = "🔄 다시 말하기"
            isAllCaps = false
            stateListAnimator = null
            textSize = 14f
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.primary))
            }
            setTextColor(col(R.color.on_primary))
            visibility = View.GONE
            setOnClickListener {
                TranslatorRuntime.clearLastError()
                ensureRuntimePermissions {
                    if (TranslatorRuntime.turnMachine.turn == "me") TranslatorRuntime.chooseMe() else TranslatorRuntime.chooseOther()
                    refreshUi()
                }
            }
        }
        card.addView(btnRetry, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
        btnOpenSettings = Button(this).apply {
            id = R.id.btnOpenSettings
            text = "⚙️ 앱 설정 열기 (권한)"
            isAllCaps = false
            stateListAnimator = null
            textSize = 14f
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            visibility = View.GONE
            setOnClickListener {
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
                } catch (_: Exception) {}
            }
        }
        card.addView(btnOpenSettings, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        // 직접 입력(텍스트 모드 — 오프라인/조용한 곳에서도)
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        etDirectInput = EditText(this).apply {
            id = R.id.etDirectInput
            hint = "직접 입력 (텍스트 통역)"
            textSize = 15f
            setTextColor(col(R.color.text))
            setHintTextColor(col(R.color.dim))
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.input_bg))
                setStroke(dp(1), col(R.color.divider))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        inputRow.addView(etDirectInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // v1.3: 키보드가 올라오면 입력칸이 가려지지 않게 부드럽게 내려 준다
        etDirectInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) root.postDelayed({ try { scrollView.smoothScrollTo(0, card.bottom) } catch (_: Exception) {} }, 220L)
        }
        btnSendText = Button(this).apply {
            id = R.id.btnSendText
            text = "보내기"
            isAllCaps = false
            textSize = 14f
            minHeight = dp(48)
            setTextColor(col(R.color.on_primary))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.primary))
            }
            setOnClickListener {
                val t = etDirectInput.text?.toString().orEmpty().trim()
                if (t.isNotBlank()) {
                    ensureRuntimePermissions {
                        etDirectInput.setText("")
                        TranslatorRuntime.submitText(t)
                        refreshUi()
                    }
                }
            }
        }
        inputRow.addView(btnSendText, LinearLayout.LayoutParams(dp(80), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
        card.addView(inputRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })
        content.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        // v1.4 #16: 최근 요점 카드 (만들었을 때만 보인다 · 저장 안 함)
        cardGist = LinearLayout(this).apply {
            id = R.id.cardGist
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(col(R.color.surface))
                setStroke(dp(1), col(R.color.divider))
            }
            visibility = View.GONE
        }
        cardGist.addView(textView("📌 최근 요점 (저장 안 함)", 15f, R.color.primary, bold = true))
        tvGist = textView("", 14.5f, R.color.text).apply {
            id = R.id.tvGist
            setPadding(0, dp(8), 0, 0)
            setLineSpacing(0f, 1.2f)
        }
        cardGist.addView(tvGist)
        val btnGistClear = Button(this).apply {
            id = R.id.btnGistClear
            text = "지우기"
            isAllCaps = false
            textSize = 13.5f
            minHeight = dp(48)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.divider))
            }
            setTextColor(col(R.color.dim))
            setOnClickListener { TranslatorRuntime.clearQuickGist(); refreshUi() }
        }
        cardGist.addView(btnGistClear, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        content.addView(cardGist, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        // v1.3 ⑦: 세션 대화 요약 카드 (요약을 만들었을 때만 보인다)
        cardSummary = LinearLayout(this).apply {
            id = R.id.cardSummary
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(col(R.color.surface))
                setStroke(dp(1), col(R.color.divider))
            }
            visibility = View.GONE
        }
        cardSummary.addView(textView("📝 세션 요약", 16f, R.color.primary, bold = true))
        tvSummary = textView("", 14.5f, R.color.text).apply {
            id = R.id.tvSummary
            setPadding(0, dp(8), 0, 0)
            setLineSpacing(0f, 1.2f)
        }
        cardSummary.addView(tvSummary)
        val summaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnSummaryAgain = Button(this).apply {
            id = R.id.btnSummaryAgain
            text = "다시 요약"
            isAllCaps = false
            stateListAnimator = null
            textSize = 13.5f
            minHeight = dp(48)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            setOnClickListener { TranslatorRuntime.generateSessionSummary(); refreshUi() }
        }
        btnSummaryClear = Button(this).apply {
            id = R.id.btnSummaryClear
            text = "요약 지우기"
            isAllCaps = false
            stateListAnimator = null
            textSize = 13.5f
            minHeight = dp(48)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.divider))
            }
            setTextColor(col(R.color.dim))
            setOnClickListener { TranslatorRuntime.clearSessionSummary(); refreshUi() }
        }
        summaryRow.addView(btnSummaryAgain, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        summaryRow.addView(btnSummaryClear, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        cardSummary.addView(summaryRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        content.addView(cardSummary, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        // v1.3 ⑥: 자주 쓰는 문장 원탭 칸 (저장한 문장이 있을 때만, 최근 3건)
        tvFavTitle = textView("⭐ 자주 쓰는 문장 — 탭 한 번으로 꺼내 쓰기", 14f, R.color.dim, bold = true).apply {
            id = R.id.tvFavTitle
            setPadding(0, dp(14), 0, dp(6))
            visibility = View.GONE
        }
        content.addView(tvFavTitle)
        favRow = LinearLayout(this).apply {
            id = R.id.favRow
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        content.addView(favRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // v1.5: 원탭 모드 · 응급 카드 · 오프라인 필수 문장 팩
        val v15Row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun v15Button(id: Int, label: String, onClick: () -> Unit): Button = Button(this).apply {
            this.id = id
            text = label
            isAllCaps = false
            stateListAnimator = null
            textSize = 13.5f
            maxLines = 2
            minHeight = dp(48)
            setPadding(dp(4), dp(8), dp(4), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            setOnClickListener { onClick() }
        }
        btnQuietMode = v15Button(R.id.btnQuietMode, QuietModePolicy.ONE_TOUCH) {
            TranslatorRuntime.setQuietMode(!TranslatorRuntime.prefs.quietMode)
            refreshUi()
        }
        btnOutdoorMode = v15Button(R.id.btnOutdoorMode, "☀️ 야외 · 햇빛") {
            TranslatorRuntime.prefs.outdoorMode = !TranslatorRuntime.prefs.outdoorMode
            TranslatorRuntime.onOutdoorChanged()
            refreshUi()
        }
        btnCallMode = v15Button(R.id.btnCallMode, "☎ 전화 통역") {
            TranslatorRuntime.setCallTranslationMode(!TranslatorRuntime.prefs.callTranslationMode)
            refreshUi()
        }
        v15Row1.addView(btnQuietMode, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        v15Row1.addView(btnOutdoorMode, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        v15Row1.addView(btnCallMode, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        content.addView(sectionLabel("v1.5 원탭 모드"), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        content.addView(v15Row1)
        val v15Row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        btnEmergency = v15Button(R.id.btnEmergency, "🚨 응급 카드 · 전화") { showEmergencyCard() }
        btnOfflinePack = v15Button(R.id.btnOfflinePack, "📴 오프라인 문장 팩") {
            if (TranslatorRuntime.offlinePackVisible) TranslatorRuntime.closeOfflinePack() else TranslatorRuntime.requestOfflinePack()
            refreshUi()
            if (TranslatorRuntime.offlinePackVisible) showOfflinePackDialog()
        }
        v15Row2.addView(btnEmergency, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        v15Row2.addView(btnOfflinePack, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        content.addView(v15Row2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        tvV15Note = textView("", 12.5f, R.color.dim).apply {
            id = R.id.tvV15Note
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(0f, 1.15f)
        }
        content.addView(tvV15Note)

        // ⑦ 상대에게 보여주기 카드
        btnPartnerCard = Button(this).apply {
            id = R.id.btnPartnerCard
            text = UiPolicy.PARTNER_CARD_BUTTON
            isAllCaps = false
            textSize = 15f
            setTextColor(col(R.color.primary))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setOnClickListener { showPartnerCard() }
        }
        content.addView(btnPartnerCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply {
            topMargin = dp(10)
        })

        // ⑧ 무료 한도 사용 미터 (비용·토큰은 설정 사용량 화면에만)
        tvUsage = textView("", 15f, R.color.text, bold = true).apply {
            id = R.id.tvUsage
            setPadding(0, dp(12), 0, 0)
        }
        content.addView(tvUsage)
        tvUsageWarn = textView("", 13.5f, R.color.warn_text).apply {
            id = R.id.tvUsageWarn
            setPadding(0, dp(4), 0, 0)
        }
        content.addView(tvUsageWarn)

        // v1.6-VOICE-FEEDBACK-TAB-01: `음성제보` 탭 내용 (선택했을 때만 보인다)
        contentFeedback = buildFeedbackPanel()
        contentFeedback.visibility = View.GONE
        scrollContent.addView(contentFeedback)

        return root
    }

    // ── v1.6-VOICE-FEEDBACK-TAB-01: 음성제보 탭 ──────────────────────

    /** `음성제보` 탭 — 탭을 열면 바로 듣고, 개선사항을 말하다가 `"음성제보"`/`"음성저장"`을 말하면 자동 저장 */
    private fun buildFeedbackPanel(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(16))
        }
        panel.addView(sectionLabel("음성제보 — 개선사항을 말로 남겨 주세요"))
        panel.addView(textView(
            "① 이 탭을 열거나 [🎤 음성제보 시작]을 누르면 통역 마이크를 잠시 멈추고 제보를 듣습니다.\n" +
                "② 개선사항을 말하고 '음성제보' 또는 '음성저장'이라고 말하면 STT 글 + .m4a 음성이 자동 저장됩니다.\n" +
                "③ 저장된 제보는 앱을 종료할 때 비공개 GitHub 저장소 translator-feedback/ 폴더로 자동 업로드됩니다(⚙️ → 🔑 API 입력에서 GitHub 토큰 1회 입력).",
            13f, R.color.dim
        ).apply { setLineSpacing(0f, 1.2f) })
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(col(R.color.surface))
                setStroke(dp(1), col(R.color.divider))
            }
        }
        tvFeedbackStatus = textView("", 15f, R.color.primary, bold = true).apply {
            id = R.id.tvFeedbackStatus
            setLineSpacing(0f, 1.2f)
        }
        card.addView(tvFeedbackStatus)
        tvFeedbackText = textView("", 18f, R.color.text, bold = true).apply {
            id = R.id.tvFeedbackText
            setPadding(0, dp(8), 0, 0)
            setLineSpacing(0f, 1.25f)
        }
        card.addView(tvFeedbackText)
        btnFeedbackMic = Button(this).apply {
            id = R.id.btnFeedbackMic
            text = "🎤 음성제보 시작"
            isAllCaps = false
            stateListAnimator = null
            textSize = 17f
            minHeight = dp(56)
            setTextColor(col(R.color.on_primary))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(col(R.color.primary))
            }
            setOnClickListener {
                ensureRuntimePermissions {
                    val st = TranslatorVoiceFeedback.state
                    if (st == FeedbackRecordState.LISTENING) {
                        TranslatorVoiceFeedback.stopListening()
                    } else {
                        TranslatorVoiceFeedback.start(this@MainActivity)
                    }
                    refreshUi()
                }
            }
        }
        card.addView(btnFeedbackMic, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        btnFeedbackSave = Button(this).apply {
            id = R.id.btnFeedbackSave
            text = "💾 저장"
            isAllCaps = false
            stateListAnimator = null
            textSize = 15f
            minHeight = dp(52)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            setOnClickListener {
                ensureRuntimePermissions { TranslatorVoiceFeedback.saveNow(this@MainActivity); refreshUi() }
            }
        }
        btnFeedbackCancel = Button(this).apply {
            id = R.id.btnFeedbackCancel
            text = "✕ 취소"
            isAllCaps = false
            stateListAnimator = null
            textSize = 15f
            minHeight = dp(52)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.divider))
            }
            setTextColor(col(R.color.dim))
            setOnClickListener {
                TranslatorVoiceFeedback.cancel()
                refreshUi()
            }
        }
        row.addView(btnFeedbackSave, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        row.addView(btnFeedbackCancel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        card.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        tvFeedbackCount = textView("", 12.5f, R.color.dim).apply {
            id = R.id.tvFeedbackCount
            setPadding(0, dp(10), 0, 0)
            setLineSpacing(0f, 1.2f)
        }
        card.addView(tvFeedbackCount)
        val uploadBtn = Button(this).apply {
            id = R.id.btnFeedbackUploadNow
            text = "☁ 저장된 음성제보 지금 올리기"
            isAllCaps = false
            stateListAnimator = null
            textSize = 14f
            minHeight = dp(48)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setTextColor(col(R.color.primary))
            setOnClickListener {
                val ok = TranslatorFeedbackScheduler.enqueue(this@MainActivity)
                TranslatorRuntime.notice = if (TranslatorFeedbackSettings.isConfigured(this@MainActivity)) {
                    if (ok) "음성제보 업로드를 예약했어요 — 결과는 ⚙️ → 🔑 API 입력에 표시돼요" else "업로드를 예약하지 못했어요"
                } else {
                    "GitHub 토큰이 없어요 — ⚙️ → 🔑 API 입력에서 1회 입력해 주세요(로컬 보관만)"
                }
                refreshUi()
            }
        }
        card.addView(uploadBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        panel.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        return panel
    }

    /** v1.6: [🎤 통역] ↔ [🎙 음성제보] 탭 전환 — 음성제보 탭을 열면 통역 마이크를 풀고 바로 듣는다 */
    private fun switchTab(feedback: Boolean) {
        tabFeedbackSelected = feedback
        contentTranslate.visibility = if (feedback) View.GONE else View.VISIBLE
        contentFeedback.visibility = if (feedback) View.VISIBLE else View.GONE
        if (feedback) {
            ensureRuntimePermissions {
                val st = TranslatorVoiceFeedback.state
                if (st == FeedbackRecordState.IDLE || st == FeedbackRecordState.SAVED || st == FeedbackRecordState.ERROR) {
                    TranslatorVoiceFeedback.start(this)
                }
                refreshUi()
            }
        } else {
            TranslatorVoiceFeedback.onLeaveTab()
            refreshUi()
        }
    }

    private fun sectionLabel(text: String): TextView = textView(text, 14f, R.color.dim, bold = true).apply {
        setPadding(0, dp(2), 0, dp(4))
    }

    private fun chipButton(label: String): Button = Button(this).apply {
        text = label
        isAllCaps = false
        stateListAnimator = null
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        ellipsize = null
        isSingleLine = true
        minimumHeight = 0
        minHeight = dp(48)
        setPadding(dp(4), dp(10), dp(4), dp(10))
    }

    private fun turnButton(): Button = Button(this).apply {
        isAllCaps = false
        stateListAnimator = null
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        minimumHeight = 0
        minHeight = 0
        setPadding(dp(4), dp(8), dp(4), dp(8))
    }

    private fun replyButton(): Button = Button(this).apply {
        isAllCaps = false
        stateListAnimator = null
        textSize = 15f
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        minimumHeight = 0
        minHeight = dp(48)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(col(R.color.surface_2))
            setStroke(dp(1), col(R.color.primary_dark))
        }
        setTextColor(col(R.color.text))
        visibility = View.GONE
    }

    private fun styleChip(b: Button, selected: Boolean) {
        b.background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            if (selected) {
                setColor(col(R.color.primary))
            } else {
                setColor(col(R.color.surface))
                setStroke(dp(1), col(R.color.divider))
            }
        }
        b.setTextColor(if (selected) col(R.color.on_primary) else col(R.color.text))
    }

    private fun styleTurnButton(b: Button, active: Boolean, colorActive: Int) {
        b.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            if (active) {
                setColor(colorActive)
            } else {
                setColor(col(R.color.surface))
                setStroke(dp(1), col(R.color.divider))
            }
        }
        b.setTextColor(if (active) col(R.color.on_primary) else col(R.color.text))
    }

    private fun applyEdgeInsets() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val p = EdgeInsetPolicy.padding(
                statusBarsTop = bars.top,
                navigationBarsBottom = bars.bottom,
                left = bars.left,
                right = bars.right,
                imeBottom = ime.bottom
            )
            v.setPadding(dp(16) + p.left, dp(12) + p.top, dp(16) + p.right, dp(12) + p.bottom)
            insets
        }
    }

    // ── 상태 갱신 ────────────────────────────────────────────────────

    private fun refreshUi() {
        if (!::tvStatus.isInitialized) return
        val rt = TranslatorRuntime
        val prefs = rt.prefs
        val now = System.currentTimeMillis()
        val targetLang = prefs.targetLang

        tvStatus.text = UiPolicy.headerStatus(rt.sessionActive, prefs.glassesLinkOn, rt.linkClientCount(), rt.turnMachine.turn, rt.glassesBatteryFresh(now))
        tvStatus.setTextColor(col(if (rt.sessionActive) R.color.primary else R.color.dim))
        // v1.7.2-MIC-LEVEL-METER-AND-SOURCE-P0-01: 음량 막대·문턱·수집 상태 — 소리가 들어오는지·문턱을 넘는지 바로 보인다
        if (::tvMicMeter.isInitialized) {
            tvMicMeter.text = rt.micMeterLine()
            tvMicMeter.setTextColor(col(if (rt.sessionActive && rt.micRms >= rt.micThreshold && rt.micThreshold > 0.0) R.color.primary else R.color.dim))
        }
        // v1.7-PHONE-BATTERY-DISPLAY-01: 폰 + 안경 배터리 상시 한 줄(헤더) — 미연결·미수신이면 `안경 --%`
        if (::tvBattery.isInitialized) {
            val glassesPct = rt.glassesBatteryFresh(now)
            tvBattery.text = BatteryDisplayPolicy.line(phoneBatteryPercent, glassesPct, rt.linkConnected())
            tvBattery.setTextColor(col(if (BatteryDisplayPolicy.isLow(phoneBatteryPercent) || BatteryDisplayPolicy.isLow(glassesPct)) R.color.warn_text else R.color.dim))
        }

        for ((code, b) in langButtons) styleChip(b, !prefs.autoLangMode && code == targetLang)
        val moreSelected = prefs.autoLangMode || targetLang !in UiPolicy.QUICK_LANGS
        styleChip(btnLangMore, moreSelected)
        btnLangMore.text = when {
            prefs.autoLangMode -> "🌐 자동"
            moreSelected -> UiPolicy.langChipText(targetLang)
            else -> "🌐 더"
        }
        tvAutoDetect.text = when {
            prefs.autoLangMode -> "🌐 자동 감지 켜짐 — 상대 말의 언어를 감지해 번역합니다 · 방향은 턴으로만 · " +
                (if (rt.autoDetectedLang.isNotBlank()) "지금 상대 언어: ${UiPolicy.langLabel(rt.autoDetectedLang)} (내 말도 이 언어로)" else "내 말은 ${UiPolicy.langLabel(targetLang)}")
            prefs.autoDetect -> "자동 감지 켜짐 — 방향은 턴(나/상대)으로만 정합니다 · 상대 언어 뱃지 참고용"
            else -> "언어: ${UiPolicy.langPairText(targetLang)} · 마이크: ${prefs.micPath.label}"
        } + " · 톤: ${UiPolicy.toneLabel(prefs.toneMode)}"

        btnMain.text = UiPolicy.mainButtonText(rt.sessionActive)
        btnMain.background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(col(if (rt.sessionActive) R.color.stop else R.color.primary))
        }
        btnMain.setTextColor(if (rt.sessionActive) Color.WHITE else col(R.color.on_primary))

        val isMe = rt.turnMachine.turn == "me"
        val listeningMe = rt.sessionActive && rt.turnMachine.state == com.balni.translator.shared.turn.TurnState.LISTEN_ME
        val listeningOther = rt.sessionActive && rt.turnMachine.state == com.balni.translator.shared.turn.TurnState.LISTEN_OTHER
        btnMe.text = UiPolicy.meButtonText(listeningMe)
        btnOther.text = UiPolicy.otherButtonText(listeningOther)
        styleTurnButton(btnMe, listeningMe || (rt.sessionActive && isMe && !listeningOther), col(R.color.primary))
        styleTurnButton(btnOther, listeningOther || (rt.sessionActive && !isMe && !listeningMe), col(R.color.hud_green))
        tvTurnHint.text = "${UiPolicy.TURN_HINT} · 지금: ${UiPolicy.turnLabel(rt.turnMachine.turn)}" +
            if (rt.pendingRequest) " · 번역 중…" else ""

        val r: TranslationResult? = rt.lastResult
        if (r == null) {
            tvBadge.text = "대화"
            tvMainResult.text = UiPolicy.emptyConversationText(prefs.micPath)
            tvMainResult.setTextColor(col(R.color.dim))
            tvOriginal.text = ""
            tvPron.text = ""
            tvMeaning.text = ""
            tvMeaning.visibility = View.GONE
            tvHandles.text = ""
            tvHandles.visibility = View.GONE
        } else {
            val mine = r.direction == Direction.KO_TO_TARGET
            val engineLabel = when (r.engine) {
                TranslationResult.ENGINE_MLKIT -> "인터넷 없이 번역"
                "gemini" -> "온라인 번역"
                else -> r.engine
            }
            tvBadge.text = (if (mine) "내 말 → ${UiPolicy.langLabel(targetLang)}" else "상대 말 → 한국어") + " · $engineLabel" +
                if (r.engine == TranslationResult.ENGINE_MLKIT) " · 앞 대화를 참고하지 못했어요" else ""
            tvMainResult.setTextColor(col(R.color.text))
            // v1.6-KO-TO-TARGET-PRONUNCIATION-01: 우리말 발화는 ① 한글 원문 → ② 외국어 원문 → ③ 한글 발음 순서
            tvMainResult.text = if (mine) {
                r.translationKo.ifBlank { r.targetText }
            } else {
                r.translationKo
            }
            tvOriginal.text = if (mine) r.targetText else r.targetText
            tvOriginal.visibility = if (tvOriginal.text.isNullOrBlank()) View.GONE else View.VISIBLE
            tvMeaning.text = if (r.meaningNote.isNotBlank()) "뜻: ${r.meaningNote}" else ""
            tvMeaning.visibility = if (tvMeaning.text.isNullOrBlank()) View.GONE else View.VISIBLE
            val handles = com.balni.translator.shared.extract.KeyInfoExtractor.handles(r.targetText, r.translationKo)
            tvHandles.text = if (handles.isEmpty()) "" else "📋 " + handles.joinToString(" ") + " (탭 = 복사)"
            tvHandles.visibility = if (handles.isEmpty()) View.GONE else View.VISIBLE
            tvPron.text = if (mine && r.pronunciationHangul.isNotBlank()) {
                "한글 발음: ${r.pronunciationHangul} — 소리내어 읽어 주세요"
            } else ""
            tvPron.visibility = if (tvPron.text.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        // v1.8 #9 v1.7.4-NET-FALLBACK-LATENCY-01: 실시간 부분 번역(streamingPreview)을 폰 메인 카드에 표시 — 안경과 같이 글자가 나오는 대로
        if (rt.pendingRequest && rt.streamingPreview.isNotBlank()) {
            tvBadge.text = "실시간 번역 · 받는 중…"
            tvMainResult.text = rt.streamingPreview
            tvMainResult.setTextColor(col(R.color.text))
        }
        // v1.8-GEMINI-LIVE-TRANSLATE-WS-01: Live 동시통역 연결 상태 한 줄
        if (rt.liveActive && rt.liveStatus.isNotBlank()) {
            tvTurnHint.text = tvTurnHint.text.toString() + " · ⚡ " + rt.liveStatus
        }
        // v1.8.6 ④ `LIVE-LATENCY-TELEMETRY-01`: 첫 글자 · 첫 음성 · 백로그(ms) 실측 한 줄
        if (rt.liveActive) {
            val lat = rt.liveLatencyLine()
            if (lat.isNotBlank()) tvTurnHint.text = tvTurnHint.text.toString() + " · ⏱ " + lat
        }
        // 2지선다 답장 제안 — 상대 말 번역 뒤 2개(안경 1탭·발음 = 선택, 폰 버튼 = 같은 동작)
        // v1.3: [직접 말하기] 가 붙으면 그것도 함께 보여 준다
        val pendingOpts = rt.pendingReplies?.options.orEmpty()
        val replyOpts: List<Any> = if (pendingOpts.isNotEmpty()) pendingOpts else r?.takeIf { it.direction == Direction.TARGET_TO_KO }?.replySuggestions.orEmpty().take(2)
        val replyButtons = listOf(btnReply1, btnReply2)
        val replySpeakers = listOf(btnReply1Speak, btnReply2Speak)
        val countdownSuffix = if (rt.pendingReplies != null && rt.replyCountdownSec > 0) " · 남은 ${rt.replyCountdownSec}초" else ""
        if (replyOpts.isEmpty()) {
            tvReplies.visibility = View.GONE
            replyButtons.forEach { it.visibility = View.GONE }
            replySpeakers.forEach { it.visibility = View.GONE }
            btnReplyCustomSpeak.visibility = View.GONE
        } else {
            tvReplies.text = when {
                rt.pendingReplies != null && rt.replyStage == ReplyVoiceStage.CUSTOM_READ -> "💬 직접 말한 답변 — 한글 발음을 읽거나 이 줄을 탭해 완료" + countdownSuffix
                rt.pendingReplies != null -> "💬 답장 제안 ${replyOpts.size}개 — 발음·🔊 스피커로 답하세요" + countdownSuffix
                else -> "💬 답장 제안"
            }
            tvReplies.visibility = View.VISIBLE
            replyButtons.forEachIndexed { i, b ->
                val opt = replyOpts.getOrNull(i)
                if (opt == null) {
                    b.visibility = View.GONE
                    replySpeakers.getOrNull(i)?.visibility = View.GONE
                } else {
                    val text = when (opt) {
                        is ReplyOption -> opt.text.ifBlank { opt.pronunciation }
                        is com.balni.translator.shared.engine.ReplySuggestion -> opt.text.ifBlank { opt.pronunciationHangul }
                        else -> ""
                    }
                    val pron = when (opt) {
                        is ReplyOption -> opt.pronunciation
                        is com.balni.translator.shared.engine.ReplySuggestion -> opt.pronunciationHangul
                        else -> ""
                    }
                    val meaning = when (opt) {
                        is ReplyOption -> opt.meaningKo
                        is com.balni.translator.shared.engine.ReplySuggestion -> opt.meaningKo
                        else -> ""
                    }
                    b.visibility = View.VISIBLE
                    replySpeakers.getOrNull(i)?.visibility = View.VISIBLE
                    val picked = rt.pendingReplies?.picked == i
                    b.text = buildString {
                        if (picked) append("✓ ") else append("${i + 1}. ")
                        append(text)
                        if (pron.isNotBlank()) append("\n🔊 ").append(pron)
                        if (meaning.isNotBlank()) append("  (").append(meaning).append(")")
                    }
                }
            }
            btnReplyCustomSpeak.visibility = if (pendingOpts.any { it.isCustom }) View.VISIBLE else View.GONE
        }
        etDirectInput.hint = if (rt.turnMachine.turn == "me") {
            "직접 입력 — 내 말 (한국어 → ${UiPolicy.langLabel(targetLang)})"
        } else {
            "직접 입력 — 상대 말 (${UiPolicy.langLabel(targetLang)} → 한국어)"
        }
        tvStrip.text = rt.stripText.takeIf { it.isNotBlank() }?.let { "꼭 기억할 숫자: $it" } ?: ""
        tvNotice.text = when {
            rt.lastError.isNotBlank() -> "⚠ ${rt.lastError}"
            rt.notice.isNotBlank() -> "ℹ ${rt.notice}"
            rt.pendingReplies != null && rt.replyStage == ReplyVoiceStage.CUSTOM_READ -> "💬 안경의 한글 발음을 소리내어 읽으면 완료돼요"
            rt.pendingReplies != null -> "💬 답장을 발음해 고르거나, 없으면 한국어로 바로 답하세요"
            rt.echoGuard.isReadingLocked(now) -> "🔒 읽는 동안 마이크가 잠겼어요 — 1탭 또는 '우리말/외국어' 버튼으로 계속"
            else -> ""
        }
        tvNotice.visibility = if (tvNotice.text.isNullOrBlank() || tabFeedbackSelected) View.GONE else View.VISIBLE
        if (tvNotice.visibility == View.VISIBLE) {
            tvNotice.setTextColor(col(if (rt.lastError.isNotBlank()) R.color.warn_text else R.color.primary))
        }
        // v1.2 P0-11: 오류 원터치 복구 버튼
        btnRetry.visibility = if (rt.lastError.isNotBlank() && !rt.lastError.contains("권한")) View.VISIBLE else View.GONE
        btnOpenSettings.visibility = if (rt.lastError.contains("권한")) View.VISIBLE else View.GONE
        // v1.6-REPLY-SPEAKER-TTS-01: 결과 카드 스피커 버튼 — TTS 설정 OFF 여도 현지어 발음을 읽어 준다
        btnReplay.visibility = if (r != null) View.VISIBLE else View.GONE
        btnReplay.text = if (r != null && r.direction == Direction.KO_TO_TARGET) "🔊 현지어 발음 듣기" else "🔊 다시 듣기 (느리게)"
        btnSaveFav.visibility = if (r != null) View.VISIBLE else View.GONE

        // v1.4 #14: 복구 문장 4종 — 결과가 있을 때만 · 추천 답변 대기 중에는 비활성
        val rescueAllowed = r != null && rt.pendingReplies == null && rt.turnMachine.state != com.balni.translator.shared.turn.TurnState.REPLY_WAIT
        btnRescue.visibility = if (r != null) View.VISIBLE else View.GONE
        btnRescue.isEnabled = rescueAllowed
        btnRescue.alpha = if (rescueAllowed) 1f else 0.45f
        btnRescue.text = if (rt.rescueVisible) "⚠ 못 알아들었어요 — 닫기" else if (rt.rescueBusy) "⚠ 복구 문장 준비 중…" else "⚠ 못 알아들었어요"
        rescueBox.visibility = if (rt.rescueVisible && rt.rescuePhrases.isNotEmpty()) View.VISIBLE else View.GONE
        rescueButtons.forEachIndexed { i, b ->
            val p = rt.rescuePhrases.getOrNull(i)
            if (p == null) {
                b.visibility = View.GONE
            } else {
                b.visibility = View.VISIBLE
                b.text = buildString {
                    append("${i + 1}. ${p.ko}\n→ ${p.text}")
                    if (p.pronunciation.isNotBlank()) append("\n🔊 ${p.pronunciation}")
                }
            }
        }
        // v1.4 #15: 되묻기 질문 2개
        val fus = rt.followUps
        tvFollowTitle.visibility = if (fus.isNotEmpty()) View.VISIBLE else View.GONE
        listOf(btnFollow1, btnFollow2).forEachIndexed { i, b ->
            val f = fus.getOrNull(i)
            if (f == null) {
                b.visibility = View.GONE
            } else {
                b.visibility = View.VISIBLE
                b.text = buildString {
                    append("💬 되묻기 ${i + 1}. ${f.text}")
                    if (f.pronunciation.isNotBlank()) append("\n🔊 ${f.pronunciation}")
                    if (f.meaningKo.isNotBlank()) append("  (").append(f.meaningKo).append(")")
                }
            }
        }
        // v1.4 #16: 최근 요점 카드 (저장 안 함)
        val gist = rt.quickGist
        if (gist != null) {
            cardGist.visibility = View.VISIBLE
            tvGist.text = com.balni.translator.shared.session.QuickGistPolicy.formatCard(gist)
        } else {
            cardGist.visibility = View.GONE
        }
        btnGist.text = if (rt.gistBusy) "📌 최근 요점 정리 중…" else "📌 최근 요점 보기"
        // v1.4 #20: 상대 안내 카드 — 통역 중 1회
        val noticeLang = if (prefs.autoLangMode && rt.autoDetectedLang.isNotBlank()) rt.autoDetectedLang else targetLang
        val showPartnerNotice = rt.sessionActive && rt.partnerNoticePending
        partnerNoticeCard.visibility = if (showPartnerNotice) View.VISIBLE else View.GONE
        // v1.7.2-PARTNER-NOTICE-ARCHIVE-01: 기록함 ON 일 때도 저장된다는 안내를 보여 준다(오고지 방지)
        if (showPartnerNotice) tvPartnerNotice.text = PartnerNotice.text(noticeLang, prefs.sessionLogOn || prefs.archiveOn)

        // v1.3 ⑦: 세션 요약 카드
        val summary = rt.sessionSummary
        if (summary != null) {
            cardSummary.visibility = View.VISIBLE
            tvSummary.text = com.balni.translator.shared.session.SessionSummarizer.formatCard(summary)
            btnSummaryAgain.text = if (rt.summaryBusy) "요약 중…" else "다시 요약"
        } else {
            cardSummary.visibility = View.GONE
        }

        // v1.3 ⑥: 자주 쓰는 문장 최근 3건 칸 — 목록이 바뀔 때만 다시 그린다
        val favs = rt.favorites
        val favSig = favs.joinToString("|") { it.id }
        if (favSig != lastFavSig) {
            lastFavSig = favSig
            favRow.removeAllViews()
            favs.take(3).forEachIndexed { i, phrase ->
                val b = Button(this).apply {
                    val label = phrase.koText.ifBlank { phrase.foreignText }
                    text = if (label.length > 12) label.take(11) + "…" else label
                    isAllCaps = false
                    stateListAnimator = null
                    textSize = 13.5f
                    maxLines = 2
                    minHeight = dp(48)
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(col(R.color.surface_2))
                        setStroke(dp(1), col(R.color.primary_dark))
                    }
                    setTextColor(col(R.color.primary))
                    setOnClickListener { TranslatorRuntime.sendFavorite(phrase.id); refreshUi() }
                }
                favRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = if (i == 0) 0 else dp(6)
                })
            }
        }
        val hasFav = favs.isNotEmpty()
        tvFavTitle.visibility = if (hasFav) View.VISIBLE else View.GONE
        favRow.visibility = if (hasFav) View.VISIBLE else View.GONE

        tvUsage.text = rt.usageTracker.badgeText(now, prefs.modelId)
        val warn = rt.usageTracker.warningText(now, prefs.modelId)
        tvUsageWarn.text = warn.ifBlank { UsageMeter.resetNote(now) }
        // v1.5: 원탭 모드 · 데이터 절약 · 기록함 · 오프라인 팩 상태
        if (::btnQuietMode.isInitialized) {
            styleChip(btnQuietMode, prefs.quietMode)
            styleChip(btnOutdoorMode, prefs.outdoorMode)
            styleChip(btnCallMode, prefs.callTranslationMode)
            btnQuietMode.text = if (prefs.quietMode) "🤫 조용한 곳 ON" else "🤫 조용한 곳"
            btnOutdoorMode.text = if (prefs.outdoorMode) "☀️ 야외 100% ON" else "☀️ 야외 · 햇빛"
            btnCallMode.text = if (prefs.callTranslationMode) "☎ 전화 통역 ON" else "☎ 전화 통역"
            btnOfflinePack.text = if (rt.offlinePackVisible) "📴 오프라인 팩 닫기" else if (rt.offlinePackBusy) "📴 오프라인 팩 받는 중…" else "📴 오프라인 문장 팩"
            tvV15Note.text = buildString {
                if (prefs.quietMode) append("조용한 곳 모드 ON — 무음 · 이어폰 전용 · TTS OFF · 슬립 9초 · ")
                if (prefs.outdoorMode) append("야외 100% · 슬립 30초 · ")
                if (prefs.dataSaverOn) append("데이터 절약 ON — 글자 우선·발화 15초 상한 · ")
                if (prefs.archiveOn) append("대화 기록함 ${rt.archiveCount}건 · ")
                if (rt.dataSaverNote.isNotBlank()) append(rt.dataSaverNote).append(" · ")
                append("오프라인 팩 ").append(if (rt.hasOfflinePack(rt.prefs.targetLang)) "준비됨" else "없음")
            }
        }
        // v1.6: 통역/음성제보 탭 · 음성제보 패널 상태
        if (::btnTabTranslate.isInitialized) {
            styleChip(btnTabTranslate, !tabFeedbackSelected)
            styleChip(btnTabFeedback, tabFeedbackSelected)
            tvFeedbackStatus.text = TranslatorVoiceFeedback.statusText
            tvFeedbackText.text = TranslatorVoiceFeedback.partialText.takeIf { it.isNotBlank() }?.let { "“$it”" } ?: ""
            val fbState = TranslatorVoiceFeedback.state
            btnFeedbackMic.text = when (fbState) {
                FeedbackRecordState.LISTENING -> "■ 듣는 중 — 누르면 끝내기"
                FeedbackRecordState.SAVING -> "저장 중…"
                FeedbackRecordState.REVIEW -> "🎤 다시 듣기"
                else -> "🎤 음성제보 시작"
            }
            btnFeedbackMic.isEnabled = fbState != FeedbackRecordState.SAVING
            btnFeedbackSave.isEnabled = fbState == FeedbackRecordState.LISTENING || fbState == FeedbackRecordState.REVIEW
            btnFeedbackCancel.isEnabled = fbState == FeedbackRecordState.LISTENING || fbState == FeedbackRecordState.REVIEW
            val pendingFeedback = TranslatorVoiceFeedback.pendingCount(this)
            val tokenReady = TranslatorFeedbackSettings.isConfigured(this)
            tvFeedbackCount.text = "저장된 음성 제보 ${pendingFeedback}건 · 업로드 대기 ${pendingFeedback}건 · GitHub 토큰 " +
                if (tokenReady) "설정됨 (앱을 종료하면 자동 업로드)" else "없음 (⚙️ → 🔑 API 입력에서 1회 입력)"
            if (TranslatorFeedbackSettings.lastResult.isNotBlank()) {
                tvFeedbackCount.append("\n마지막 업로드: ${TranslatorFeedbackSettings.lastResult}")
            }
        }
        // v1.2 P1-04: 통역 중·보여주기 카드 동안 화면 꺼짐 방지
        if (rt.sessionActive || partnerDialog?.isShowing == true) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // ── ⚙️ 설정 드롭다운 ─────────────────────────────────────────────

    /** 🌐 더보기 — v1.2 #1: 14개 언어를 2열 그리드(각 56dp)로 고른다 */
    private fun showLanguageDialog() {
        val codes = Prefs.SUPPORTED_TARGET_LANGS
        val current = TranslatorRuntime.prefs.targetLang
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("언어 선택")
            .setView(container)
            .setNegativeButton("닫기", null)
            .create()
        // v1.4 #18: 자동 언어 감지 칩 1개 — 기본 OFF · 수동 언어는 그대로
        val autoChip = Button(this).apply {
            text = "🌐 자동 감지" + if (TranslatorRuntime.prefs.autoLangMode) " (켜짐)" else " (기본 OFF)"
            isAllCaps = false
            stateListAnimator = null
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            minHeight = dp(56)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            styleChip(this, TranslatorRuntime.prefs.autoLangMode)
            setOnClickListener {
                TranslatorRuntime.prefs.autoLangMode = true
                TranslatorRuntime.prefs.autoDetect = false
                TranslatorRuntime.onTargetLangChanged()
                dialog.dismiss()
                refreshUi()
            }
        }
        container.addView(autoChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        container.addView(textView("상대가 어느 언어로 말해도 감지해 한국어로 번역합니다. 방향은 턴으로만 정하고, 18개 지원 언어 밖이어도 한국어 번역은 그대로 보여 드립니다.", 12.5f, R.color.dim).apply { setPadding(0, dp(6), 0, dp(4)) })
        var row: LinearLayout? = null
        codes.forEachIndexed { i, code ->
            if (i % 2 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                container.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
            }
            val b = Button(this).apply {
                text = "${UiPolicy.langChipText(code)} ${UiPolicy.langLabel(code)}"
                isAllCaps = false
                stateListAnimator = null
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 2
                minimumHeight = 0
                minHeight = dp(56)
                setPadding(dp(6), dp(10), dp(6), dp(10))
                styleChip(this, !TranslatorRuntime.prefs.autoLangMode && code == current)
                setOnClickListener {
                    TranslatorRuntime.prefs.autoLangMode = false
                    TranslatorRuntime.prefs.targetLang = code
                    TranslatorRuntime.onTargetLangChanged()
                    dialog.dismiss()
                    refreshUi()
                }
            }
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (i % 2 == 0) lp.marginEnd = dp(4) else lp.marginStart = dp(4)
            row?.addView(b, lp)
        }
        // v1.5-LANG-NL-MY-01 / TTS-LOCALE-02: 지역 변이(선택) — 영국 영어 · 중남미 스페인어 · 브라질 포르투갈어
        val variants = Prefs.VARIANT_TARGET_LANGS
        if (variants.isNotEmpty()) {
            container.addView(textView("지역 변이 (선택) — TTS 억양·표현을 현지에 맞춥니다", 12.5f, R.color.dim).apply { setPadding(0, dp(10), 0, dp(4)) })
            var vrow: LinearLayout? = null
            variants.forEachIndexed { i, code ->
                if (i % 2 == 0) {
                    vrow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                    container.addView(vrow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
                }
                val b = Button(this).apply {
                    text = "${UiPolicy.langChipText(code)} ${UiPolicy.langLabel(code)}\nTTS ${LangRegistry.ttsLocale(code)}"
                    isAllCaps = false
                    stateListAnimator = null
                    textSize = 13.5f
                    typeface = Typeface.DEFAULT_BOLD
                    maxLines = 2
                    minimumHeight = 0
                    minHeight = dp(56)
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                    styleChip(this, !TranslatorRuntime.prefs.autoLangMode && code == current)
                    setOnClickListener {
                        TranslatorRuntime.prefs.autoLangMode = false
                        TranslatorRuntime.prefs.targetLang = code
                        TranslatorRuntime.onTargetLangChanged()
                        dialog.dismiss()
                        refreshUi()
                    }
                }
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                if (i % 2 == 0) lp.marginEnd = dp(4) else lp.marginStart = dp(4)
                vrow?.addView(b, lp)
            }
        }
        dialog.show()
    }

    // ── v1.5-OFFLINE-CARDS-01: 오프라인 필수 문장 팩 보여주기 ─────

    private fun showOfflinePackDialog() {
        val rt = TranslatorRuntime
        val phrases = rt.offlinePackPhrases
        if (phrases.isEmpty()) {
            Toast.makeText(this, "오프라인 팩이 아직 없어요 — [📴 오프라인 문장 팩]을 눌러 온라인일 때 한 번 받으세요", Toast.LENGTH_SHORT).show()
            return
        }
        val lang = rt.offlinePackLang.ifBlank { rt.prefs.targetLang }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        list.addView(textView("${UiPolicy.langLabel(lang)} · ${phrases.size}문장 · API 0회 · 저장된 문장", 13f, R.color.dim))
        val dialogRef = arrayOfNulls<AlertDialog>(1)
        phrases.forEachIndexed { i, p ->
            val b = Button(this).apply {
                text = "${p.category} · ${p.ko}\n→ ${p.text}" + (if (p.pronunciation.isNotBlank()) "\n🔊 ${p.pronunciation}" else "")
                isAllCaps = false
                stateListAnimator = null
                textSize = 14f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                minHeight = dp(56)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(col(R.color.surface_2))
                    setStroke(dp(1), col(R.color.primary_dark))
                }
                setTextColor(col(R.color.text))
                setOnClickListener {
                    TranslatorRuntime.sendOfflinePhrase(i)
                    dialogRef[0]?.dismiss()
                    refreshUi()
                }
            }
            list.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        }
        val dialog = AlertDialog.Builder(this).setTitle("📴 오프라인 필수 문장 팩").setView(ScrollView(this).apply { addView(list) }).setNegativeButton("닫기", null).create()
        dialogRef[0] = dialog
        dialog.show()
    }

    // ── v1.5-EMERGENCY-CARD-01: 세계 응급번호 원탭 다이얼 + 의료 카드 180° ──

    private fun dialNumber(number: String) {
        try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse(EmergencyCardPolicy.dialUri(number))))
        } catch (e: Exception) {
            Toast.makeText(this, "전화 앱을 열지 못했습니다", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showEmergencyCard() {
        val rt = TranslatorRuntime
        val lang = if (rt.prefs.autoLangMode && rt.autoDetectedLang.isNotBlank()) rt.autoDetectedLang else rt.prefs.targetLang
        // v1.7.2-EMERGENCY-COUNTRY-SELECT-01: 국가 선택/지역 감지 — 벨기에·영국 등 지역별 번호(112/999/911) 분리
        val numbers = EmergencyCardPolicy.resolve(lang, rt.prefs.emergencyCountryCode)
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(8)) }
        container.addView(textView("${numbers.nameKo} (${numbers.code}) · 현지어 ${UiPolicy.langLabel(lang)}", 14f, R.color.primary, bold = true))
        // 국가 선택 버튼 — 아랍어(ar)처럼 한 나라 고정이 아닌 언어는 직접 고른다
        val btnCountry = Button(this).apply {
            id = R.id.btnEmergencyCountry
            text = "🌍 국가 선택 (${numbers.nameKo})"
            isAllCaps = false
            textSize = 13f
            minHeight = dp(44)
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(col(R.color.surface_2)); setStroke(dp(1), col(R.color.primary_dark)) }
            setTextColor(col(R.color.primary))
            setOnClickListener { showEmergencyCountryPicker(lang) }
        }
        container.addView(btnCountry, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        val dialRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, 0) }
        numbers.dials().take(4).forEachIndexed { i, (label, num) ->
            val b = Button(this).apply {
                text = "$label\n$num"
                isAllCaps = false
                stateListAnimator = null
                textSize = 13.5f
                maxLines = 2
                minHeight = dp(52)
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(col(R.color.primary))
                }
                setTextColor(col(R.color.on_primary))
                setOnClickListener { dialNumber(num) }
            }
            dialRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (i == 0) 0 else dp(4) })
        }
        container.addView(dialRow)
        container.addView(textView(EmergencyCardPolicy.SAFETY_NOTE, 12f, R.color.dim).apply { setPadding(0, dp(4), 0, dp(6)) })

        // 의료 카드 — 로컬 · 오프라인 · 180° 회전 보여주기
        val card = rt.medicalCard()
        val cardView = textView(if (card.isEmpty) "저장된 의료 카드가 없어요 — [수정]에서 알레르기·복용약·보험을 적어 두세요" else EmergencyCardPolicy.medicalCardText(card, lang), 15f, R.color.text, bold = true).apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setLineSpacing(0f, 1.25f)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
        }
        container.addView(textView(EmergencyCardPolicy.MEDICAL_TITLE, 14f, R.color.primary, bold = true).apply { setPadding(0, dp(8), 0, dp(4)) })
        container.addView(cardView)
        var rotated = false
        val cardRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, 0) }
        val btnRotate = Button(this).apply {
            text = "🔄 180° 회전"
            isAllCaps = false
            textSize = 13.5f
            minHeight = dp(48)
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(col(R.color.surface_2)); setStroke(dp(1), col(R.color.primary_dark)) }
            setTextColor(col(R.color.primary))
            setOnClickListener {
                rotated = !rotated
                cardView.rotation = if (rotated) 180f else 0f
                text = if (rotated) "🔄 원래대로" else "🔄 180° 회전"
            }
        }
        val btnEdit = Button(this).apply {
            text = "✏️ 의료 카드 수정"
            isAllCaps = false
            textSize = 13.5f
            minHeight = dp(48)
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(col(R.color.surface_2)); setStroke(dp(1), col(R.color.primary_dark)) }
            setTextColor(col(R.color.primary))
            setOnClickListener { showMedicalCardEdit() }
        }
        cardRow.addView(btnRotate, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        cardRow.addView(btnEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        container.addView(cardRow)
        container.addView(textView(EmergencyCardPolicy.MEDICAL_WARNING + "\n" + EmergencyCardPolicy.NO_CALL_PERMISSION_NOTE, 12f, R.color.dim).apply { setPadding(0, dp(4), 0, 0) })
        AlertDialog.Builder(this).setTitle("🚨 " + EmergencyCardPolicy.TITLE).setView(ScrollView(this).apply { addView(container) }).setNegativeButton("닫기", null).show()
    }

    /** v1.7.2: 응급 카드 국가 선택 목록 — 고른 나라를 저장하고 카드를 다시 연다 */
    private fun showEmergencyCountryPicker(lang: String) {
        val list = EmergencyCardPolicy.countries()
        val names = list.map { "${it.nameKo} (${it.code}) · ${it.general}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("🌍 응급번호 국가 선택")
            .setItems(names) { _, which ->
                TranslatorRuntime.prefs.emergencyCountryCode = list[which].code
                showEmergencyCard()
            }
            .setNeutralButton("언어 기본값으로") { _, _ ->
                TranslatorRuntime.prefs.emergencyCountryCode = ""
                showEmergencyCard()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun showMedicalCardEdit() {
        val card = TranslatorRuntime.medicalCard()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(8)) }
        fun field(hint: String, value: String): EditText = EditText(this).apply {
            this.hint = hint
            setText(value)
            textSize = 14.5f
            setSingleLine(true)
        }
        val etBlood = field("혈액형 (예: A+)", card.bloodType)
        val etAllergy = field("알레르기 (예: 페니실린)", card.allergies)
        val etMeds = field("복용 중인 약", card.medications)
        val etCond = field("기저질환 (예: 천식)", card.conditions)
        val etIns = field("보험 (회사·번호)", card.insurance)
        val etContact = field("비상 연락처", card.emergencyContact)
        for (e in listOf(etBlood, etAllergy, etMeds, etCond, etIns, etContact)) container.addView(e)
        AlertDialog.Builder(this)
            .setTitle("✏️ 의료 카드 수정")
            .setView(ScrollView(this).apply { addView(container) })
            .setPositiveButton("저장") { _, _ ->
                TranslatorRuntime.saveMedicalCard(
                    MedicalCard(
                        bloodType = etBlood.text?.toString().orEmpty(),
                        allergies = etAllergy.text?.toString().orEmpty(),
                        medications = etMeds.text?.toString().orEmpty(),
                        conditions = etCond.text?.toString().orEmpty(),
                        insurance = etIns.text?.toString().orEmpty(),
                        emergencyContact = etContact.text?.toString().orEmpty()
                    )
                )
                refreshUi()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun showSettingsPopup() {
        val width = dp(UiPolicy.POPUP_WIDTH_DP)
        val view = layoutInflater.inflate(R.layout.popup_settings_menu, null)
        val pw = PopupWindow(view, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
            elevation = dp(8).toFloat()
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        }
        val ids = listOf(R.id.menuCaption, R.id.menuPhrases, R.id.menuApi, R.id.menuUpdate, R.id.menuSupport)
        ids.forEachIndexed { i, id ->
            val row = view.findViewById<TextView>(id)
            val panel = UiPolicy.MENU_ORDER.getOrNull(i) ?: return@forEachIndexed
            row.text = UiPolicy.menuRow(panel)?.text ?: row.text
            row.setOnClickListener {
                pw.dismiss()
                settingsLauncher.launch(SettingsActivity.intent(this, panel))
            }
        }
        val loc = IntArray(2)
        btnSettings.getLocationOnScreen(loc)
        val xoff = UiPolicy.popupXOffset(btnSettings.width, width)
        pw.showAsDropDown(btnSettings, xoff, dp(UiPolicy.POPUP_Y_OFFSET_DP))
        popup = pw
    }

    // ── 첫 실행 3고지 다이얼로그 ─────────────────────────────────────

    private fun showOnboardingDialog() {
        AlertDialog.Builder(this)
            .setTitle(UiPolicy.ONBOARDING_TITLE)
            .setMessage(UiPolicy.ONBOARDING_SUMMARY)
            .setPositiveButton(UiPolicy.ONBOARDING_ACCEPT) { _, _ ->
                TranslatorRuntime.prefs.onboardingAccepted = true
            }
            .setNeutralButton("자세히 보기") { _, _ -> showFullNoticesDialog() }
            .setNegativeButton(UiPolicy.ONBOARDING_LATER, null)
            .show()
    }

    private fun showFullNoticesDialog() {
        val message = UiPolicy.ONBOARDING_NOTICES.joinToString("\n\n")
        AlertDialog.Builder(this)
            .setTitle(UiPolicy.ONBOARDING_TITLE)
            .setMessage(message)
            .setPositiveButton("확인", null)
            .show()
    }

    // ── 상대에게 보여주기 카드 ───────────────────────────────────────

    private fun showPartnerCard() {
        val rt = TranslatorRuntime
        val r = rt.lastResult
        val foreign = r?.targetText.orEmpty().ifBlank { "—" }
        val korean = r?.translationKo.orEmpty().ifBlank { "—" }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            setBackgroundColor(Color.BLACK)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        container.addView(textView(UiPolicy.PARTNER_CARD_TITLE, 16f, R.color.primary, bold = true))
        val tvForeign = textView(foreign, 34f, R.color.text, bold = true).apply {
            id = R.id.tvPartnerForeign
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(12))
            setLineSpacing(0f, 1.15f)
        }
        container.addView(tvForeign, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.2f))
        val tvPartnerKo = textView(korean, 24f, R.color.text, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        }
        container.addView(tvPartnerKo, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.8f))
        container.addView(textView(UiPolicy.partnerCardNote(), 12f, R.color.dim).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val btnRotate = Button(this).apply {
            id = R.id.btnPartnerRotate
            text = UiPolicy.PARTNER_ROTATE_BUTTON
            isAllCaps = false
            setOnClickListener {
                partnerRotated = !partnerRotated
                tvForeign.rotation = if (partnerRotated) 180f else 0f
            }
        }
        val btnClose = Button(this).apply {
            text = "닫기"
            isAllCaps = false
            setOnClickListener { partnerDialog?.dismiss() }
        }
        row.addView(btnRotate, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        row.addView(btnClose, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        container.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        partnerRotated = false
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            .setView(container)
            .create()
        partnerDialog = dialog
        // v1.1: 카드를 띄운 동안에도 새 번역이 오면 실시간으로 갱신한다
        val liveListener: () -> Unit = {
            val rr = TranslatorRuntime.lastResult
            if (!isFinishing && !isDestroyed) {
                tvForeign.text = rr?.targetText.orEmpty().ifBlank { "—" }
                tvPartnerKo.text = rr?.translationKo.orEmpty().ifBlank { "—" }
            }
        }
        TranslatorRuntime.addListener(liveListener)
        dialog.setOnDismissListener { TranslatorRuntime.removeListener(liveListener); refreshUi() }
        dialog.show()
        // v1.2 P1-04: 보여주기 카드 동안 화면 꺼짐 방지
        try { dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } catch (_: Exception) {}
    }
    // ── v1.4 #20 통역 중 상대 안내 카드 (상대 언어 · 180° 지원) ──────────

    private var noticeRotated = false

    private fun showPartnerNoticeDialog() {
        val rt = TranslatorRuntime
        val prefs = rt.prefs
        val lang = if (prefs.autoLangMode && rt.autoDetectedLang.isNotBlank()) rt.autoDetectedLang else prefs.targetLang
        val notice = PartnerNotice.text(lang, prefs.sessionLogOn || prefs.archiveOn)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            setBackgroundColor(Color.BLACK)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        container.addView(textView(PartnerNotice.TITLE_KO, 16f, R.color.primary, bold = true))
        val tvText = textView(notice, 32f, R.color.text, bold = true).apply {
            id = R.id.tvPartnerNoticeText
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(12))
            setLineSpacing(0f, 1.18f)
        }
        container.addView(tvText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        container.addView(textView("${UiPolicy.langLabel(lang)} · 180° 회전을 누르면 상대가 읽기 좋게 뒤집힙니다.", 12f, R.color.dim).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val btnRotate = Button(this).apply {
            id = R.id.btnNoticeRotate
            text = PartnerNotice.ROTATE_BUTTON
            isAllCaps = false
            setOnClickListener {
                noticeRotated = !noticeRotated
                tvText.rotation = if (noticeRotated) 180f else 0f
            }
        }
        val btnClose = Button(this).apply {
            text = "닫기"
            isAllCaps = false
            setOnClickListener { partnerDialog?.dismiss() }
        }
        row.addView(btnRotate, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        row.addView(btnClose, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        container.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        noticeRotated = false
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            .setView(container)
            .create()
        partnerDialog = dialog
        dialog.setOnDismissListener { refreshUi() }
        dialog.show()
        try { dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } catch (_: Exception) {}
    }

    // ── v1.4 #4 폰 대화 기록 말풍선 (메모리 전용 · 최근 20턴) ──────────

    private fun showHistoryDialog() {
        val rt = TranslatorRuntime
        val bubbles = rt.historyBubbles
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        if (bubbles.isEmpty()) {
            list.addView(textView("아직 대화 기록이 없어요.\n통역을 시작하면 최근 20턴이 여기에 말풍선으로 보이고, 통역을 끝내면 바로 지워집니다.", 14f, R.color.dim))
        } else {
            val timeFmt = java.text.SimpleDateFormat("HH:mm", Locale.KOREA)
            for (b in bubbles) {
                val mine = b.speaker == "me"
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = if (mine) Gravity.END else Gravity.START
                    setPadding(0, dp(4), 0, dp(4))
                }
                val who = textView((if (mine) "나" else "상대") + " · " + timeFmt.format(java.util.Date(b.atMs)), 12f, R.color.dim)
                who.gravity = if (mine) Gravity.END else Gravity.START
                row.addView(who)
                val bubble = textView(
                    buildString {
                        if (b.text.isNotBlank()) append(b.text)
                        if (b.translated.isNotBlank() && b.translated != b.text) {
                            if (isNotEmpty()) append("\n")
                            append(b.translated)
                        }
                    },
                    14.5f, R.color.text, bold = mine
                ).apply {
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    setLineSpacing(0f, 1.18f)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat()
                        if (mine) {
                            setColor(col(R.color.surface_2))
                            setStroke(dp(1), col(R.color.primary))
                        } else {
                            setColor(col(R.color.surface_2))
                            setStroke(dp(1), col(R.color.divider))
                        }
                    }
                }
                row.addView(bubble, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(3)
                })
                list.addView(row)
            }
        }
        val scroll = ScrollView(this).apply { addView(list) }
        AlertDialog.Builder(this)
            .setTitle("📜 대화 기록 (최근 20턴 · 세션을 끝내면 지워집니다)")
            .setView(scroll)
            .setPositiveButton("닫기", null)
            .show()
    }
}

/** 모델 ID 표시용 짧은 이름 */
object GeminiModelLabel {
    fun of(modelId: String?): String = when (com.balni.translator.shared.engine.GeminiModelPolicy.normalize(modelId)) {
        com.balni.translator.shared.engine.GeminiModelPolicy.DEFAULT_MODEL -> "Gemini 3.5 Flash-Lite"
        com.balni.translator.shared.engine.GeminiModelPolicy.QUALITY_MODEL -> "Gemini 3.8 Flash"
        else -> com.balni.translator.shared.engine.GeminiModelPolicy.normalize(modelId)
    }
}
