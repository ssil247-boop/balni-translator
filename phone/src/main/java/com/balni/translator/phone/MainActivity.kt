package com.balni.translator.phone

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.TranslationResult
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
    private lateinit var etDirectInput: EditText
    private lateinit var btnSendText: Button
    private lateinit var tvUsage: TextView
    private lateinit var tvUsageWarn: TextView
    private lateinit var btnPartnerCard: Button

    private var popup: PopupWindow? = null
    private var partnerDialog: AlertDialog? = null
    private var partnerRotated = false
    private lateinit var root: LinearLayout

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TranslatorRuntime.init(this)
        setContentView(buildRoot())
        onBackPressedDispatcher.addCallback(this, backCallback)
        applyEdgeInsets()
        refreshUi()
        if (!TranslatorRuntime.prefs.onboardingAccepted) showOnboardingDialog()
        if (TranslatorRuntime.prefs.glassesLinkOn) TranslatorRuntime.startLink()
    }

    override fun onResume() {
        super.onResume()
        TranslatorRuntime.addListener(runtimeListener)
        refreshUi()
    }

    override fun onPause() {
        TranslatorRuntime.removeListener(runtimeListener)
        popup?.dismiss()
        super.onPause()
    }

    override fun onDestroy() {
        partnerDialog?.dismiss()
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
        btnSettings = ImageButton(this).apply {
            id = R.id.btnSettings
            setImageResource(R.drawable.ic_settings)
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_icon_button)
            contentDescription = "설정"
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { showSettingsPopup() }
        }
        header.addView(btnSettings, LinearLayout.LayoutParams(dp(44), dp(44)))
        root.addView(header)

        tvStatus = textView("", 13f, R.color.dim).apply {
            id = R.id.tvStatus
            setPadding(0, dp(4), 0, dp(8))
        }
        root.addView(tvStatus)

        // ② 내용 스크롤
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(16))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ③ 언어 쌍 (한↔영/일/중)
        content.addView(sectionLabel("언어 쌍"))
        val langRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for ((i, code) in UiPolicy.LANG_CHIPS.withIndex()) {
            val b = chipButton(UiPolicy.langChipText(code))
            b.id = when (code) {
                "en" -> R.id.btnLangEn
                "ja" -> R.id.btnLangJa
                else -> R.id.btnLangZh
            }
            b.setOnClickListener {
                TranslatorRuntime.prefs.targetLang = code
                refreshUi()
            }
            langRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = if (i == 0) 0 else dp(6)
            })
            langButtons[code] = b
        }
        content.addView(langRow)
        tvAutoDetect = textView("", 12f, R.color.dim).apply {
            id = R.id.tvAutoDetect
            setPadding(0, dp(6), 0, 0)
        }
        content.addView(tvAutoDetect)

        // ④ 시작/종료
        btnMain = Button(this).apply {
            id = R.id.btnMain
            isAllCaps = false
            stateListAnimator = null
            textSize = 17f
            setTextColor(col(R.color.on_primary))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(col(R.color.primary))
            }
            setOnClickListener {
                if (TranslatorRuntime.sessionActive) TranslatorRuntime.stopSession() else TranslatorRuntime.startSession()
                refreshUi()
            }
        }
        content.addView(btnMain, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)).apply {
            topMargin = dp(14)
        })

        // ⑤ 나/상대 턴 버튼
        val turnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnMe = turnButton()
        btnMe.id = R.id.btnMe
        btnMe.setOnClickListener { TranslatorRuntime.chooseMe(); refreshUi() }
        btnMe.setOnLongClickListener { TranslatorRuntime.chooseOther(); refreshUi(); true }
        btnOther = turnButton()
        btnOther.id = R.id.btnOther
        btnOther.setOnClickListener { TranslatorRuntime.chooseOther(); refreshUi() }
        btnOther.setOnLongClickListener { TranslatorRuntime.chooseOther(); refreshUi(); true }
        turnRow.addView(btnMe, LinearLayout.LayoutParams(0, dp(58), 1f).apply { marginEnd = dp(4) })
        turnRow.addView(btnOther, LinearLayout.LayoutParams(0, dp(58), 1f).apply { marginStart = dp(4) })
        content.addView(turnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        tvTurnHint = textView(UiPolicy.TURN_HINT, 12f, R.color.dim).apply {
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
        tvBadge = textView("", 12f, R.color.primary, bold = true).apply {
            id = R.id.tvBadge
        }
        card.addView(tvBadge)
        tvMainResult = textView("", 24f, R.color.text, bold = true).apply {
            id = R.id.tvMainResult
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(0f, 1.12f)
        }
        card.addView(tvMainResult)
        tvOriginal = textView("", 15f, R.color.dim).apply {
            id = R.id.tvOriginal
            setPadding(0, dp(6), 0, 0)
        }
        card.addView(tvOriginal)
        tvPron = textView("", 16f, R.color.primary).apply {
            id = R.id.tvPron
            setPadding(0, dp(4), 0, 0)
        }
        card.addView(tvPron)
        tvStrip = textView("", 15f, R.color.hud_green, bold = true).apply {
            id = R.id.tvStrip
            setPadding(0, dp(8), 0, 0)
        }
        card.addView(tvStrip)
        tvNotice = textView("", 12f, R.color.warn_text).apply {
            id = R.id.tvNotice
            setPadding(0, dp(6), 0, 0)
        }
        card.addView(tvNotice)

        // 직접 입력(텍스트 모드 — 오프라인/조용한 곳에서도)
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        etDirectInput = EditText(this).apply {
            id = R.id.etDirectInput
            hint = "직접 입력 (텍스트 통역)"
            textSize = 14f
            setTextColor(col(R.color.text))
            setHintTextColor(col(R.color.dim))
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.input_bg))
                setStroke(dp(1), col(R.color.divider))
            }
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        inputRow.addView(etDirectInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnSendText = Button(this).apply {
            id = R.id.btnSendText
            text = "보내기"
            isAllCaps = false
            textSize = 13f
            setTextColor(col(R.color.on_primary))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(col(R.color.primary))
            }
            setOnClickListener {
                val t = etDirectInput.text?.toString().orEmpty().trim()
                if (t.isNotBlank()) {
                    etDirectInput.setText("")
                    TranslatorRuntime.submitText(t)
                    refreshUi()
                }
            }
        }
        inputRow.addView(btnSendText, LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
        card.addView(inputRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })
        content.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        // ⑦ 상대에게 보여주기 카드
        btnPartnerCard = Button(this).apply {
            id = R.id.btnPartnerCard
            text = UiPolicy.PARTNER_CARD_BUTTON
            isAllCaps = false
            textSize = 14f
            setTextColor(col(R.color.primary))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(col(R.color.surface_2))
                setStroke(dp(1), col(R.color.primary_dark))
            }
            setOnClickListener { showPartnerCard() }
        }
        content.addView(btnPartnerCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply {
            topMargin = dp(10)
        })

        // ⑧ 무료 한도 · 원화 비용 미터
        tvUsage = textView("", 13f, R.color.text, bold = true).apply {
            id = R.id.tvUsage
            setPadding(0, dp(12), 0, 0)
        }
        content.addView(tvUsage)
        tvUsageWarn = textView("", 12f, R.color.warn_text).apply {
            id = R.id.tvUsageWarn
            setPadding(0, dp(4), 0, 0)
        }
        content.addView(tvUsageWarn)

        content.addView(textView(UiPolicy.hudNote(), 11.5f, R.color.dim).apply {
            setPadding(0, dp(10), 0, 0)
        })

        return root
    }

    private fun sectionLabel(text: String): TextView = textView(text, 13f, R.color.dim).apply {
        setPadding(0, dp(2), 0, dp(4))
    }

    private fun chipButton(label: String): Button = Button(this).apply {
        text = label
        isAllCaps = false
        stateListAnimator = null
        textSize = 14f
        minimumHeight = 0
        minHeight = 0
        setPadding(dp(6), dp(10), dp(6), dp(10))
    }

    private fun turnButton(): Button = Button(this).apply {
        isAllCaps = false
        stateListAnimator = null
        textSize = 15f
        minimumHeight = 0
        minHeight = 0
        setPadding(dp(6), dp(8), dp(6), dp(8))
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

        tvStatus.text = UiPolicy.headerStatus(rt.sessionActive, prefs.glassesLinkOn, rt.linkClientCount(), rt.turnMachine.turn)
        tvStatus.setTextColor(col(if (rt.sessionActive) R.color.primary else R.color.dim))

        for ((code, b) in langButtons) styleChip(b, code == targetLang)
        tvAutoDetect.text = if (prefs.autoDetect) "자동 감지 켜짐 — 방향은 턴(나/상대)으로만 정합니다 · 상대 언어 뱃지 참고용" else "언어: ${UiPolicy.langPairText(targetLang)} · 마이크: ${prefs.micPath.label}"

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
        } else {
            val mine = r.direction == Direction.KO_TO_TARGET
            val engineLabel = when (r.engine) {
                TranslationResult.ENGINE_MLKIT -> "오프라인 ML Kit"
                "gemini" -> GeminiModelLabel.of(r.model)
                else -> r.engine
            }
            tvBadge.text = (if (mine) "내 말 → ${UiPolicy.langLabel(targetLang)}" else "상대 말 → 한국어") + " · $engineLabel"
            tvMainResult.setTextColor(col(R.color.text))
            tvMainResult.text = if (mine) {
                if (r.pronunciationHangul.isNotBlank()) r.pronunciationHangul else r.targetText
            } else {
                r.translationKo
            }
            tvOriginal.text = if (mine) {
                "${r.targetText}\n(내 말: ${r.translationKo})"
            } else {
                r.targetText
            }
            tvOriginal.visibility = if (tvOriginal.text.isNullOrBlank()) View.GONE else View.VISIBLE
            tvPron.text = if (mine && r.pronunciationHangul.isNotBlank()) {
                "한글 발음: ${r.pronunciationHangul} — 소리내어 읽어 주세요 (읽는 동안 마이크 잠금)"
            } else ""
            tvPron.visibility = if (tvPron.text.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        tvStrip.text = rt.stripText.takeIf { it.isNotBlank() }?.let { "핵심: $it" } ?: ""
        tvNotice.text = when {
            rt.lastError.isNotBlank() -> "⚠ ${rt.lastError}"
            rt.notice.isNotBlank() -> "ℹ ${rt.notice}"
            rt.echoGuard.isReadingLocked(now) -> "🔒 읽는 동안 마이크가 잠겼습니다 — 안경 1탭 또는 '상대 말하기'로 재개"
            else -> ""
        }
        tvNotice.visibility = if (tvNotice.text.isNullOrBlank()) View.GONE else View.VISIBLE

        tvUsage.text = rt.usageTracker.badgeText(now, prefs.modelId) + " · ${GeminiModelLabel.of(prefs.modelId)}"
        val warn = rt.usageTracker.warningText(now, prefs.modelId)
        tvUsageWarn.text = warn.ifBlank { UsageMeter.resetNote() }
    }

    // ── ⚙️ 설정 드롭다운 ─────────────────────────────────────────────

    private fun showSettingsPopup() {
        val width = dp(UiPolicy.POPUP_WIDTH_DP)
        val view = layoutInflater.inflate(R.layout.popup_settings_menu, null)
        val pw = PopupWindow(view, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
            elevation = dp(8).toFloat()
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        }
        val ids = listOf(R.id.menuCaption, R.id.menuApi, R.id.menuUpdate, R.id.menuSupport)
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
        val message = UiPolicy.ONBOARDING_NOTICES.joinToString("\n\n")
        AlertDialog.Builder(this)
            .setTitle(UiPolicy.ONBOARDING_TITLE)
            .setMessage(message + "\n\n" + UiPolicy.benchmarkNote())
            .setPositiveButton(UiPolicy.ONBOARDING_ACCEPT) { _, _ ->
                TranslatorRuntime.prefs.onboardingAccepted = true
            }
            .setNegativeButton(UiPolicy.ONBOARDING_LATER, null)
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
        container.addView(textView(korean, 20f, R.color.dim).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.8f))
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
        dialog.show()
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
