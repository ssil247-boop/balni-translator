package com.balni.translator.phone

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PersistableBundle
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.update.ReleaseInfo
import com.balni.translator.shared.update.UpdatePolicy
import java.util.Locale

/**
 * Balni 양방향 통역 — 메인 우측 상단 ⚙️ 드롭다운에서 고른 설정 화면 하나를 여는 창.
 * AndroidManifest.xml 에 `.SettingsActivity` 로 등록(계약 테스트로 확인).
 *
 *  · PANEL_CAPTION : ⚙️ 통역 설정 — 마이크 경로 3종 · 글자 크기 · TTS(기본 OFF) · 자동 감지 · 모델 ID · 안경 연결 · 자동 펌업 · 고지 다시 보기 · 크래시 기록
 *  · PANEL_API     : 🔑 API 입력 — Gemini API 키 입력 + 👁️ 보기/🙈 숨기기 + 📋 복사(민감 클립보드) · onPause 자동 가림 · 무료 한도/약관 고지
 *  · PANEL_UPDATE  : 🔄 펌업 (업데이트) — 버전 · 자동 펌업 ON/OFF(기본 ON) · 폰 업데이트 · 지금 안경 펌업 보내기 (4자리 비밀번호 게이트)
 *  · PANEL_SUPPORT : ☕ 후원하기 — 카카오페이 커피 한 잔 후원(1,000원 / 2,000원)
 *
 * **뒤로가기 → 앱 종료가 아니라 ⚙️ 드롭다운 복귀** (`OnBackPressedCallback`, Android API 36 대응):
 *   RESULT_OK 로 닫으면 MainActivity 가 ⚙️ 팝업을 다시 띄운다.
 */
class SettingsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PANEL = "panel"
        const val PANEL_CAPTION = UiPolicy.PANEL_CAPTION
        const val PANEL_API = UiPolicy.PANEL_API
        const val PANEL_UPDATE = UiPolicy.PANEL_UPDATE
        const val PANEL_SUPPORT = UiPolicy.PANEL_SUPPORT

        fun intent(context: Context, panel: String): Intent =
            Intent(context, SettingsActivity::class.java).putExtra(EXTRA_PANEL, panel)
    }

    private lateinit var root: LinearLayout
    private lateinit var tvTitle: TextView
    private lateinit var content: LinearLayout
    private var panel: String = PANEL_CAPTION

    // ── ⚙️ 통역 설정 ────────────────────────────────────────────────
    private val micButtons = LinkedHashMap<MicPath, Button>()
    private lateinit var tvMicNote: TextView
    private val fontButtons = LinkedHashMap<String, Button>()
    private lateinit var swTts: Switch
    private lateinit var swAutoDetect: Switch
    private lateinit var etModelId: EditText
    private lateinit var tvModelNote: TextView
    private lateinit var swGlassesLink: Switch
    private lateinit var swAutoPush: Switch
    private lateinit var tvAutoPushState: TextView
    private lateinit var tvCrashSummary: TextView

    // ── 🔑 API 입력 ─────────────────────────────────────────────────
    private lateinit var tvKeyMask: TextView
    private lateinit var etApiKey: EditText
    private lateinit var btnToggleApiKey: Button
    private lateinit var btnCopyApiKey: Button
    private lateinit var btnSaveApi: Button
    private lateinit var tvApiSaved: TextView
    private lateinit var tvKeyWarning: TextView
    private lateinit var tvApiNotes: TextView
    private var apiKeyVisible: Boolean = ApiKeyFieldPolicy.DEFAULT_VISIBLE

    // ── 🔄 펌업 ─────────────────────────────────────────────────────
    private lateinit var tvVersion: TextView
    private lateinit var swUpdateAutoPush: Switch
    private lateinit var tvUpdateStatus: TextView
    private lateinit var btnPhoneUpdate: Button
    private lateinit var btnPushGlasses: Button
    private var lastRemote: ReleaseInfo? = null

    // ── ☕ 후원하기 ──────────────────────────────────────────────────
    private lateinit var tvDonateLink: TextView

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            returnToMenu()
        }
    }

    /** 하위 설정 화면에서 뒤로가기 → ⚙️ 드롭다운 복귀 */
    private fun returnToMenu() {
        setResult(RESULT_OK)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TranslatorRuntime.init(this)
        panel = intent.getStringExtra(EXTRA_PANEL) ?: PANEL_CAPTION
        if (UiPolicy.menuRow(panel) == null) panel = PANEL_CAPTION
        setContentView(buildShell())
        onBackPressedDispatcher.addCallback(this, backCallback)
        bindViews()
        // API 키 보기/복사 버튼은 bindViews() 완료 후에만 연결한다 (v6.0 etOpinetKey 순서 크래시 재발 금지)
        wireApiKeyRevealAndCopy()
        wireEvents()
        applyEdgeInsets()
        showPanel()
    }

    override fun onResume() {
        super.onResume()
        refreshAll()
        if (panel == PANEL_UPDATE) checkForUpdate(force = false)
    }

    override fun onPause() {
        // 화면을 벗어나면 API 키를 다시 가린다 (다른 앱·최근 앱 화면에 평문 노출 방지)
        setApiKeyVisible(false)
        super.onPause()
    }

    // ── 공통 UI 도우미 ───────────────────────────────────────────────

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun col(id: Int): Int = ContextCompat.getColor(this, id)

    private fun textView(text: String, sp: Float, colorId: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sp
            setTextColor(col(colorId))
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(0f, 1.15f)
        }

    private fun sectionTitle(text: String): TextView = textView(text, 17f, R.color.text, true).apply {
        setPadding(0, dp(4), 0, dp(6))
    }

    private fun label(text: String): TextView = textView(text, 13f, R.color.dim).apply {
        setPadding(0, dp(10), 0, dp(2))
    }

    private fun note(text: String): TextView = textView(text, 12f, R.color.dim).apply {
        setPadding(0, dp(6), 0, 0)
    }

    private fun newCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(col(R.color.surface))
            setStroke(dp(1), col(R.color.divider))
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(12)
        layoutParams = lp
    }

    private fun newButton(label: String, primary: Boolean = false, danger: Boolean = false, small: Boolean = false): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            stateListAnimator = null
            minHeight = 0
            minimumHeight = 0
            textSize = if (small) 12.5f else 14f
            setPadding(dp(10), dp(if (small) 8 else 12), dp(10), dp(if (small) 8 else 12))
            styleButton(this, primary, danger)
        }

    private fun styleButton(b: Button, primary: Boolean, danger: Boolean = false) {
        b.background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            if (primary || danger) setColor(col(if (danger) R.color.stop else R.color.primary))
            else { setColor(col(R.color.surface_2)); setStroke(dp(1), col(R.color.primary_dark)) }
        }
        b.setTextColor(if (primary || danger) (if (danger) Color.WHITE else col(R.color.on_primary)) else col(R.color.primary))
    }

    private fun styleChip(b: Button, selected: Boolean) {
        styleButton(b, primary = selected)
    }

    private fun makeChip(text: String): Button = newButton(text, primary = false, small = true).apply {
        textSize = 13f
        setPadding(dp(6), dp(10), dp(6), dp(10))
    }

    private fun chipRow(buttons: List<Button>): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        buttons.forEachIndexed { i, b ->
            addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = if (i == 0) 0 else dp(6)
            })
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(4)
        layoutParams = lp
    }

    private fun switchRow(labelView: TextView, sw: Switch): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(8), 0, 0)
        addView(labelView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun newSwitch(id: Int): Switch = Switch(this).apply {
        this.id = id
        setTextColor(col(R.color.text))
        setOnCheckedChangeListener(null)
    }

    private fun newEditText(hint: String, singleLine: Boolean = true): EditText = EditText(this).apply {
        this.hint = hint
        textSize = 14f
        setTextColor(col(R.color.text))
        setHintTextColor(col(R.color.dim))
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(col(R.color.input_bg))
            setStroke(dp(1), col(R.color.divider))
        }
        setPadding(dp(12), dp(10), dp(12), dp(10))
        inputType = InputType.TYPE_CLASS_TEXT
        if (singleLine) setSingleLine(true) else maxLines = 2
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(4)
        layoutParams = lp
    }

    // ── 껍데기(헤더 + 스크롤) ────────────────────────────────────────

    private fun buildShell(): View {
        root = LinearLayout(this).apply {
            id = R.id.settingsRoot
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(col(R.color.bg))
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6))
        }
        val back = ImageButton(this).apply {
            id = R.id.settingsBack
            setImageResource(R.drawable.ic_arrow_back)
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.bg_icon_button)
            contentDescription = "뒤로 (⚙️ 메뉴로)"
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { returnToMenu() }
        }
        header.addView(back, LinearLayout.LayoutParams(dp(40), dp(40)))
        tvTitle = textView("", 19f, R.color.text, true).apply {
            id = R.id.settingsTitle
            setPadding(dp(10), 0, 0, 0)
        }
        header.addView(tvTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(header)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(20))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun applyEdgeInsets() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val p = EdgeInsetPolicy.padding(bars.top, bars.bottom, bars.left, bars.right, ime.bottom)
            v.setPadding(dp(16) + p.left, dp(12) + p.top, dp(16) + p.right, dp(12) + p.bottom)
            insets
        }
    }

    // ── bindViews(): 패널 화면의 모든 뷰를 만들고 참조를 잡는다 ─────────

    private fun bindViews() {
        content.removeAllViews()
        when (panel) {
            PANEL_CAPTION -> bindCaptionPanel()
            PANEL_API -> bindApiPanel()
            PANEL_UPDATE -> bindUpdatePanel()
            PANEL_SUPPORT -> bindSupportPanel()
        }
        tvTitle.text = "${UiPolicy.menuRow(panel)?.emoji ?: ""} ${UiPolicy.panelTitle(panel)}".trim()
    }

    private fun bindCaptionPanel() {
        // ① 마이크 경로 3종
        val micCard = newCard()
        micCard.addView(sectionTitle("마이크 경로"))
        for (p in MicPath.all()) {
            val b = makeChip(p.chip)
            b.id = when (p) {
                MicPath.GLASSES -> R.id.micChipGlasses
                MicPath.PHONE -> R.id.micChipPhone
                MicPath.HFP -> R.id.micChipHfp
            }
            micButtons[p] = b
        }
        micCard.addView(chipRow(micButtons.values.toList()))
        tvMicNote = note("")
        tvMicNote.id = R.id.tvMicNote
        micCard.addView(tvMicNote)
        micCard.addView(note("안경 직접 녹음은 실기기 미확인 항목입니다(안경 마이크 권한·배터리). 문제가 있으면 폰 마이크(기본)로 바꾸세요."))
        content.addView(micCard)

        // ② 화면 표시 · 소리
        val displayCard = newCard()
        displayCard.addView(sectionTitle("안경 화면 · 소리"))
        fontButtons["small"] = makeChip("작게 24px")
        fontButtons["small"]!!.id = R.id.fontChipSmall
        fontButtons["medium"] = makeChip("기본 30px")
        fontButtons["medium"]!!.id = R.id.fontChipMedium
        displayCard.addView(label("글자 크기 (긴급·장문은 자동으로 24px 3줄)"))
        displayCard.addView(chipRow(fontButtons.values.toList()))
        swTts = newSwitch(R.id.swTts).apply { text = "TTS 켜기 (기본 OFF)" }
        displayCard.addView(switchRow(textView("TTS (한국어 번역 읽어 주기)", 14f, R.color.text), swTts))
        displayCard.addView(note("TTS 는 기본 OFF 입니다. 켜면 재생 중 마이크를 잠그고, 끝난 뒤 300ms 쿨다운을 둡니다. 통화 중에는 TTS·마이크 모두 차단됩니다."))
        displayCard.addView(note(UiPolicy.hudNote()))
        content.addView(displayCard)

        // ③ 언어 · 모델
        val modelCard = newCard()
        modelCard.addView(sectionTitle("언어 · 모델"))
        swAutoDetect = newSwitch(R.id.swAutoDetect).apply { text = "자동 감지 (참고용)" }
        modelCard.addView(switchRow(textView("상대 언어 자동 감지", 14f, R.color.text), swAutoDetect))
        modelCard.addView(note("방향은 자동 감지가 아니라 턴(나/상대)으로만 정합니다 — 외국인이 한국어로 짧게 답해도 방향이 뒤집히지 않습니다. 자동 감지는 뱃지 참고용입니다."))
        modelCard.addView(label("Gemini 모델 ID"))
        etModelId = newEditText("gemini-3.5-flash-lite").apply { id = R.id.etModelId }
        modelCard.addView(etModelId)
        val btnModel = newButton("모델 ID 저장", primary = true, small = true).apply {
            id = R.id.btnSaveModel
            setOnClickListener {
                val resolved = SettingsPolicy.resolveModelId(etModelId.text?.toString().orEmpty())
                TranslatorRuntime.prefs.modelId = resolved
                etModelId.setText(resolved)
                refreshModelNote()
                Toast.makeText(this@SettingsActivity, "모델 ID: $resolved", Toast.LENGTH_SHORT).show()
            }
        }
        modelCard.addView(btnModel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        tvModelNote = note("")
        tvModelNote.id = R.id.tvModelNote
        modelCard.addView(tvModelNote)
        modelCard.addView(note("기본 gemini-3.5-flash-lite (무료 하루 약 500회). 2026-12-01 종료된 gemini-2.5-flash / pro 는 저장 단계에서 자동으로 기본값으로 바뀝니다."))
        content.addView(modelCard)

        // ④ 안경 연결 · 자동 펌업
        val linkCard = newCard()
        linkCard.addView(sectionTitle("안경 연결 · 펌업"))
        swGlassesLink = newSwitch(R.id.swGlassesLink).apply { text = "안경 연결" }
        linkCard.addView(switchRow(textView("안경 연결 (블루투스 SPP)", 14f, R.color.text), swGlassesLink))
        swAutoPush = newSwitch(R.id.swAutoPush).apply { text = "자동 펌업" }
        linkCard.addView(switchRow(textView("자동 펌업 ON/OFF", 14f, R.color.text), swAutoPush))
        tvAutoPushState = note("")
        tvAutoPushState.id = R.id.tvAutoPushState
        linkCard.addView(tvAutoPushState)
        linkCard.addView(note("자동 펌업은 안경이 연결되면 이미 받아 둔 안경 APK 만 보냅니다. 새 APK 내려받기는 🔄 펌업 화면의 4자리 비밀번호 게이트를 거칩니다."))
        content.addView(linkCard)

        // ⑤ 고지 · 안전
        val etcCard = newCard()
        etcCard.addView(sectionTitle("안내 · 안전"))
        etcCard.addView(newButton(UiPolicy.ONBOARDING_TITLE + " 다시 보기", small = true).apply {
            id = R.id.btnOnboardingAgain
            setOnClickListener { showNoticeDialog() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        tvCrashSummary = note("")
        tvCrashSummary.id = R.id.tvCrashSummary
        etcCard.addView(tvCrashSummary)
        etcCard.addView(newButton("자가 크래시 기록 지우기", small = true).apply {
            id = R.id.btnCrashClear
            setOnClickListener {
                CrashRecorder.clear(this@SettingsActivity)
                refreshCrashSummary()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        etcCard.addView(note(UiPolicy.privacyNote()))
        etcCard.addView(note(UiPolicy.benchmarkNote()))
        content.addView(etcCard)
    }

    private fun bindApiPanel() {
        val card = newCard()
        card.addView(sectionTitle("Gemini API 키"))
        tvKeyMask = textView("", 13f, R.color.dim).apply {
            id = R.id.tvKeyMask
            setPadding(0, 0, 0, dp(6))
        }
        card.addView(tvKeyMask)
        etApiKey = newEditText("Gemini API 키 (AIza…)").apply {
            id = R.id.etApiKey
            inputType = ApiKeyFieldPolicy.inputType(false)
            transformationMethod = PasswordTransformationMethod.getInstance()
            setSingleLine(true)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        card.addView(etApiKey)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        btnToggleApiKey = newButton(ApiKeyFieldPolicy.BUTTON_SHOW, small = true).apply { id = R.id.btnToggleApiKey }
        btnCopyApiKey = newButton(ApiKeyFieldPolicy.BUTTON_COPY, small = true).apply { id = R.id.btnCopyApiKey }
        row.addView(btnToggleApiKey, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        row.addView(btnCopyApiKey, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(row)
        btnSaveApi = newButton("API 키 저장", primary = true).apply {
            id = R.id.btnSaveApi
            setOnClickListener {
                val raw = etApiKey.text?.toString().orEmpty()
                TranslatorRuntime.prefs.geminiApiKey = SettingsPolicy.normalizeApiKey(raw)
                setApiKeyVisible(false)
                refreshApi()
                tvApiSaved.text = SettingsPolicy.savedText(SettingsPolicy.apiSaveMessage(raw))
            }
        }
        card.addView(btnSaveApi, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        tvApiSaved = textView("", 12.5f, R.color.primary, true).apply {
            id = R.id.tvApiSaved
            setPadding(0, dp(6), 0, 0)
        }
        card.addView(tvApiSaved)
        tvKeyWarning = textView("", 12f, R.color.warn_text).apply {
            id = R.id.tvKeyWarning
            setPadding(0, dp(6), 0, 0)
        }
        card.addView(tvKeyWarning)
        content.addView(card)

        val noteCard = newCard()
        noteCard.addView(sectionTitle("무료 한도 · 약관 고지"))
        tvApiNotes = note("")
        tvApiNotes.id = R.id.tvApiNotes
        noteCard.addView(tvApiNotes)
        noteCard.addView(note("발급처: Google AI Studio (https://aistudio.google.com/apikey)"))
        noteCard.addView(note(ApiKeyFieldPolicy.note()))
        noteCard.addView(note("키는 x-goog-api-key 헤더로만 전송하며 URL 쿼리에 넣지 않습니다. 앱·저장소·로그에 키를 남기지 않습니다."))
        content.addView(noteCard)
    }

    private fun bindUpdatePanel() {
        val card = newCard()
        card.addView(sectionTitle("업데이트"))
        tvVersion = textView("", 14f, R.color.text, true).apply {
            id = R.id.tvVersion
            setPadding(0, 0, 0, dp(6))
        }
        card.addView(tvVersion)
        swUpdateAutoPush = newSwitch(R.id.swUpdateAutoPush).apply { text = "자동 펌업" }
        card.addView(switchRow(textView("자동 펌업 ON/OFF (기본 ON)", 14f, R.color.text), swUpdateAutoPush))
        tvUpdateStatus = note("")
        tvUpdateStatus.id = R.id.tvUpdateStatus
        card.addView(tvUpdateStatus)
        val btnCheck = newButton("최신 버전 확인", small = true).apply {
            id = R.id.btnCheckUpdate
            setOnClickListener { checkForUpdate(force = true) }
        }
        card.addView(btnCheck, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        btnPhoneUpdate = newButton("폰 업데이트 (비밀번호 필요)", primary = true).apply {
            id = R.id.btnPhoneUpdate
            setOnClickListener {
                UpdatePasswordGate.prompt(this@SettingsActivity) { startPhoneUpdate() }
            }
        }
        card.addView(btnPhoneUpdate, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        btnPushGlasses = newButton("지금 안경 펌업 보내기 (비밀번호 필요)").apply {
            id = R.id.btnPushGlasses
            setOnClickListener {
                UpdatePasswordGate.prompt(this@SettingsActivity) { startGlassesPush() }
            }
        }
        card.addView(btnPushGlasses, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        card.addView(note("• 폰·안경 APK 는 GitHub 공개 릴리스 `apk-latest` 에서 내려받고 SHA-256 으로 대조한 뒤에만 설치합니다."))
        card.addView(note("• 새 APK 내려받기에는 4자리 펌업 비밀번호가 필요합니다. 비밀번호는 •••• 로만 표시되며 보기·복사 기능이 없습니다."))
        card.addView(note("• 안경 앱은 폰이 블루투스 SPP 로 보내고, 안경 화면에서 설치를 확인합니다."))
        card.addView(note("• 자동 펌업은 이미 내려받아 둔 안경 APK 만 자동으로 보냅니다."))
        content.addView(card)
    }

    private fun bindSupportPanel() {
        val card = newCard()
        card.addView(sectionTitle(DonationPolicy.TITLE))
        card.addView(note("Balni 앱을 써 주셔서 감사합니다. 커피 한 잔으로 응원해 주세요."))
        card.addView(newButton(DonationPolicy.BUTTON_TEXT, primary = true).apply {
            id = R.id.btnDonate
            setOnClickListener { showDonateDialog() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        tvDonateLink = note("")
        tvDonateLink.id = R.id.tvDonateLink
        card.addView(tvDonateLink)
        card.addView(newButton("후원 링크 변경", small = true).apply {
            id = R.id.btnDonateLink
            setOnClickListener { showDonateLinkDialog() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        content.addView(card)
    }

    // ── wireApiKeyRevealAndCopy(): bindViews() 후 API 키 보기/복사 연결 ─

    private fun wireApiKeyRevealAndCopy() {
        if (panel != PANEL_API) return
        btnToggleApiKey.setOnClickListener {
            setApiKeyVisible(ApiKeyFieldPolicy.nextVisible(apiKeyVisible))
        }
        btnCopyApiKey.setOnClickListener {
            val value = ApiKeyFieldPolicy.copyValue(etApiKey.text?.toString())
            if (value == null) {
                Toast.makeText(this, ApiKeyFieldPolicy.NOTHING_TO_COPY_MESSAGE, Toast.LENGTH_SHORT).show()
            } else {
                copySensitiveToClipboard(value)
                Toast.makeText(this, ApiKeyFieldPolicy.copyMessage(value), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setApiKeyVisible(visible: Boolean) {
        apiKeyVisible = visible
        if (panel != PANEL_API || !::etApiKey.isInitialized) return
        val text = etApiKey.text?.toString().orEmpty()
        val start = etApiKey.selectionStart.coerceAtLeast(0)
        etApiKey.inputType = InputType.TYPE_CLASS_TEXT or
            if (visible) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
        etApiKey.transformationMethod = if (visible) null else PasswordTransformationMethod.getInstance()
        etApiKey.setText(text)
        try { etApiKey.setSelection(start.coerceAtMost(text.length)) } catch (_: Exception) {}
        btnToggleApiKey.text = ApiKeyFieldPolicy.toggleLabel(visible)
    }

    private fun copySensitiveToClipboard(value: String) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = ClipData.newPlainText(ApiKeyFieldPolicy.CLIP_LABEL, value)
            try {
                val extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                clip.description.extras = extras
            } catch (_: Exception) {}
            cm?.setPrimaryClip(clip)
        } catch (e: Exception) {
            Toast.makeText(this, "복사하지 못했습니다", Toast.LENGTH_SHORT).show()
        }
    }

    // ── wireEvents(): 그 밖의 버튼·스위치 연결 ─────────────────────────

    private fun wireEvents() {
        when (panel) {
            PANEL_CAPTION -> {
                for ((path, b) in micButtons) {
                    b.setOnClickListener {
                        TranslatorRuntime.prefs.micPath = path
                        if (TranslatorRuntime.sessionActive) {
                            // 세션 중이면 마이크 경로를 바꾸기 위해 서비스를 다시 시작
                            TranslatorService.stopSession(this)
                            TranslatorService.startSession(this)
                        }
                        TranslatorRuntime.updateGlassesMicRequest()
                        refreshCaption()
                    }
                }
                for ((key, b) in fontButtons) {
                    b.setOnClickListener {
                        TranslatorRuntime.prefs.fontSizeKey = key
                        refreshCaption()
                    }
                }
                swTts.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.ttsOn = checked
                    if (!checked) TranslatorService.instance?.stopServiceTts()
                }
                swAutoDetect.setOnCheckedChangeListener { _, checked -> TranslatorRuntime.prefs.autoDetect = checked }
                swGlassesLink.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.glassesLinkOn = checked
                    if (checked) TranslatorRuntime.startLink() else TranslatorRuntime.stopLink()
                }
                swAutoPush.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.autoPushGlasses = checked
                    tvAutoPushState.text = UiPolicy.autoPushNote(checked)
                }
            }
            PANEL_UPDATE -> {
                swUpdateAutoPush.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.autoPushGlasses = checked
                    if (::swAutoPush.isInitialized) swAutoPush.isChecked = checked
                }
            }
        }
    }

    // ── 패널 표시 · 새로고침 ──────────────────────────────────────────

    private fun showPanel() {
        tvTitle.text = "${UiPolicy.menuRow(panel)?.emoji ?: ""} ${UiPolicy.panelTitle(panel)}".trim()
        refreshAll()
    }

    private fun refreshAll() {
        when (panel) {
            PANEL_CAPTION -> refreshCaption()
            PANEL_API -> refreshApi()
            PANEL_UPDATE -> refreshUpdate()
            PANEL_SUPPORT -> refreshSupport()
        }
    }

    private fun refreshCaption() {
        val prefs = TranslatorRuntime.prefs
        for ((path, b) in micButtons) styleChip(b, path == prefs.micPath)
        tvMicNote.text = prefs.micPath.note + if (prefs.micPath.warning.isNotBlank()) "\n${prefs.micPath.warning}" else ""
        tvMicNote.setTextColor(col(if (prefs.micPath == MicPath.HFP) R.color.warn_text else R.color.dim))
        for ((key, b) in fontButtons) styleChip(b, key == prefs.fontSizeKey)
        swTts.isChecked = prefs.ttsOn
        swAutoDetect.isChecked = prefs.autoDetect
        if (etModelId.text.isNullOrBlank()) etModelId.setText(prefs.modelId)
        refreshModelNote()
        swGlassesLink.isChecked = prefs.glassesLinkOn
        swAutoPush.isChecked = prefs.autoPushGlasses
        tvAutoPushState.text = UiPolicy.autoPushNote(prefs.autoPushGlasses)
        refreshCrashSummary()
    }

    private fun refreshModelNote() {
        val typed = etModelId.text?.toString().orEmpty().ifBlank { TranslatorRuntime.prefs.modelId }
        tvModelNote.text = SettingsPolicy.modelNote(typed) + " · 하루 무료 약 ${GeminiModelPolicy.freeRpdLimit(typed)}회"
    }

    private fun refreshCrashSummary() {
        tvCrashSummary.text = "자가 크래시 기록: ${CrashRecorder.summary(this)}"
    }

    private fun refreshApi() {
        val key = TranslatorRuntime.prefs.geminiApiKey
        tvKeyMask.text = "저장 상태: ${SettingsPolicy.maskKey(key)}"
        if (etApiKey.text.isNullOrEmpty() && key.isNotBlank()) etApiKey.setText(key)
        tvKeyWarning.text = SettingsPolicy.keyFormatWarning(etApiKey.text?.toString().orEmpty()).orEmpty()
        tvKeyWarning.visibility = if (tvKeyWarning.text.isBlank()) View.GONE else View.VISIBLE
        tvApiNotes.text = SettingsPolicy.apiNotes(TranslatorRuntime.prefs.modelId).joinToString("\n• ", prefix = "• ")
        btnToggleApiKey.text = ApiKeyFieldPolicy.toggleLabel(apiKeyVisible)
        btnCopyApiKey.text = ApiKeyFieldPolicy.BUTTON_COPY
        tvApiSaved.text = ""
    }

    private fun refreshUpdate() {
        val prefs = TranslatorRuntime.prefs
        tvVersion.text = "폰 앱 v${BuildConfig.VERSION_NAME} (versionCode ${BuildConfig.VERSION_CODE}) · 안경 ${UpdatePolicy.glassesVersionText(prefs.glassesVersionCode, prefs.glassesVersionName)}"
        swUpdateAutoPush.isChecked = prefs.autoPushGlasses
        if (tvUpdateStatus.text.isNullOrBlank()) tvUpdateStatus.text = "최신 버전을 확인하려면 [최신 버전 확인]을 누르세요"
    }

    private fun refreshSupport() {
        tvDonateLink.text = DonationPolicy.linkSummary(TranslatorRuntime.prefs.donateLink)
    }

    // ── 펌업 동작 ────────────────────────────────────────────────────

    private fun checkForUpdate(force: Boolean) {
        val um = UpdateManager(this, TranslatorRuntime.prefs)
        tvUpdateStatus.text = "업데이트 확인 중…"
        um.checkAsync(force = force) { check ->
            val remote = check.remote
            lastRemote = remote
            val prefs = TranslatorRuntime.prefs
            tvUpdateStatus.text = if (!check.ok) check.message else UpdatePolicy.phoneStatusText(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME, remote)
            if (remote != null) {
                btnPhoneUpdate.text = if (UpdatePolicy.isNewer(remote.versionCode, BuildConfig.VERSION_CODE)) "폰 업데이트 v${remote.versionName} (비밀번호 필요)" else "폰 최신 버전 (다시 받기 · 비밀번호 필요)"
                btnPushGlasses.text = if (remote.glassesApk != null) "지금 안경 펌업 보내기 v${remote.versionName} (비밀번호 필요)" else "지금 안경 펌업 보내기 (비밀번호 필요)"
                if (prefs.autoPushGlasses && UpdatePolicy.glassesVersionCodeOk(prefs.glassesVersionCode) && UpdatePolicy.isNewer(remote.versionCode, prefs.glassesVersionCode)) {
                    tvUpdateStatus.text = "${tvUpdateStatus.text} · 안경 새 버전 있음"
                }
            }
        }
    }

    private fun startPhoneUpdate() {
        val remote = lastRemote
        val um = UpdateManager(this, TranslatorRuntime.prefs)
        if (remote == null) {
            checkForUpdate(force = true)
            Toast.makeText(this, "먼저 [최신 버전 확인]을 눌러 주세요", Toast.LENGTH_SHORT).show()
            return
        }
        val asset = remote.phoneApk ?: run {
            Toast.makeText(this, "릴리스에 폰 APK 가 없습니다", Toast.LENGTH_SHORT).show()
            return
        }
        tvUpdateStatus.text = "폰 APK 내려받는 중…"
        um.downloadAsync(asset, remote.versionCode, onProgress = { sent, total ->
            runOnUiThread { tvUpdateStatus.text = UpdatePolicy.downloadProgressText(sent, total) }
        }) { dl ->
            if (!dl.ok || dl.file == null) {
                tvUpdateStatus.text = "폰 업데이트 실패: ${dl.message}"
                return@downloadAsync
            }
            val err = um.install(dl.file)
            tvUpdateStatus.text = err ?: "설치 화면을 열었습니다 — 설치를 확인해 주세요"
            if (err != null && err.contains("출처를 알 수 없는")) um.openInstallPermissionSettings()
        }
    }

    private fun startGlassesPush() {
        val remote = lastRemote
        val um = UpdateManager(this, TranslatorRuntime.prefs)
        if (remote == null) {
            checkForUpdate(force = true)
            Toast.makeText(this, "먼저 [최신 버전 확인]을 눌러 주세요", Toast.LENGTH_SHORT).show()
            return
        }
        if (TranslatorRuntime.linkClientCount() <= 0) {
            Toast.makeText(this, "안경이 연결되어 있지 않습니다 — 안경 앱을 켜고 다시 시도하세요", Toast.LENGTH_SHORT).show()
            return
        }
        val asset = remote.glassesApk ?: run {
            Toast.makeText(this, "릴리스에 안경 APK 가 없습니다", Toast.LENGTH_SHORT).show()
            return
        }
        val cached = um.cachedApk(asset.name, remote.versionCode)
        if (cached != null) {
            TranslatorRuntime.notice = UpdatePolicy.transferProgressText(0, 1)
            TranslatorService.pushGlassesApk(this, cached, remote)
            tvUpdateStatus.text = "안경 앱 전송을 시작했습니다"
            return
        }
        tvUpdateStatus.text = "안경 APK 내려받는 중…"
        um.downloadAsync(asset, remote.versionCode, onProgress = { sent, total ->
            runOnUiThread { tvUpdateStatus.text = UpdatePolicy.downloadProgressText(sent, total) }
        }) { dl ->
            if (!dl.ok || dl.file == null) {
                tvUpdateStatus.text = "안경 펌업 실패: ${dl.message}"
                return@downloadAsync
            }
            TranslatorService.pushGlassesApk(this, dl.file, remote)
            tvUpdateStatus.text = "안경 앱 전송을 시작했습니다"
        }
    }

    // ── 후원 ─────────────────────────────────────────────────────────

    private fun showDonateDialog() {
        val labels = DonationPolicy.choiceLabels().toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(DonationPolicy.TITLE)
            .setItems(labels) { _, which ->
                val amount = DonationPolicy.AMOUNTS[which]
                openDonateLink(DonationPolicy.resolveLink(TranslatorRuntime.prefs.donateLink), amount)
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun openDonateLink(link: String, amount: Int) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            Toast.makeText(this, DonationPolicy.confirmMessage(amount), Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "후원 링크를 열지 못했습니다: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showDonateLinkDialog() {
        val input = newEditText("https://… (비우면 기본 카카오페이 링크)")
        input.setText(TranslatorRuntime.prefs.donateLink)
        val pad = dp(16)
        val wrap = LinearLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        AlertDialog.Builder(this)
            .setTitle("후원 링크 변경")
            .setMessage("기본값은 Balni 카카오페이 송금 링크입니다. 이 휴대폰에만 저장됩니다.")
            .setView(wrap)
            .setPositiveButton("저장") { _, _ ->
                TranslatorRuntime.prefs.donateLink = input.text?.toString().orEmpty()
                refreshSupport()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ── 첫 실행 고지 다시 보기 ───────────────────────────────────────

    private fun showNoticeDialog() {
        val msg = UiPolicy.ONBOARDING_NOTICES.joinToString("\n\n") + "\n\n" + UiPolicy.benchmarkNote()
        AlertDialog.Builder(this)
            .setTitle(UiPolicy.ONBOARDING_TITLE)
            .setMessage(msg)
            .setPositiveButton("확인", null)
            .show()
    }
}
