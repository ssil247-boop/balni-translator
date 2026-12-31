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
import android.view.WindowManager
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
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.engine.TonePolicy
import com.balni.translator.shared.session.SessionLogExporter
import com.balni.translator.shared.update.ReleaseInfo
import com.balni.translator.shared.update.UpdatePolicy
import java.io.File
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
        const val PANEL_PHRASES = UiPolicy.PANEL_PHRASES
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
    // v1.7.2: 마이크 입력 소스 · 화자 성별 · 출국 전 오프라인 준비
    private val micSourceButtons = LinkedHashMap<com.balni.translator.shared.v172.MicSourceMode, Button>()
    private val genderButtons = LinkedHashMap<String, Button>()
    private val pretripButtons = LinkedHashMap<String, Button>()
    private lateinit var tvPretripStatus: TextView
    private var pretripLang: String = ""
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

    // ── v1.1 톤 · 관계 프로필 · 프라이버시 · 세션 기록 ──────────────────
    private val toneButtons = LinkedHashMap<String, Button>()
    private lateinit var etPartnerName: EditText
    private lateinit var etPartnerRelation: EditText
    private lateinit var etGlossary: EditText
    private lateinit var swOnDeviceOnly: Switch
    private lateinit var swSecureFlag: Switch
    private lateinit var swNightMode: Switch
    private lateinit var swSessionLog: Switch
    private lateinit var tvLogSummary: TextView
    // v1.2: 3초 자동 이어듣기 · 이어폰 전용 TTS · 사용량 보고서
    private lateinit var swAutoContinue: Switch
    private lateinit var swEarbudOnly: Switch
    private lateinit var tvUsageReport: TextView
    // v1.3: 세션 요약 · 자주 쓰는 문장
    private lateinit var tvSummarySetting: TextView
    private lateinit var btnSummarize: Button
    private lateinit var etFavSearch: EditText
    private lateinit var favList: LinearLayout
    private lateinit var tvFavCount: TextView
    private var favQuery: String = ""

    // v1.4: 배터리 절약 + 눈 피로 방지 · 발음 억양 · 듣기 범위 · 무음 대기 · 준비 메모 · 현지어 TTS · 상대 안내 카드
    private lateinit var swEcoMode: Switch
    private lateinit var swPronGuide: Switch
    private lateinit var swPartnerNotice: Switch
    private val listenButtons = LinkedHashMap<String, Button>()
    private val idleButtons = LinkedHashMap<String, Button>()
    private lateinit var etPrepNote: EditText
    private lateinit var tvPrepNoteState: TextView
    private val ttsSpeedButtons = LinkedHashMap<String, Button>()
    private val ttsVoiceButtons = LinkedHashMap<String, Button>()

    // v1.5: 전화 통역 · 데이터 절약 · 기록함 · 야외 · 조용한 곳 · 오프라인 팩 · 일괄 비우기 · 의료 카드 · 프로필 팩
    // v1.8-GEMINI-LIVE-TRANSLATE-WS-01: Gemini Live 동시통역 ON/OFF 토글
    private lateinit var swLiveTranslate: Switch
    // v1.8.6: 이중 세션 프리웜 · 백로그 300ms · 50ms 청크 · 음성 배속 · 내 말 턴 출력
    private lateinit var swDualPrewarm: Switch
    private lateinit var swLowBacklog: Switch
    private lateinit var swFastChunk50: Switch
    private val liveSpeechRateButtons = LinkedHashMap<String, Button>()
    private val mineTurnAudioButtons = LinkedHashMap<String, Button>()
    /** v1.8.7 ④: 안경 녹색 사각형 진단 모드(끄기/진단 줄/검정 비트맵/밝은 패턴) */
    private val hudDiagButtons = LinkedHashMap<String, Button>()
    private lateinit var swCallTranslation: Switch
    private lateinit var swDataSaver: Switch
    private lateinit var swArchive: Switch
    private lateinit var swOutdoor: Switch
    private lateinit var swQuiet: Switch
    private val archiveButtons = LinkedHashMap<Int, Button>()
    private lateinit var etArchiveSearch: EditText
    private lateinit var tvArchiveResult: TextView
    private lateinit var btnOfflinePackSetting: Button
    /** v1.7.1-OFFLINE-PACK-SETTING-BTN-FIX-01: 버튼 아래 상태 안내(받는 중… → 완료/실패) */
    private lateinit var tvOfflinePackStatus: TextView
    private var offlinePackWasBusy: Boolean = false
    private val offlinePackListener: () -> Unit = {
        runOnUiThread { refreshOfflinePackUi() }
    }
    private lateinit var etMedicalBlood: EditText
    private lateinit var etMedicalAllergy: EditText
    private lateinit var etMedicalMeds: EditText
    private lateinit var etMedicalCond: EditText
    private lateinit var etMedicalIns: EditText
    private lateinit var etMedicalContact: EditText
    private lateinit var etProfileLabel: EditText
    private lateinit var etProfileName: EditText
    private lateinit var etProfileAddr: EditText
    private lateinit var etProfileNote: EditText
    private lateinit var profileList: LinearLayout
    private lateinit var tvProfileSummary: TextView
    private var archiveQuery: String = ""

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
    // v1.6-FEEDBACK-EXIT-UPLOAD-01: 음성제보 자동 업로드 토큰(비공개 GitHub)
    private lateinit var etFeedbackToken: EditText
    private lateinit var btnSaveFeedbackToken: Button
    private lateinit var tvFeedbackUploadStatus: TextView
    private lateinit var btnFeedbackUploadNow: Button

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
        if (TranslatorRuntime.prefs.secureFlag) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        panel = intent.getStringExtra(EXTRA_PANEL) ?: PANEL_CAPTION
        if (UiPolicy.menuRow(panel) == null) panel = PANEL_CAPTION
        setContentView(buildShell())
        onBackPressedDispatcher.addCallback(this, backCallback)
        bindViews()
        restoreUnsavedInputs(savedInstanceState)
        // API 키 보기/복사 버튼은 bindViews() 완료 후에만 연결한다 (v6.0 etOpinetKey 순서 크래시 재발 금지)
        wireApiKeyRevealAndCopy()
        wireEvents()
        applyEdgeInsets()
        showPanel()
    }

    override fun onResume() {
        super.onResume()
        // v1.7.1-OFFLINE-PACK-SETTING-BTN-FIX-01: 런타임 알림(notice·offlinePackBusy·offlinePackVisible)을 받는다
        if (panel == PANEL_CAPTION) TranslatorRuntime.addListener(offlinePackListener)
        refreshAll()
        if (panel == PANEL_UPDATE) checkForUpdate(force = false)
    }

    override fun onPause() {
        // v1.7.1-OFFLINE-PACK-SETTING-BTN-FIX-01: 화면을 벗어나면 리스너를 해제한다
        if (panel == PANEL_CAPTION) TranslatorRuntime.removeListener(offlinePackListener)
        // 화면을 벗어나면 API 키를 다시 가린다 (다른 앱·최근 앱 화면에 평문 노출 방지)
        setApiKeyVisible(false)
        super.onPause()
    }

    // v1.2 P2-16: 회전 등으로 화면이 다시 만들어질 때 저장 전 입력을 잃지 않는다(API 키는 저장소에서 다시 읽는다)
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::etModelId.isInitialized) outState.putString("unsaved_model", etModelId.text?.toString())
        if (::etPartnerName.isInitialized) outState.putString("unsaved_partner_name", etPartnerName.text?.toString())
        if (::etPartnerRelation.isInitialized) outState.putString("unsaved_partner_relation", etPartnerRelation.text?.toString())
        if (::etGlossary.isInitialized) outState.putString("unsaved_glossary", etGlossary.text?.toString())
    }

    private fun restoreUnsavedInputs(state: Bundle?) {
        if (state == null) return
        state.getString("unsaved_model")?.let { if (::etModelId.isInitialized && it.isNotBlank()) etModelId.setText(it) }
        state.getString("unsaved_partner_name")?.let { if (::etPartnerName.isInitialized) etPartnerName.setText(it) }
        state.getString("unsaved_partner_relation")?.let { if (::etPartnerRelation.isInitialized) etPartnerRelation.setText(it) }
        state.getString("unsaved_glossary")?.let { if (::etGlossary.isInitialized) etGlossary.setText(it) }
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

    private fun label(text: String): TextView = textView(text, 14f, R.color.dim, true).apply {
        setPadding(0, dp(10), 0, dp(2))
    }

    private fun note(text: String): TextView = textView(text, 13.5f, R.color.dim).apply {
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
            textSize = if (small) 13.5f else 15f
            setPadding(dp(10), dp(if (small) 10 else 13), dp(10), dp(if (small) 10 else 13))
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
        textSize = 14f
        minHeight = dp(48)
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
        textSize = 15f
        setTextColor(col(R.color.text))
        setHintTextColor(col(R.color.dim))
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(col(R.color.input_bg))
            setStroke(dp(1), col(R.color.divider))
        }
        setPadding(dp(12), dp(10), dp(12), dp(10))
        if (singleLine) {
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        } else {
            // v1.2 P2-11: 여러 줄 입력(용어집) — 줄바꿈을 입력할 수 있다
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setSingleLine(false)
            maxLines = 4
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
        }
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
        header.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))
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
            PANEL_PHRASES -> bindPhrasesPanel()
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
        // v1.7.2-MIC-LEVEL-METER-AND-SOURCE-P0-01: 폰 마이크 입력 소스 선택(자동 = 음성인식 → 저이득이면 MIC 폴백)
        micCard.addView(label("폰 마이크 입력 소스 (기기별 저이득 편차 대응)"))
        for (mode in com.balni.translator.shared.v172.MicSourceMode.all()) {
            val b = makeChip(mode.label)
            b.id = when (mode) {
                com.balni.translator.shared.v172.MicSourceMode.AUTO -> R.id.btnMicSourceAuto
                com.balni.translator.shared.v172.MicSourceMode.VOICE_RECOGNITION -> R.id.btnMicSourceVr
                else -> R.id.btnMicSourceMic
            }
            micSourceButtons[mode] = b
        }
        micCard.addView(chipRow(micSourceButtons.values.toList()))
        micCard.addView(note("자동: VOICE_RECOGNITION 으로 시작해 2.5초 동안 입력이 거의 0이면 MIC 소스로 자동 전환합니다. 음량 막대·문턱은 폰 메인 화면에 실시간으로 보입니다."))
        micCard.addView(note("안경 직접 녹음은 실기기 미확인 항목입니다(안경 마이크 권한·배터리). 문제가 있으면 폰 마이크(기본)로 바꾸세요."))
        content.addView(micCard)

        // ② 화면 표시 · 소리
        val displayCard = newCard()
        displayCard.addView(sectionTitle("안경 화면 · 소리"))
        // v1.3 ⑧: 글자 크기·줄 수 3단계 + 자동(탄력) — 수동을 고르면 그 값이 우선
        for (key in listOf("auto", "small", "medium", "large")) {
            val b = makeChip(UiPolicy.fontChipLabel(key))
            b.id = when (key) {
                "small" -> R.id.fontChipSmall
                "medium" -> R.id.fontChipMedium
                "large" -> R.id.fontChipLarge
                else -> R.id.fontChipAuto
            }
            fontButtons[key] = b
        }
        displayCard.addView(label("안경 글자 크기 · 줄 수 (수동 선택이 우선 · 자동은 화면에 맞춰 탄력 조정)"))
        val fontRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val fontList = fontButtons.values.toList()
        fontList.take(2).forEachIndexed { i, b ->
            fontRow1.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (i == 0) 0 else dp(6) })
        }
        displayCard.addView(fontRow1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        val fontRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fontList.drop(2).forEachIndexed { i, b ->
            fontRow2.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (i == 0) 0 else dp(6) })
        }
        displayCard.addView(fontRow2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        swTts = newSwitch(R.id.swTts)
        displayCard.addView(switchRow(textView("번역 읽어 주기 (소리로 듣기)", 15f, R.color.text), swTts))
        swAutoContinue = newSwitch(R.id.swAutoContinue)
        displayCard.addView(switchRow(textView("3초 자동 이어듣기 · 자동 턴 전환 (기본 OFF)", 15f, R.color.text), swAutoContinue))
        swEarbudOnly = newSwitch(R.id.swEarbudOnly)
        displayCard.addView(switchRow(textView("이어폰 전용 (블루투스 이어폰 없으면 읽지 않음)", 15f, R.color.text), swEarbudOnly))
        displayCard.addView(note("읽어 주기는 기본 OFF 입니다. 켜면 재생 중 마이크를 잠그고, 끝난 뒤 300ms 쿨다운을 둡니다. 통화 중에는 읽어 주기·마이크 모두 차단됩니다. 블루투스 이어폰이 연결되어 있으면 이어폰으로 바로 들립니다."))
        displayCard.addView(note("3초 자동 이어듣기는 상대 말이 끝난 뒤 3초 동안 상대가 이어 말하면 다시 누르지 않아도 자동으로 받아쓰게 합니다. 기본은 OFF — 안경 1탭으로 나↔상대를 바로 바꾸고, 필요할 때만 켜세요."))
        // v1.4 #22: 배터리 절약 + 눈 피로 방지 모드 (내비앱과 같은 이름·문구)
        swEcoMode = newSwitch(R.id.swEcoMode)
        displayCard.addView(switchRow(textView("🔋 배터리 절약 + 눈 피로 방지", 15f, R.color.text), swEcoMode))
        displayCard.addView(note(com.balni.translator.shared.hud.EcoModePolicy.SETTING_NOTE + "\n실기기 배터리 % 절감폭은 미확인 · 0DoF 고정 화면 흔들림은 하드웨어 한계로 이 모드로 해결되지 않습니다."))
        // v1.4 #13: 발음 강약·억양 표시
        swPronGuide = newSwitch(R.id.swPronGuide)
        displayCard.addView(switchRow(textView("한글 발음 억양 표시 (강약·화살표 큰 카드)", 15f, R.color.text), swPronGuide))
        displayCard.addView(note("내 말을 번역할 때 같은 Gemini 응답에 음절별 화살표·강약·성조 높이를 함께 받아(추가 호출 0회) 안경에 큰 카드로 보여 줍니다. 오프라인 번역에서는 표시하지 않습니다."))
        // v1.4 #5: 현지어 TTS 속도 · 목소리
        displayCard.addView(label("현지어 TTS 속도"))
        for (sp in com.balni.translator.shared.text.TtsVoice.SPEEDS) {
            val b = makeChip(com.balni.translator.shared.text.TtsVoice.speedLabel(sp))
            b.id = when (sp) {
                com.balni.translator.shared.text.TtsVoice.SPEED_SLOW -> R.id.ttsSpeedSlow
                com.balni.translator.shared.text.TtsVoice.SPEED_FAST -> R.id.ttsSpeedFast
                else -> R.id.ttsSpeedNormal
            }
            ttsSpeedButtons[sp] = b
        }
        displayCard.addView(chipRow(ttsSpeedButtons.values.toList()))
        displayCard.addView(label("목소리"))
        for (v in com.balni.translator.shared.text.TtsVoice.VOICES) {
            val b = makeChip(com.balni.translator.shared.text.TtsVoice.voiceLabel(v))
            b.id = when (v) {
                com.balni.translator.shared.text.TtsVoice.VOICE_FEMALE -> R.id.ttsVoiceFemale
                com.balni.translator.shared.text.TtsVoice.VOICE_MALE -> R.id.ttsVoiceMale
                else -> R.id.ttsVoiceDefault
            }
            ttsVoiceButtons[v] = b
        }
        displayCard.addView(chipRow(ttsVoiceButtons.values.toList()))
        displayCard.addView(note(com.balni.translator.shared.text.TtsVoice.note()))
        displayCard.addView(note(UiPolicy.hudNote()))
        content.addView(displayCard)

        // v1.4 #19 듣기 범위 · v1.4 #21 무음 자동 일시정지
        // v1.8-GEMINI-LIVE-TRANSLATE-WS-01: 실시간 동시통역(제미나이 라이브) — 기본 ON · OFF 면 기존 방식(방법 A 스트리밍)
        val liveCard = newCard()
        liveCard.addView(sectionTitle("v1.8 — 실시간 동시통역 (제미나이 라이브)"))
        swLiveTranslate = newSwitch(android.view.View.generateViewId())
        liveCard.addView(switchRow(textView("⚡ 실시간 동시통역 (Gemini Live · 기본 켜짐)", 15f, R.color.text), swLiveTranslate))
        liveCard.addView(note("켜면 제미나이 라이브(WebSocket)로 말하는 즉시 번역 글자와 음성을 함께 들려줍니다 — 최대 60분 연속 · 120초 무입력이면 자동 종료 · 연결이 끊기거나 무료 한도(429)를 다 쓰면 기존 번역 방식으로 자동으로 넘어갑니다."))
        liveCard.addView(note(com.balni.translator.shared.v18.LiveSessionPolicy.PRIVACY_NOTICE))
        // v1.8.6 ① ② ③: 이중 세션 프리웜(기본 OFF) · 오디오 백로그 300ms · 50ms 청크 실험 토글
        swDualPrewarm = newSwitch(android.view.View.generateViewId())
        liveCard.addView(switchRow(textView("⚡ 이중 Live 세션 프리웜 (턴 전환 즉시 · 기본 OFF)", 15f, R.color.text), swDualPrewarm))
        liveCard.addView(note("켜면 상대 말(한국어) 세션과 내 말(현지어) 세션을 미리 둘 다 연결해 두고, 턴이 바뀌면 재연결 없이 바로 바꿔 씁니다. 무료 티어에서 동시 세션이 거부되면 자동으로 단일 세션으로 계속합니다."))
        swLowBacklog = newSwitch(android.view.View.generateViewId())
        liveCard.addView(switchRow(textView("🔊 오디오 백로그 300ms (끄면 600ms)", 15f, R.color.text), swLowBacklog))
        liveCard.addView(note("재생 대기 음성이 300ms 를 넘으면 오래된 조각을 건너뛰어 최신 음성에 맞춥니다(기본 켜짐)."))
        swFastChunk50 = newSwitch(android.view.View.generateViewId())
        liveCard.addView(switchRow(textView("⚡ 초저지연 50ms 오디오 청크 (기본 ON · 끄면 100ms)", 15f, R.color.text), swFastChunk50))
        liveCard.addView(note("v1.8.7 부터 기본 50ms(1,600바이트) 청크로 보내 첫 응답을 앞당깁니다. 끄면 공식 100ms(3,200바이트)로 돌아갑니다 — 다음 실시간 연결부터 적용됩니다."))
        // v1.8.6 ⑤ + v1.8.7: 번역 음성 배속(1.0/1.15/1.25/1.35 기본/1.5/1.65×)
        liveCard.addView(label("번역 음성 배속 (Live · 비-Live TTS 공통)"))
        for (r in com.balni.translator.shared.v186.LiveSpeechRatePolicy.RATES) {
            val b = makeChip(com.balni.translator.shared.v186.LiveSpeechRatePolicy.label(r))
            b.id = android.view.View.generateViewId()
            liveSpeechRateButtons[r] = b
        }
        liveCard.addView(chipRow(liveSpeechRateButtons.values.toList()))
        // v1.8.8 `v1.8.8-SPEECH-RATE-DEFAULT-135-01`: 기본 1.35× 고정 · 1.5×/1.65× (씹힘 주의)
        liveCard.addView(note(com.balni.translator.shared.v188.SpeechRateHintV188.NOTE))
        // v1.8.6 ⑧: 내 말(me) 턴 번역 음성 출력
        liveCard.addView(label("내 말(한국어 → 현지어) 번역 음성 — 누구에게 들려줄까요?"))
        for (m in com.balni.translator.shared.v186.MineTurnAudioPolicy.MODES) {
            val b = makeChip(com.balni.translator.shared.v186.MineTurnAudioPolicy.label(m))
            b.id = android.view.View.generateViewId()
            mineTurnAudioButtons[m] = b
        }
        liveCard.addView(chipRow(mineTurnAudioButtons.values.toList()))
        liveCard.addView(note("상대 말(외국어 → 한국어) 번역 음성은 설정과 상관없이 기존처럼 안경 스피커로 들려줍니다."))
        // v1.8.7 ④ GLASSES-GREEN-RECT-DEEP-DIFF-01: 안경 녹색 사각형 원인 비교용 진단 모드
        liveCard.addView(label("🟩 안경 녹색 사각형 원인 비교용 진단 (기본 끄기)"))
        for (dm in com.balni.translator.shared.v187.HudDiagV187.MODES) {
            val b = makeChip(com.balni.translator.shared.v187.HudDiagV187.label(dm))
            b.id = android.view.View.generateViewId()
            hudDiagButtons[dm] = b
        }
        liveCard.addView(chipRow(hudDiagButtons.values.toList()))
        liveCard.addView(note(com.balni.translator.shared.v187.HudDiagV187.note()))
        content.addView(liveCard)
        val listenCard = newCard()
        listenCard.addView(sectionTitle("듣기 범위 · 무음 대기"))
        listenCard.addView(label("듣기 범위 (폰 마이크 단독 — 방향 빔포밍은 불가)"))
        for (key in listOf("one", "wide")) {
            val b = makeChip(com.balni.translator.shared.audio.ListenRangePolicy.chipLabel(key))
            b.id = if (key == "wide") R.id.listenChipWide else R.id.listenChipOne
            listenButtons[key] = b
        }
        listenCard.addView(chipRow(listenButtons.values.toList()))
        listenCard.addView(note(com.balni.translator.shared.audio.ListenRangePolicy.note(TranslatorRuntime.prefs.listeningRange) + "\n읽기 잠금은 어느 모드에서도 최대 30초로 제한됩니다."))
        listenCard.addView(label("무음 자동 일시정지 (배터리·무료 한도 절약)"))
        for (mode in com.balni.translator.shared.turn.IdlePausePolicy.MODES) {
            val b = makeChip(com.balni.translator.shared.turn.IdlePausePolicy.label(mode))
            b.id = when (mode) {
                com.balni.translator.shared.turn.IdlePausePolicy.OFF -> R.id.idleChipOff
                com.balni.translator.shared.turn.IdlePausePolicy.ONE_MIN -> R.id.idleChip1m
                else -> R.id.idleChip3m
            }
            idleButtons[mode] = b
        }
        listenCard.addView(chipRow(idleButtons.values.toList()))
        listenCard.addView(note("고른 시간 동안 말이 없으면 마이크 녹음·번역 대기만 멈춥니다(전경 서비스는 유지). 안경 1탭·폰 버튼·소리 감지로 바로 재개합니다. 통화·읽어 주기·답장 대기 중에는 멈추지 않습니다."))
        content.addView(listenCard)

        // ③ 언어 · 모델
        val modelCard = newCard()
        modelCard.addView(sectionTitle("언어 · 모델"))
        swAutoDetect = newSwitch(R.id.swAutoDetect)
        modelCard.addView(switchRow(textView("상대 언어 자동 감지", 15f, R.color.text), swAutoDetect))
        // v1.7.2-SPEAKER-GENDER-REGIONAL-PROMPT-01: 화자 성별을 프롬프트에 알려 태국어 ครับ/ผม 등 1인칭·어미를 맞춘다
        modelCard.addView(label("내(화자) 성별 — 프롬프트 1인칭·어미 (태국어 ครับ/ผม · 일본어 등)"))
        for (g in listOf("auto", "male", "female")) {
            val b = makeChip(when (g) { "male" -> "남성"; "female" -> "여성"; else -> "자동" })
            b.id = when (g) { "male" -> R.id.btnGenderMale; "female" -> R.id.btnGenderFemale; else -> R.id.btnGenderAuto }
            genderButtons[g] = b
        }
        modelCard.addView(chipRow(genderButtons.values.toList()))
        modelCard.addView(note("방향은 자동 감지가 아니라 턴(나/상대)으로만 정합니다 — 외국인이 한국어로 짧게 답해도 방향이 뒤집히지 않습니다. 자동 감지는 뱃지 참고용입니다."))
        modelCard.addView(note("자동 언어 감지 모드(기본 OFF)는 언어 선택 화면의 `🌐 자동 감지` 칩으로 켭니다. 상대 말의 감지 언어가 지원 14개 언어면 그 언어로 번역하고, 지원 밖이면 원문만 보여 줍니다. 방향은 계속 턴(나/상대)으로 정합니다."))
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
        swGlassesLink = newSwitch(R.id.swGlassesLink)
        linkCard.addView(switchRow(textView("안경 연결", 15f, R.color.text), swGlassesLink))
        swAutoPush = newSwitch(R.id.swAutoPush)
        linkCard.addView(switchRow(textView("자동 펌업 ON/OFF", 15f, R.color.text), swAutoPush))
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

        // ⑥ 톤 · 관계 프로필 (v1.1) — 격식/반말/친밀 · 敬語/vous/Sie/usted
        val toneCard = newCard()
        toneCard.addView(sectionTitle("톤 · 관계 프로필"))
        for (mode in TonePolicy.MODES) {
            val b = makeChip(UiPolicy.toneChipLabel(mode))
            b.id = when (mode) {
                TonePolicy.FORMAL -> R.id.toneChipFormal
                TonePolicy.CASUAL -> R.id.toneChipCasual
                TonePolicy.INTIMATE -> R.id.toneChipIntimate
                else -> R.id.toneChipAuto
            }
            toneButtons[mode] = b
        }
        toneCard.addView(chipRow(toneButtons.values.toList()))
        toneCard.addView(note("자동은 상대 프로필과 문맥으로 말투를 정합니다. 격식은 일본어 敬語 · 프랑스어 vous · 독일어 Sie · 스페인어 usted 를 지키고, 상대 말 답장 제안 2개도 같은 톤으로 맞춥니다.\n처가·어르신 = 격식 / 배우자·친구 = 반말·친밀 / 상사·거래처 = 격식 + 완곡한 거절·확약 금지 / 긴급 = 짧고 명확."))
        toneCard.addView(label("상대 프로필 — 이름·호칭"))
        etPartnerName = newEditText("예: 김 사장님 · 어머니 · 서연").apply { id = R.id.etPartnerName }
        toneCard.addView(etPartnerName)
        toneCard.addView(label("관계"))
        etPartnerRelation = newEditText("예: 거래처 · 처가 어르신 · 배우자 · 상사").apply { id = R.id.etPartnerRelation }
        toneCard.addView(etPartnerRelation)
        toneCard.addView(newButton("프로필 저장", primary = true, small = true).apply {
            id = R.id.btnSavePartner
            setOnClickListener {
                val prefs = TranslatorRuntime.prefs
                prefs.partnerName = etPartnerName.text?.toString().orEmpty()
                prefs.partnerRelation = etPartnerRelation.text?.toString().orEmpty()
                Toast.makeText(this@SettingsActivity, "톤 · 관계 프로필을 저장했습니다", Toast.LENGTH_SHORT).show()
                refreshCaption()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        toneCard.addView(label("용어집 — 원어=번역 (여러 개는 줄바꿈)"))
        etGlossary = newEditText("예: 정산서=settlement\n=메뉴판", singleLine = false).apply { id = R.id.etGlossary }
        toneCard.addView(etGlossary)
        toneCard.addView(newButton("용어집 저장", small = true).apply {
            id = R.id.btnSaveGlossary
            setOnClickListener {
                TranslatorRuntime.prefs.glossary = etGlossary.text?.toString().orEmpty()
                Toast.makeText(this@SettingsActivity, "용어집을 저장했습니다", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        toneCard.addView(note("이 프로필·용어집은 번역 요청의 톤·용어 지시에만 쓰이며 이 휴대폰에만 저장됩니다."))
        toneCard.addView(note("이 프로필·용어집은 번역 요청의 톤·용어 지시에만 쓰이며 이 휴대폰에만 저장됩니다."))
        // v1.4 #17: 준비 메모 (상황·예약·이름 300자) — 세션 종료 시 초기화, 저장 누를 때만 기기에 남는다
        toneCard.addView(label("준비 메모 — 상황·예약·이름 (최대 300자, 선택)"))
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        for ((i, preset) in com.balni.translator.shared.engine.PrepNotes.PRESETS.withIndex()) {
            val b = makeChip(preset.label)
            b.id = when (i) {
                0 -> R.id.prepChip0
                1 -> R.id.prepChip1
                2 -> R.id.prepChip2
                3 -> R.id.prepChip3
                else -> R.id.prepChip4
            }
            b.setOnClickListener {
                etPrepNote.setText(com.balni.translator.shared.engine.PrepNotes.PRESETS[i].note)
                etPrepNote.setSelection(etPrepNote.text?.length ?: 0)
            }
            presetRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (i == 0) 0 else dp(3) })
        }
        toneCard.addView(presetRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        etPrepNote = newEditText("예: 호텔 체크인, 예약자 KIM, 2박, 조식 포함", singleLine = false).apply {
            id = R.id.etPrepNote
            maxLines = 4
            minLines = 2
        }
        toneCard.addView(etPrepNote)
        val prepRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, 0) }
        val btnPrepSave = newButton("준비 메모 저장 (기기에 남김)", primary = true, small = true).apply {
            id = R.id.btnPrepSave
            setOnClickListener {
                TranslatorRuntime.setPrepNote(etPrepNote.text?.toString().orEmpty(), save = true)
                refreshCaption()
                Toast.makeText(this@SettingsActivity, "준비 메모를 저장했습니다", Toast.LENGTH_SHORT).show()
            }
        }
        val btnPrepClear = newButton("지우기", small = true).apply {
            id = R.id.btnPrepClear
            setOnClickListener {
                etPrepNote.setText("")
                TranslatorRuntime.clearPrepNote()
                refreshCaption()
            }
        }
        prepRow.addView(btnPrepSave, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f).apply { marginEnd = dp(4) })
        prepRow.addView(btnPrepClear, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        toneCard.addView(prepRow)
        tvPrepNoteState = note("")
        toneCard.addView(tvPrepNoteState)
        toneCard.addView(note("준비 메모는 이번 통역 요청의 상황 문맥으로만 쓰이며(추가 API 호출 0회), 통역을 끝내면 초기화됩니다. 저장을 누른 경우에만 이 휴대폰에 남습니다. " + com.balni.translator.shared.engine.PrepNotes.WARNING_KO))
        content.addView(toneCard)

        // v1.2 5-③ 사용량 확인 (로컬 누적 — 반드시 추정치로 표기)
        val usageCard = newCard()
        usageCard.addView(sectionTitle("사용량 (추정치)"))
        tvUsageReport = note("")
        tvUsageReport.id = R.id.tvUsageReport
        tvUsageReport.textSize = 15f
        tvUsageReport.setTextColor(col(R.color.text))
        usageCard.addView(tvUsageReport)
        usageCard.addView(note("호출 횟수와 토큰은 이 휴대폰에만 합계로 남습니다(대화 원문 저장 없음). Gemini 무료 한도와 비용은 실제 상태를 조회할 수 없어 추정치입니다."))
        content.addView(usageCard)

        // ⑦ 프라이버시 · 세션 기록 (v1.1) — 온디바이스 전용 · FLAG_SECURE · 야간 · SRT/VTT/CSV
        val privacyCard = newCard()
        privacyCard.addView(sectionTitle("프라이버시 · 세션 기록"))
        privacyCard.addView(newButton("🧹 최근 번역 지우기 (문맥·최근 번역·스트립)", small = true).apply {
            id = R.id.btnClearRecent
            setOnClickListener {
                TranslatorRuntime.clearRecentTranslations()
                Toast.makeText(this@SettingsActivity, "최근 번역과 문맥을 지웠습니다", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        swOnDeviceOnly = newSwitch(R.id.swOnDeviceOnly)
        // v1.5-ONDEVICE-NOTE-01: 지원 범위를 토글 옆에 명시
        privacyCard.addView(switchRow(textView("인터넷 없이 폰 안에서만 번역 (한↔영/일/중(간체)만 지원)", 15f, R.color.text), swOnDeviceOnly))
        privacyCard.addView(note("이 토글을 켜면 Gemini 를 부르지 않고 기기 안 ML Kit 로만 번역합니다. ML Kit 은 한국어↔영어/일본어/중국어(간체)만 지원합니다 — 지금 고른 언어가 그 밖이면 '오프라인 번역 미지원' 안내만 나옵니다. 그 밖의 언어는 아래 `오프라인 필수 문장 팩`을 받아 두면 통신 없이도 보여 줄 수 있어요."))
        swSecureFlag = newSwitch(R.id.swSecureFlag)
        privacyCard.addView(switchRow(textView("화면 캡처 가리기", 15f, R.color.text), swSecureFlag))
        swNightMode = newSwitch(R.id.swNightMode)
        privacyCard.addView(switchRow(textView("안경 야간 · 클럽 저휘도 모드", 15f, R.color.text), swNightMode))
        swPartnerNotice = newSwitch(R.id.swPartnerNotice)
        privacyCard.addView(switchRow(textView("통역 중 상대 안내 카드 보여주기", 15f, R.color.text), swPartnerNotice))
        privacyCard.addView(note("통역을 시작할 때 상대 언어로 \"자동 번역 앱으로 통역됩니다\" 안내를 한 번 보여 주고, 180° 회전 카드로 상대에게 직접 보여 줄 수 있습니다. 대화 기록 저장이 켜져 있으면 저장된다는 문구로 바뀝니다."))
        swSessionLog = newSwitch(R.id.swSessionLog)
        privacyCard.addView(switchRow(textView("대화 기록 저장 (기본 꺼둠)", 15f, R.color.text), swSessionLog))
        tvLogSummary = note("")
        tvLogSummary.id = R.id.tvLogSummary
        privacyCard.addView(tvLogSummary)
        val exportRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val exportButtons = listOf(
            Triple("SRT", R.id.btnExportSrt, "srt"),
            Triple("VTT", R.id.btnExportVtt, "vtt"),
            Triple("CSV", R.id.btnExportCsv, "csv")
        )
        exportButtons.forEachIndexed { i, (labelText, id, ext) ->
            val b = makeChip("내보내기 $labelText")
            b.id = id
            b.setOnClickListener { exportSessionLog(ext) }
            exportRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = if (i == 0) 0 else dp(6)
            })
        }
        privacyCard.addView(exportRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        privacyCard.addView(newButton("세션 기록 비우기", small = true).apply {
            id = R.id.btnClearLog
            setOnClickListener {
                TranslatorRuntime.clearSessionLog()
                refreshCaption()
                Toast.makeText(this@SettingsActivity, "세션 기록을 비웠습니다", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        // v1.3 ⑦: 세션 대화 요약 카드 — 옵트인 기록이 있을 때만 Gemini 텍스트 1콜
        btnSummarize = newButton("📝 세션 대화 요약 만들기", primary = true, small = true).apply {
            id = R.id.btnSummarize
            setOnClickListener {
                TranslatorRuntime.generateSessionSummary()
                refreshCaption()
            }
        }
        privacyCard.addView(btnSummarize, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        tvSummarySetting = note("")
        tvSummarySetting.id = R.id.tvSummarySetting
        tvSummarySetting.textSize = 14.5f
        tvSummarySetting.setTextColor(col(R.color.text))
        privacyCard.addView(tvSummarySetting)
        privacyCard.addView(note("요약은 대화 기록을 켰을 때만 만들 수 있고, 핵심 3줄 · 정한 것 · 할 일 · 숫자·약속만 이 기기에 저장합니다. API 키가 없거나 인터넷이 없으면 기록을 건드리지 않고 건너뜹니다."))
        privacyCard.addView(newButton("⬇️ ML Kit 오프라인 모델 미리 받기 (한↔영/일/중)", small = true).apply {
            id = R.id.btnMlkitDownload
            setOnClickListener {
                val lang = TranslatorRuntime.prefs.targetLang
                if (!com.balni.translator.shared.fallback.FallbackPolicy.supportsMlKit(lang)) {
                    Toast.makeText(this@SettingsActivity, "ML Kit 오프라인 모델은 한↔영/일/중(간체)만 지원합니다 — ${UiPolicy.langLabel(lang)} 를 먼저 선택하세요", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@SettingsActivity, "ML Kit 모델을 준비합니다…", Toast.LENGTH_SHORT).show()
                    MlKitTranslator.translate("안녕하세요", "ko", lang) { r ->
                        runOnUiThread {
                            Toast.makeText(this@SettingsActivity, if (r.text != null) "ML Kit 모델 준비 완료" else "모델 준비 실패: ${r.error}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        privacyCard.addView(note("세션 기록은 직접 켰을 때만 이 기기 메모리에 쌓고(최대 500건), 종료하면 문맥·최근 번역은 자동으로 지웁니다. ML Kit 폴백은 문맥 없음·발음 없음으로 표시됩니다."))
        content.addView(privacyCard)

        // ⑧ v1.5 — 전화 통역 · 데이터 절약 · 야외 · 조용한 곳 · 오프라인 팩
        val v15Card = newCard()
        v15Card.addView(sectionTitle("v1.5 — 통화 · 데이터 · 야외 · 조용한 곳"))
        swCallTranslation = newSwitch(R.id.swCallTranslation)
        v15Card.addView(switchRow(textView("☎ 전화 통역 모드 (기본 차단 · 직접 켠 세션만)", 15f, R.color.text), swCallTranslation))
        v15Card.addView(note(com.balni.translator.shared.turn.CallTranslationPolicy.SETTING_NOTE))
        swDataSaver = newSwitch(R.id.swDataSaver)
        v15Card.addView(switchRow(textView("📶 데이터 절약 (로밍 · 글자 우선 전송)", 15f, R.color.text), swDataSaver))
        v15Card.addView(note("켜면 온디바이스 음성인식으로 받아쓴 글자만 보내고(음성 약 1MB → 글자 약 1KB), 발화 상한을 25초→15초로 줄이며, 타임아웃 때 같은 음성을 다시 보내지 않습니다. 로밍·데이터 요금망이면 앱이 먼저 제안합니다."))
        swOutdoor = newSwitch(R.id.swOutdoor)
        v15Card.addView(switchRow(textView("☀️ 야외 · 햇빛 모드 (밝기 100% · 슬립 30초)", 15f, R.color.text), swOutdoor))
        v15Card.addView(note(com.balni.translator.shared.hud.EcoModePolicy.OUTDOOR_NOTE))
        swQuiet = newSwitch(R.id.swQuiet)
        v15Card.addView(switchRow(textView("🤫 " + com.balni.translator.shared.hud.QuietModePolicy.NAME + " — " + com.balni.translator.shared.hud.QuietModePolicy.DESCRIPTION, 15f, R.color.text), swQuiet))
        v15Card.addView(note(com.balni.translator.shared.hud.QuietModePolicy.NOTE))
        btnOfflinePackSetting = newButton("📴 오프라인 필수 문장 팩 받기", primary = true, small = true).apply {
            id = R.id.btnOfflinePackSetting
            setOnClickListener { onOfflinePackSettingClick() }
        }
        v15Card.addView(btnOfflinePackSetting, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        // v1.7.1-OFFLINE-PACK-SETTING-BTN-FIX-01: 버튼 아래 진행 상태 안내(받는 중… → 완료/실패)
        tvOfflinePackStatus = note("")
        tvOfflinePackStatus.id = R.id.tvOfflinePackStatus
        tvOfflinePackStatus.textSize = 14.5f
        tvOfflinePackStatus.setTextColor(col(R.color.text))
        v15Card.addView(tvOfflinePackStatus)
        v15Card.addView(note("인사·가격·천천히·병원·약국·화장실·택시·집주인·은행·응급 10문장을 이 나라 말로 미리 받아 둡니다. 버튼을 누르면 진행 상태가 아래에 표시되고, 받아 둔 팩이 있으면 10문장 미리보기·다시 받기 창이 열립니다."))
        content.addView(v15Card)

        // v1.7.2-PRETRIP-OFFLINE-WIZARD-01: 출국 전 오프라인 준비 카드 — 국가별 ML Kit 모델 · 오프라인 팩 · 복구 문장 · 응급번호 · TTS 테스트
        val pretripCard = newCard()
        pretripCard.addView(sectionTitle("🌍 " + com.balni.translator.shared.v172.PretripOfflinePolicy.CARD_TITLE))
        pretripCard.addView(note("출국 전에 고른 국가 언어로 ML Kit 오프라인 모델(지원 시) · 오프라인 필수 문장 · 복구 문장을 차례로 준비하고 응급번호·현지어 TTS 를 확인합니다. " + com.balni.translator.shared.v172.PretripOfflinePolicy.PHRASE_COUNT_NOTE))
        val ptRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val ptRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val ptLangs = com.balni.translator.shared.v172.PretripOfflinePolicy.COUNTRY_LANGS
        ptLangs.forEachIndexed { i, code ->
            val b = makeChip(UiPolicy.langLabel(code))
            pretripButtons[code] = b
            b.setOnClickListener {
                pretripLang = code
                refreshPretripStatus()
            }
            val target = if (i < 8) ptRow1 else ptRow2
            target.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (i % 8 == 0) 0 else dp(3) })
        }
        pretripCard.addView(ptRow1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        pretripCard.addView(ptRow2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        pretripCard.addView(newButton(com.balni.translator.shared.v172.PretripOfflinePolicy.BUTTON_TEXT, primary = true, small = true).apply {
            id = R.id.btnPretripPrep
            setOnClickListener {
                val lang = pretripLang.ifBlank { TranslatorRuntime.effectiveOfflineLang() }
                TranslatorRuntime.runPretripPrep(lang)
                refreshPretripStatus()
                Toast.makeText(this@SettingsActivity, "${UiPolicy.langLabel(lang)} 출국 전 오프라인 준비를 시작합니다", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        tvPretripStatus = note("")
        tvPretripStatus.id = R.id.tvPretripStatus
        tvPretripStatus.textSize = 14f
        tvPretripStatus.setTextColor(col(R.color.text))
        pretripCard.addView(tvPretripStatus)
        pretripCard.addView(newButton("🔊 현지어 TTS 테스트", small = true).apply {
            setOnClickListener {
                val lang = pretripLang.ifBlank { TranslatorRuntime.effectiveOfflineLang() }
                val started = TranslatorService.speak(this@SettingsActivity, "Hello, thank you", rate = 1.0f, lang = lang, force = true, fallbackText = "헬로, 땡큐")
                Toast.makeText(this@SettingsActivity, if (started) "현지어 TTS 테스트를 재생합니다" else "TTS 를 재생하지 못했습니다", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        content.addView(pretripCard)

        // ⑨ v1.5 — 대화 기록함(6개월 보관) · 여행 전 일괄 비우기
        val archiveCard = newCard()
        archiveCard.addView(sectionTitle("대화 기록함 (6개월 보관) · 일괄 비우기"))
        swArchive = newSwitch(R.id.swArchive)
        archiveCard.addView(switchRow(textView("🗂 대화 기록함에 저장 (기본 꺼둠 · 옵트인)", 15f, R.color.text), swArchive))
        archiveCard.addView(note("켜면 대화 원문과 번역을 날짜별 파일로 이 휴대폰에만 보관합니다(최대 186일). 키워드·날짜·언어로 검색하고 CSV/SRT/VTT 로 내보낼 수 있습니다. 보존 기간이 지난 파일은 자동으로 지웁니다."))
        archiveCard.addView(label("보존 기간"))
        for (days in com.balni.translator.shared.session.ConversationArchivePolicy.RETENTION_OPTIONS) {
            val b = makeChip(com.balni.translator.shared.session.ConversationArchivePolicy.retentionLabel(days))
            b.id = when (days) {
                com.balni.translator.shared.session.ConversationArchivePolicy.RETENTION_30 -> R.id.archiveChip30
                com.balni.translator.shared.session.ConversationArchivePolicy.RETENTION_90 -> R.id.archiveChip90
                com.balni.translator.shared.session.ConversationArchivePolicy.RETENTION_180 -> R.id.archiveChip180
                else -> R.id.archiveChipForever
            }
            archiveButtons[days] = b
        }
        archiveCard.addView(chipRow(archiveButtons.values.toList()))
        etArchiveSearch = newEditText("기록함 검색 — 키워드 (날짜 yyyy-MM · 언어 코드는 비우면 전체)").apply { id = R.id.etArchiveSearch }
        archiveCard.addView(etArchiveSearch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, 0) }
        val btnSearch = newButton("🔍 검색", primary = true, small = true).apply {
            id = R.id.btnArchiveSearch
            setOnClickListener {
                archiveQuery = etArchiveSearch.text?.toString().orEmpty()
                refreshArchiveResult()
            }
        }
        val btnCsv = newButton("내보내기 CSV", small = true).apply {
            id = R.id.btnArchiveCsv
            setOnClickListener { exportArchive(com.balni.translator.shared.session.SessionLogExporter.CSV_EXT) }
        }
        searchRow.addView(btnSearch, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        searchRow.addView(btnCsv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        archiveCard.addView(searchRow)
        tvArchiveResult = note("")
        tvArchiveResult.id = R.id.tvArchiveResult
        tvArchiveResult.textSize = 14f
        tvArchiveResult.setTextColor(col(R.color.text))
        archiveCard.addView(tvArchiveResult)
        archiveCard.addView(newButton("기록함 전체 비우기", small = true).apply {
            id = R.id.btnArchiveWipe
            setOnClickListener { TranslatorRuntime.archiveWipeAll(); refreshV15Status() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        archiveCard.addView(newButton(com.balni.translator.shared.session.TripWipePolicy.BUTTON_TEXT, small = true, danger = true).apply {
            id = R.id.btnTripWipe
            setOnClickListener { confirmTripWipe() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        archiveCard.addView(note(com.balni.translator.shared.session.TripWipePolicy.CONFIRM_BODY))
        content.addView(archiveCard)

        // ⑩ v1.5 — 응급 의료 카드(로컬 전용)
        val medicalCard = newCard()
        medicalCard.addView(sectionTitle("응급 의료 카드 (로컬 · 오프라인 · 180° 보여주기)"))
        val mc = TranslatorRuntime.medicalCard()
        etMedicalBlood = newEditText("혈액형 (예: A+)").apply { id = R.id.etMedicalBlood; setText(mc.bloodType) }
        etMedicalAllergy = newEditText("알레르기 (예: 페니실린)").apply { id = R.id.etMedicalAllergy; setText(mc.allergies) }
        etMedicalMeds = newEditText("복용 중인 약").apply { id = R.id.etMedicalMeds; setText(mc.medications) }
        etMedicalCond = newEditText("기저질환 (예: 천식)").apply { id = R.id.etMedicalCond; setText(mc.conditions) }
        etMedicalIns = newEditText("보험 (회사 · 번호)").apply { id = R.id.etMedicalIns; setText(mc.insurance) }
        etMedicalContact = newEditText("비상 연락처").apply { id = R.id.etMedicalContact; setText(mc.emergencyContact) }
        for (e in listOf(etMedicalBlood, etMedicalAllergy, etMedicalMeds, etMedicalCond, etMedicalIns, etMedicalContact)) medicalCard.addView(e)
        medicalCard.addView(newButton("응급 카드 저장", primary = true, small = true).apply {
            id = R.id.btnSaveMedical
            setOnClickListener {
                TranslatorRuntime.saveMedicalCard(
                    com.balni.translator.shared.emergency.MedicalCard(
                        bloodType = etMedicalBlood.text?.toString().orEmpty(),
                        allergies = etMedicalAllergy.text?.toString().orEmpty(),
                        medications = etMedicalMeds.text?.toString().orEmpty(),
                        conditions = etMedicalCond.text?.toString().orEmpty(),
                        insurance = etMedicalIns.text?.toString().orEmpty(),
                        emergencyContact = etMedicalContact.text?.toString().orEmpty()
                    )
                )
                Toast.makeText(this@SettingsActivity, "응급 의료 카드를 저장했습니다", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        medicalCard.addView(note(com.balni.translator.shared.emergency.EmergencyCardPolicy.MEDICAL_WARNING + " 국가별 응급번호 원탭 다이얼은 메인 `🚨 응급 카드`에\u0020있습니다."))
        content.addView(medicalCard)

        // ⑪ v1.5 — 연락처·주소·기관 프로필 팩(여러 개) + 장기체류 프리셋
        val packCard = newCard()
        packCard.addView(sectionTitle("연락처 · 주소 · 기관 프로필 팩"))
        packCard.addView(note("집주인·은행·병원·보험·회사·시청 등 여러 사람/기관을 저장합니다(최대 12건 · 이 휴대폰에만). 활성으로 고른 카드는 번역 요청 문맥에만 쓰이고 저장되지 않습니다. 아래 프리셋(비자·은행·임대·약국·공공서·공과금)으로 준비 메모를 빠르게 채울 수 있습니다."))
        etProfileLabel = newEditText("이름표 (예: 집주인 · 은행 · 병원)").apply { id = R.id.etProfileLabel }
        etProfileName = newEditText("이름 / 기관명").apply { id = R.id.etProfileName }
        etProfileAddr = newEditText("주소").apply { id = R.id.etProfileAddr }
        etProfileNote = newEditText("메모 (계좌·예약번호·담당자)").apply { id = R.id.etProfileNote }
        for (e in listOf(etProfileLabel, etProfileName, etProfileAddr, etProfileNote)) packCard.addView(e)
        packCard.addView(newButton("프로필 카드 추가", primary = true, small = true).apply {
            id = R.id.btnAddProfile
            setOnClickListener {
                TranslatorRuntime.addProfile(
                    com.balni.translator.shared.engine.ProfileEntry(
                        label = etProfileLabel.text?.toString().orEmpty(),
                        name = etProfileName.text?.toString().orEmpty(),
                        address = etProfileAddr.text?.toString().orEmpty(),
                        note = etProfileNote.text?.toString().orEmpty()
                    )
                )
                etProfileLabel.setText(""); etProfileName.setText(""); etProfileAddr.setText(""); etProfileNote.setText("")
                refreshProfiles()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        tvProfileSummary = note("")
        tvProfileSummary.id = R.id.tvProfileSummary
        packCard.addView(tvProfileSummary)
        profileList = LinearLayout(this).apply { id = R.id.profileList; orientation = LinearLayout.VERTICAL }
        packCard.addView(profileList)
        // 장기체류 프리셋 칩 — 누르면 준비 메모 칸에 채운다
        packCard.addView(label("장기체류 프리셋 (준비 메모에 채우기)"))
        val worldRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val worldRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val world = com.balni.translator.shared.engine.PrepNotes.WORLD_PRESETS
        world.forEachIndexed { i, preset ->
            val b = makeChip(preset.label)
            b.setOnClickListener {
                if (::etPrepNote.isInitialized) {
                    etPrepNote.setText(preset.note)
                    etPrepNote.setSelection(etPrepNote.text?.length ?: 0)
                    Toast.makeText(this@SettingsActivity, "준비 메모에 채웠습니다 — 저장을 누르면 기기에 남습니다", Toast.LENGTH_SHORT).show()
                }
            }
            val target = if (i < 5) worldRow1 else worldRow2
            target.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (i % 5 == 0) 0 else dp(3) })
        }
        packCard.addView(worldRow1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        packCard.addView(worldRow2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        content.addView(packCard)
    }

    /** v1.5-TRIP-WIPE-01: 여행 전 · 국경 통과 일괄 비우기 — 확인 후 실행 */
    private fun confirmTripWipe() {
        AlertDialog.Builder(this)
            .setTitle(com.balni.translator.shared.session.TripWipePolicy.CONFIRM_TITLE)
            .setMessage(com.balni.translator.shared.session.TripWipePolicy.CONFIRM_BODY + "\n\n" + com.balni.translator.shared.session.TripWipePolicy.summary())
            .setPositiveButton("모두 비우기") { _, _ ->
                TranslatorRuntime.wipeAllForTrip()
                refreshV15Status()
                Toast.makeText(this, com.balni.translator.shared.session.TripWipePolicy.DONE_MESSAGE, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun refreshV15Status() {
        if (!::swCallTranslation.isInitialized) return
        val prefs = TranslatorRuntime.prefs
        swCallTranslation.isChecked = prefs.callTranslationMode
        swDataSaver.isChecked = prefs.dataSaverOn
        swLiveTranslate.isChecked = prefs.liveTranslateOn
        if (::swDualPrewarm.isInitialized) {
            swDualPrewarm.isChecked = prefs.dualLivePrewarmOn
            swLowBacklog.isChecked = prefs.liveLowBacklogOn
            swFastChunk50.isChecked = prefs.liveFastChunk50On
        }
        for ((r, b) in liveSpeechRateButtons) {
            styleChip(b, r == prefs.liveSpeechRate)
            b.setOnClickListener {
                TranslatorRuntime.prefs.liveSpeechRate = r
                TranslatorRuntime.onSpeechRateChanged()
                refreshV15Status()
            }
        }
        for ((m, b) in mineTurnAudioButtons) {
            styleChip(b, m == prefs.mineTurnAudioMode)
            b.setOnClickListener {
                TranslatorRuntime.prefs.mineTurnAudioMode = m
                refreshV15Status()
            }
        }
        // v1.8.7 ④: 안경 진단 모드 — 바꾸면 즉시 안경으로 상태를 다시 보낸다
        for ((dm, b) in hudDiagButtons) {
            styleChip(b, dm == prefs.hudDiagMode)
            b.setOnClickListener {
                TranslatorRuntime.prefs.hudDiagMode = dm
                TranslatorRuntime.sendStatus()
                refreshV15Status()
            }
        }
        swOutdoor.isChecked = prefs.outdoorMode
        swQuiet.isChecked = prefs.quietMode
        swArchive.isChecked = prefs.archiveOn
        if (::btnOfflinePackSetting.isInitialized) refreshOfflinePackUi()
        for ((days, b) in archiveButtons) styleChip(b, days == prefs.archiveRetentionDays)
        if (::tvArchiveResult.isInitialized) refreshArchiveResult()
        refreshProfiles()
    }

    // ── v1.7.2-PRETRIP-OFFLINE-WIZARD-01: 출국 전 오프라인 준비 상태 줄 ──

    private fun refreshPretripStatus() {
        if (!::tvPretripStatus.isInitialized) return
        val lang = pretripLang.ifBlank { TranslatorRuntime.effectiveOfflineLang() }
        val plan = com.balni.translator.shared.v172.PretripOfflinePolicy.plan(lang)
        val rt = TranslatorRuntime
        val hasPack = rt.hasOfflinePack(lang)
        val cache = com.balni.translator.shared.rescue.RescuePhrasePolicy.decodeCache(rt.prefs.rescueCacheJson)
        val hasRescue = com.balni.translator.shared.rescue.RescuePhrasePolicy.lookup(com.balni.translator.shared.lang.LangRegistry.baseCode(lang), cache) != null
        val sb = StringBuilder()
        sb.append("${plan.label} 준비 현황 — 오프라인 팩 ").append(if (hasPack) "✓" else "−")
        sb.append(" · 복구 문장 ").append(if (hasRescue) "✓" else "−")
        sb.append(" · ML Kit ").append(if (plan.mlKitSupported) "지원" else "미지원")
        sb.append("\n")
        sb.append(plan.steps.joinToString("\n"))
        tvPretripStatus.text = sb.toString()
        for ((code, b) in pretripButtons) styleChip(b, code == plan.lang)
    }

    // ── v1.7.1-OFFLINE-PACK-SETTING-BTN-FIX-01: `이 나라 오프라인 팩 받기` 버튼 무반응 수정 ──

    /** 버튼 아래 상태 안내 — 받는 중… → 받아 둔 팩 있음 / 아직 받지 않음 */
    private fun offlinePackUiState(): String {
        val rt = TranslatorRuntime
        val effLang = rt.effectiveOfflineLang()
        val label = UiPolicy.langLabel(effLang)
        val hasPack = rt.hasOfflinePack(effLang)
        val visibleCount = if (rt.offlinePackVisible) rt.offlinePackPhrases.size else 0
        return com.balni.translator.shared.offline.OfflinePhrasePack.settingStatusLine(
            langLabel = label,
            busy = rt.offlinePackBusy,
            hasPack = hasPack || visibleCount > 0,
            phraseCount = visibleCount
        )
    }

    /** 버튼·상태줄을 지금 런타임 상태로 맞춘다 — 진행이 막 끝났으면 Toast + (성공) 미리보기 다이얼로그 */
    private fun refreshOfflinePackUi() {
        if (!::btnOfflinePackSetting.isInitialized) return
        val rt = TranslatorRuntime
        val busy = rt.offlinePackBusy
        val label = UiPolicy.langLabel(rt.effectiveOfflineLang())
        btnOfflinePackSetting.text = com.balni.translator.shared.offline.OfflinePhrasePack.buttonLabel(label) +
            if (busy) " · 받는 중…" else ""
        btnOfflinePackSetting.isEnabled = !busy
        btnOfflinePackSetting.alpha = if (busy) 0.6f else 1f
        if (::tvOfflinePackStatus.isInitialized) tvOfflinePackStatus.text = offlinePackUiState()
        // v1.7.1: 받는 중 → 끝 전이에서만 결과 안내(완료/실패) + 성공이면 10문장 미리보기 다이얼로그
        if (offlinePackWasBusy && !busy) {
            val msg = rt.notice.ifBlank { "오프라인 팩 요청이 끝났습니다" }
            Toast.makeText(this@SettingsActivity, msg, Toast.LENGTH_LONG).show()
            if (rt.offlinePackVisible && rt.offlinePackPhrases.isNotEmpty()) showOfflinePackSettingDialog()
        }
        offlinePackWasBusy = busy
    }

    /** 설정 화면 `이 나라 오프라인 팩 받기` 버튼 클릭 — 캐시 있으면 미리보기/재다운로드, 없으면 받기 시작 */
    private fun onOfflinePackSettingClick() {
        val rt = TranslatorRuntime
        if (rt.offlinePackBusy) {
            Toast.makeText(this, "오프라인 팩을 받는 중이에요… 잠시만 기다려 주세요", Toast.LENGTH_SHORT).show()
            refreshOfflinePackUi()
            return
        }
        val hadCache = rt.hasOfflinePack(rt.effectiveOfflineLang())
        TranslatorRuntime.requestOfflinePack()
        if (rt.offlinePackBusy) {
            offlinePackWasBusy = true
            refreshOfflinePackUi()
            Toast.makeText(this, rt.notice.ifBlank { "오프라인 팩을 받는 중이에요…" }, Toast.LENGTH_SHORT).show()
            return
        }
        if (rt.offlinePackVisible && rt.offlinePackPhrases.isNotEmpty()) {
            refreshOfflinePackUi()
            Toast.makeText(
                this,
                if (hadCache) "받아 둔 오프라인 팩을 열었어요 (${rt.offlinePackPhrases.size}문장)" else "오프라인 팩을 받았어요 (${rt.offlinePackPhrases.size}문장)",
                Toast.LENGTH_SHORT
            ).show()
            showOfflinePackSettingDialog()
            return
        }
        // API 키 없음 · 오프라인 · 기타 사유 — 런타임이 설정한 안내를 바로 띄운다(무반응 0)
        val msg = rt.notice.ifBlank { "오프라인 팩을 받지 못했어요" }
        refreshOfflinePackUi()
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    /** 캐시가 있어도 다시 받는다 — 미리보기 다이얼로그의 [다시 받기] */
    private fun redownloadOfflinePackSetting() {
        val rt = TranslatorRuntime
        if (rt.offlinePackBusy) return
        TranslatorRuntime.redownloadOfflinePack()
        if (rt.offlinePackBusy) {
            offlinePackWasBusy = true
            refreshOfflinePackUi()
            Toast.makeText(this, rt.notice.ifBlank { "오프라인 팩을 다시 받는 중이에요…" }, Toast.LENGTH_SHORT).show()
        } else {
            val msg = rt.notice.ifBlank { "오프라인 팩을 다시 받지 못했어요" }
            refreshOfflinePackUi()
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    /** 받아 둔 10문장 미리보기 + [다시 받기] 다이얼로그 */
    private fun showOfflinePackSettingDialog() {
        val rt = TranslatorRuntime
        val phrases = rt.offlinePackPhrases
        val lang = rt.offlinePackLang.ifBlank { rt.effectiveOfflineLang() }
        val label = UiPolicy.langLabel(lang)
        AlertDialog.Builder(this)
            .setTitle("📴 오프라인 필수 문장 팩 · $label")
            .setMessage(com.balni.translator.shared.offline.OfflinePhrasePack.previewText(label, phrases))
            .setPositiveButton("닫기") { _, _ ->
                TranslatorRuntime.closeOfflinePack()
                refreshOfflinePackUi()
            }
            .setNeutralButton("다시 받기") { _, _ -> redownloadOfflinePackSetting() }
            .show()
    }

    private fun refreshArchiveResult() {
        val prefs = TranslatorRuntime.prefs
        val entries = TranslatorRuntime.archiveEntries(archiveQuery, "", "")
        tvArchiveResult.text = com.balni.translator.shared.session.ConversationArchivePolicy.countLabel(TranslatorRuntime.archiveCount, prefs.archiveRetentionDays) +
            (if (!prefs.archiveOn) " · 기록함 꺼짐" else "") +
            "\n검색 결과 ${entries.size}건" +
            (entries.takeLast(3).joinToString("\n") { e -> "· ${com.balni.translator.shared.session.ConversationArchivePolicy.dayKey(e.tsMs)} [${e.targetLang}] ${e.source.take(28)} → ${e.translated.take(28)}" }.let { if (it.isBlank()) "" else "\n" + it })
    }

    private fun refreshProfiles() {
        if (!::profileList.isInitialized) return
        val list = TranslatorRuntime.profiles()
        val activeId = TranslatorRuntime.prefs.activeProfileId
        tvProfileSummary.text = com.balni.translator.shared.engine.ProfilePackPolicy.summary(list) + (if (activeId.isNotBlank()) " · 활성: ${com.balni.translator.shared.engine.ProfilePackPolicy.labelOf(list.firstOrNull { it.id == activeId } ?: com.balni.translator.shared.engine.ProfileEntry())}" else "")
        profileList.removeAllViews()
        for (e in list) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, 0) }
            val active = e.id == activeId
            val b = makeChip((if (active) "✓ " else "") + com.balni.translator.shared.engine.ProfilePackPolicy.labelOf(e) + " · " + e.name.take(12))
            b.setOnClickListener { TranslatorRuntime.setActiveProfile(e.id); refreshProfiles() }
            val del = makeChip("삭제")
            del.setOnClickListener { TranslatorRuntime.removeProfile(e.id); refreshProfiles() }
            row.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f))
            row.addView(del, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
            profileList.addView(row)
        }
    }

    private fun exportArchive(ext: String) {
        val entries = TranslatorRuntime.archiveEntries(archiveQuery, "", "")
        if (entries.isEmpty()) {
            Toast.makeText(this, "내보낼 기록함 항목이 없습니다 — `대화 기록함에 저장`을 켜고 통역하세요", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val text = TranslatorRuntime.archiveExportText(entries, ext)
            val dir = File(cacheDir, "logs").apply { if (!exists()) mkdirs() }
            val file = File(dir, SessionLogExporter.fileName(System.currentTimeMillis(), ext))
            file.writeText(text, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = if (ext == SessionLogExporter.CSV_EXT) "text/csv" else "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "대화 기록함 내보내기"))
        } catch (e: Exception) {
            Toast.makeText(this, "내보내지 못했습니다: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /** v1.3 ⑥ 자주 쓰는 문장(즐겨찾기) 목록 — 검색 · 보내기 · 삭제 · 순서 변경 */
    private fun bindPhrasesPanel() {
        val card = newCard()
        card.addView(sectionTitle("자주 쓰는 문장"))
        card.addView(note("결과 카드의 `★ 자주 쓰는 문장에 저장`으로 모은 문장입니다. 이 휴대폰에만 저장되고 비용(0원)이 없습니다. 같은 언어쌍이면 저장된 번역을 그대로(API 0회) 안경·소리로 보내고, 다른 언어쌍이면 지금 언어로 다시 번역합니다."))
        etFavSearch = newEditText("검색 — 한국어 · 외국어 · 발음").apply { id = R.id.etFavSearch }
        card.addView(etFavSearch)
        tvFavCount = note("")
        tvFavCount.id = R.id.tvFavCount
        card.addView(tvFavCount)
        favList = LinearLayout(this).apply {
            id = R.id.favList
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        card.addView(favList)
        content.addView(card)
    }

    private fun refreshPhrases() {
        if (!::favList.isInitialized) return
        val rt = TranslatorRuntime
        val all = rt.favorites
        val shown = com.balni.translator.shared.reply.FavoritePhraseStore.search(all, favQuery)
        tvFavCount.text = "전체 ${all.size}건 · 지금 언어(${UiPolicy.langLabel(rt.prefs.targetLang)}) 문장 ${com.balni.translator.shared.reply.FavoritePhraseStore.forLang(all, rt.prefs.targetLang).size}건" +
            if (favQuery.isBlank()) "" else " · 검색 ${shown.size}건"
        favList.removeAllViews()
        if (shown.isEmpty()) {
            favList.addView(note(if (all.isEmpty()) "아직 저장한 문장이 없어요 — 통역 결과 카드에서 ★ 저장을 누르세요" else "검색 결과가 없습니다"))
            return
        }
        shown.forEachIndexed { idx, phrase ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(col(R.color.surface_2))
                    setStroke(dp(1), col(R.color.divider))
                }
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.bottomMargin = dp(8)
                layoutParams = lp
            }
            row.addView(textView(phrase.koText.ifBlank { phrase.foreignText }, 15f, R.color.text, true))
            if (phrase.foreignText.isNotBlank() && phrase.foreignText != phrase.koText) {
                row.addView(textView("→ ${phrase.foreignText}", 14f, R.color.dim).apply { setPadding(0, dp(2), 0, 0) })
            }
            if (phrase.pronunciation.isNotBlank()) {
                row.addView(textView("🔊 ${phrase.pronunciation}", 13.5f, R.color.primary).apply { setPadding(0, dp(2), 0, 0) })
            }
            row.addView(textView("${UiPolicy.langChipText(phrase.targetLang)} · ${UiPolicy.langLabel(phrase.targetLang)}" + if (phrase.useCount > 0) " · ${phrase.useCount}번 사용" else "", 12.5f, R.color.dim).apply { setPadding(0, dp(2), 0, 0) })
            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, 0) }
            val bSend = newButton("이 문장 보내기", primary = true, small = true).apply {
                setOnClickListener {
                    TranslatorRuntime.sendFavorite(phrase.id)
                    Toast.makeText(this@SettingsActivity, "자주 쓰는 문장을 보냈습니다 — 안경·소리를 확인하세요", Toast.LENGTH_SHORT).show()
                    refreshPhrases()
                }
            }
            val bUp = newButton("▲", small = true).apply {
                setOnClickListener { TranslatorRuntime.moveFavorite(idx, -1); refreshPhrases() }
            }
            val bDown = newButton("▼", small = true).apply {
                setOnClickListener { TranslatorRuntime.moveFavorite(idx, +1); refreshPhrases() }
            }
            val bDel = newButton("삭제", danger = true, small = true).apply {
                setOnClickListener { TranslatorRuntime.removeFavorite(phrase.id); refreshPhrases() }
            }
            btnRow.addView(bSend, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f).apply { marginEnd = dp(4) })
            btnRow.addView(bUp, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.8f).apply { marginStart = dp(2); marginEnd = dp(2) })
            btnRow.addView(bDown, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.8f).apply { marginStart = dp(2); marginEnd = dp(2) })
            btnRow.addView(bDel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
            row.addView(btnRow)
            favList.addView(row)
        }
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

        // v1.6-FEEDBACK-EXIT-UPLOAD-01: 음성제보 자동 업로드(비공개 GitHub · 토큰은 하드코딩하지 않는다)
        val fbCard = newCard()
        fbCard.addView(sectionTitle("음성제보 자동 업로드 (비공개 GitHub)"))
        fbCard.addView(note("저장소: ${com.balni.translator.shared.feedback.VoiceFeedbackPolicy.DEFAULT_REPO} · 올리는 곳: ${com.balni.translator.shared.feedback.VoiceFeedbackPolicy.REMOTE_FOLDER}/ 폴더 (저장소가 private == true 인지 확인한 뒤에만 올립니다)"))
        fbCard.addView(note("앱을 종료할 때 로컬에 저장된 음성제보(STT 글 + .m4a)를 자동으로 올립니다. 실패하면 네트워크가 잡힐 때 지수 백오프로 다시 시도합니다."))
        fbCard.addView(note("토큰은 이 휴대폰 Keystore 에만 암호화 저장하고 앱·저장소·로그에 남기지 않습니다. 비공개 저장소 contents 쓰기 권한이 있는 토큰을 1회 입력해 주세요."))
        tvFeedbackUploadStatus = note("")
        tvFeedbackUploadStatus.id = R.id.tvFeedbackUploadStatus
        fbCard.addView(tvFeedbackUploadStatus)
        etFeedbackToken = newEditText("GitHub 토큰 (ghp_… / github_pat_…)").apply {
            id = R.id.etFeedbackToken
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = PasswordTransformationMethod.getInstance()
            setSingleLine(true)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        fbCard.addView(etFeedbackToken)
        btnSaveFeedbackToken = newButton("음성제보 토큰 저장", primary = true).apply {
            id = R.id.btnSaveFeedbackToken
            setOnClickListener {
                val raw = etFeedbackToken.text?.toString().orEmpty().trim()
                if (raw.isBlank()) {
                    TranslatorFeedbackSettings.clearToken(this@SettingsActivity)
                    TranslatorRuntime.notice = "음성제보 토큰을 지웠어요 — 로컬 보관만 합니다"
                } else {
                    TranslatorFeedbackSettings.saveToken(this@SettingsActivity, raw)
                    TranslatorRuntime.notice = "음성제보 토큰을 저장했어요 — 앱을 종료하면 자동 업로드합니다"
                }
                etFeedbackToken.setText("")
                refreshApi()
            }
        }
        fbCard.addView(btnSaveFeedbackToken, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        btnFeedbackUploadNow = newButton("지금 음성제보 올리기", small = true).apply {
            id = R.id.btnFeedbackUploadNow
            setOnClickListener {
                val ok = TranslatorFeedbackScheduler.enqueue(this@SettingsActivity)
                TranslatorRuntime.notice = if (ok) "음성제보 업로드를 예약했어요" else "업로드를 예약하지 못했어요"
                refreshApi()
            }
        }
        fbCard.addView(btnFeedbackUploadNow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        content.addView(fbCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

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
        swUpdateAutoPush = newSwitch(R.id.swUpdateAutoPush)
        card.addView(switchRow(textView("자동 펌업 ON/OFF (기본 ON)", 15f, R.color.text), swUpdateAutoPush))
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
                            // 세션 중이면 마이크 경로를 바꾸기 위해 서비스를 다시 시작 — onDestroy 가 세션을 끝내지 않게 표시
                            TranslatorRuntime.beginServiceRestart()
                            TranslatorService.stopSession(this)
                            TranslatorService.startSession(this)
                        }
                        TranslatorRuntime.updateGlassesMicRequest()
                        refreshCaption()
                    }
                }
                // v1.7.2: 마이크 입력 소스 선택(자동/음성인식/MIC)
                for ((mode, b) in micSourceButtons) {
                    b.setOnClickListener {
                        TranslatorRuntime.prefs.micSourceMode = mode
                        if (TranslatorRuntime.sessionActive) {
                            TranslatorRuntime.beginServiceRestart()
                            TranslatorService.stopSession(this)
                            TranslatorService.startSession(this)
                        }
                        refreshCaption()
                    }
                }
                // v1.7.2: 화자 성별(프롬프트)
                for ((g, b) in genderButtons) {
                    b.setOnClickListener {
                        TranslatorRuntime.prefs.speakerGender = g
                        refreshCaption()
                    }
                }
                for ((key, b) in fontButtons) {
                    b.setOnClickListener {
                        TranslatorRuntime.prefs.fontSizeKey = key
                        // v1.3 ⑧: 지금 보이는 안경 자막도 새 크기·줄 수로 다시 보낸다
                        TranslatorRuntime.onFontSettingChanged()
                        refreshCaption()
                    }
                }
                swTts.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.ttsOn = checked
                    if (!checked) TranslatorService.instance?.stopServiceTts()
                    TranslatorRuntime.sendStatus()
                }
                swAutoContinue.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.autoContinue3s = checked
                }
                swEarbudOnly.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.earbudOnly = checked
                }
                swAutoDetect.setOnCheckedChangeListener { _, checked -> TranslatorRuntime.prefs.autoDetect = checked }
                // v1.4: 배터리 절약 + 눈 피로 방지 · 발음 억양 · 현지어 TTS · 듣기 범위 · 무음 대기 · 준비 메모 · 상대 안내
                swEcoMode.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.ecoMode = checked
                    TranslatorRuntime.onEcoSettingChanged()
                }
                swPronGuide.setOnCheckedChangeListener { _, checked -> TranslatorRuntime.prefs.pronGuideOn = checked }
                swPartnerNotice.setOnCheckedChangeListener { _, checked -> TranslatorRuntime.prefs.partnerNoticeOn = checked }
                for ((sp, b) in ttsSpeedButtons) {
                    b.setOnClickListener {
                        TranslatorRuntime.prefs.ttsSpeed = sp
                        refreshCaption()
                    }
                }
                for ((v, b) in ttsVoiceButtons) {
                    b.setOnClickListener {
                        TranslatorRuntime.prefs.ttsVoice = v
                        refreshCaption()
                    }
                }
                for ((key, b) in listenButtons) {
                    b.setOnClickListener {
                        TranslatorRuntime.prefs.listeningRange = key
                        // v1.8 S2-T02: 세션 중 듣기 범위 변경을 마이크 루프 VAD·청커에 즉시 반영
                        TranslatorRuntime.onListeningRangeChanged()
                        refreshCaption()
                    }
                }
                for ((mode, b) in idleButtons) {
                    b.setOnClickListener {
                        TranslatorRuntime.prefs.idlePauseMode = mode
                        refreshCaption()
                    }
                }
                swGlassesLink.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.glassesLinkOn = checked
                    if (checked) TranslatorRuntime.startLink() else TranslatorRuntime.stopLink()
                }
                swAutoPush.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.autoPushGlasses = checked
                    tvAutoPushState.text = UiPolicy.autoPushNote(checked)
                }
                for ((mode, b) in toneButtons) {
                    b.setOnClickListener {
                        TranslatorRuntime.prefs.toneMode = mode
                        refreshCaption()
                    }
                }
                swOnDeviceOnly.setOnCheckedChangeListener { _, checked -> TranslatorRuntime.prefs.onDeviceOnly = checked }
                swSecureFlag.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.secureFlag = checked
                    if (checked) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                swNightMode.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.nightMode = checked
                    TranslatorRuntime.sendStatus()
                }
                swSessionLog.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.sessionLogOn = checked
                    refreshCaption()
                }
                // v1.5: 전화 통역 · 데이터 절약 · 야외 · 조용한 곳 · 기록함 · 보존 기간
                swCallTranslation.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.setCallTranslationMode(checked)
                    refreshV15Status()
                }
                swDataSaver.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.dataSaverOn = checked
                    TranslatorRuntime.onDataSaverChanged()
                    refreshV15Status()
                }
                swLiveTranslate.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.setLiveTranslate(checked)
                }
                // v1.8.6 ① ② ③ ⑤ ⑧: 실시간 동시통역 세부 설정
                swDualPrewarm.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.dualLivePrewarmOn = checked
                    refreshV15Status()
                }
                swLowBacklog.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.liveLowBacklogOn = checked
                    refreshV15Status()
                }
                swFastChunk50.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.liveFastChunk50On = checked
                    refreshV15Status()
                }
                swOutdoor.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.outdoorMode = checked
                    TranslatorRuntime.onOutdoorChanged()
                    refreshV15Status()
                }
                swQuiet.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.setQuietMode(checked)
                    refreshV15Status()
                }
                swArchive.setOnCheckedChangeListener { _, checked ->
                    TranslatorRuntime.prefs.archiveOn = checked
                    TranslatorRuntime.archiveCleanupExpired()
                    TranslatorRuntime.refreshArchiveCount()
                    refreshV15Status()
                }
                for ((days, b) in archiveButtons) {
                    b.setOnClickListener {
                        TranslatorRuntime.prefs.archiveRetentionDays = days
                        TranslatorRuntime.archiveCleanupExpired()
                        TranslatorRuntime.refreshArchiveCount()
                        refreshV15Status()
                    }
                }
            }
            PANEL_PHRASES -> {
                if (::etFavSearch.isInitialized) {
                    etFavSearch.addTextChangedListener(object : android.text.TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                        override fun afterTextChanged(s: android.text.Editable?) {
                            favQuery = s?.toString().orEmpty()
                            refreshPhrases()
                        }
                    })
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
            PANEL_PHRASES -> refreshPhrases()
            PANEL_API -> refreshApi()
            PANEL_UPDATE -> refreshUpdate()
            PANEL_SUPPORT -> refreshSupport()
        }
    }

    private fun refreshCaption() {
        val prefs = TranslatorRuntime.prefs
        for ((path, b) in micButtons) styleChip(b, path == prefs.micPath)
        for ((mode, b) in micSourceButtons) styleChip(b, mode == prefs.micSourceMode)
        for ((g, b) in genderButtons) styleChip(b, g == prefs.speakerGender)
        tvMicNote.text = prefs.micPath.note + if (prefs.micPath.warning.isNotBlank()) "\n${prefs.micPath.warning}" else ""
        tvMicNote.setTextColor(col(if (prefs.micPath == MicPath.HFP) R.color.warn_text else R.color.dim))
        if (pretripLang.isBlank()) pretripLang = TranslatorRuntime.effectiveOfflineLang()
        for ((code, b) in pretripButtons) styleChip(b, code == pretripLang)
        if (::tvPretripStatus.isInitialized) refreshPretripStatus()
        for ((key, b) in fontButtons) styleChip(b, key == prefs.fontSizeKey)
        swTts.isChecked = prefs.ttsOn
        swAutoContinue.isChecked = prefs.autoContinue3s
        swEarbudOnly.isChecked = prefs.earbudOnly
        tvUsageReport.text = TranslatorRuntime.usageTracker.usageReportText(System.currentTimeMillis(), prefs.modelId) + "\n(모델: ${prefs.modelId})"
        swAutoDetect.isChecked = prefs.autoDetect
        if (etModelId.text.isNullOrBlank()) etModelId.setText(prefs.modelId)
        refreshModelNote()
        swGlassesLink.isChecked = prefs.glassesLinkOn
        swAutoPush.isChecked = prefs.autoPushGlasses
        tvAutoPushState.text = UiPolicy.autoPushNote(prefs.autoPushGlasses)
        keepApiKeyHiding()
        for ((mode, b) in toneButtons) styleChip(b, mode == prefs.toneMode)
        if (etPartnerName.text.isNullOrEmpty() && prefs.partnerName.isNotBlank()) etPartnerName.setText(prefs.partnerName)
        if (etPartnerRelation.text.isNullOrEmpty() && prefs.partnerRelation.isNotBlank()) etPartnerRelation.setText(prefs.partnerRelation)
        if (etGlossary.text.isNullOrEmpty() && prefs.glossary.isNotBlank()) etGlossary.setText(prefs.glossary)
        swOnDeviceOnly.isChecked = prefs.onDeviceOnly
        swSecureFlag.isChecked = prefs.secureFlag
        swNightMode.isChecked = prefs.nightMode
        swEcoMode.isChecked = prefs.ecoMode
        swPronGuide.isChecked = prefs.pronGuideOn
        swPartnerNotice.isChecked = prefs.partnerNoticeOn
        for ((sp, b) in ttsSpeedButtons) styleChip(b, sp == prefs.ttsSpeed)
        for ((v, b) in ttsVoiceButtons) styleChip(b, v == prefs.ttsVoice)
        for ((key, b) in listenButtons) styleChip(b, key == prefs.listeningRange)
        for ((mode, b) in idleButtons) styleChip(b, mode == prefs.idlePauseMode)
        if (::etPrepNote.isInitialized && !etPrepNote.hasFocus() && etPrepNote.text.isNullOrEmpty() && TranslatorRuntime.prepNote.isNotBlank()) {
            etPrepNote.setText(TranslatorRuntime.prepNote)
        }
        if (::tvPrepNoteState.isInitialized) {
            tvPrepNoteState.text = when {
                TranslatorRuntime.prepNote.isBlank() -> "지금 준비 메모 없음 — 세션 종료 시 초기화 · 저장 누른 것만 기기에 남습니다"
                prefs.prepNotePersist -> "준비 메모 ${TranslatorRuntime.prepNote.length}자 · 기기에 저장됨"
                else -> "준비 메모 ${TranslatorRuntime.prepNote.length}자 · 이번 세션에만 (기기에 저장 안 됨)"
            }
        }
        swSessionLog.isChecked = prefs.sessionLogOn
        val logCount = TranslatorRuntime.sessionLogEntries().size
        tvLogSummary.text = "세션 기록: ${logCount}건 · ${if (prefs.sessionLogOn) "기록 켜짐" else "기록 꺼짐(옵트인)"}"
        // v1.3 ⑦: 세션 요약 버튼 상태 · 저장된 요약 카드
        if (::btnSummarize.isInitialized) {
            val canSummarize = prefs.sessionLogOn && logCount > 0 && !TranslatorRuntime.summaryBusy
            btnSummarize.isEnabled = canSummarize
            btnSummarize.alpha = if (canSummarize || TranslatorRuntime.summaryBusy) 1f else 0.45f
            val summary = TranslatorRuntime.sessionSummary
            tvSummarySetting.text = when {
                TranslatorRuntime.summaryBusy -> "요약을 만드는 중이에요…"
                summary != null -> com.balni.translator.shared.session.SessionSummarizer.formatCard(summary)
                !prefs.sessionLogOn -> "세션 기록을 먼저 켜야 요약할 수 있어요"
                logCount == 0 -> "기록이 쌓이면 세션 대화 요약을 만들 수 있어요"
                else -> "기록 ${logCount}건 — [📝 세션 대화 요약 만들기]를 누르세요"
            }
        }
        refreshCrashSummary()
        refreshV15Status()
    }

    private fun keepApiKeyHiding() {
        // API 패널이 아닐 때는 아무 일도 하지 않는다
    }

    /** 옵트인 세션 기록을 SRT/VTT/CSV 파일로 만들어 공유 시트로 내보낸다 */
    private fun exportSessionLog(ext: String) {
        val entries = TranslatorRuntime.sessionLogEntries()
        if (entries.isEmpty()) {
            Toast.makeText(this, "내보낼 세션 기록이 없습니다 — '세션 대화 기록'을 켜고 통역하세요", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val text = SessionLogExporter.format(entries, ext)
            val dir = File(cacheDir, "logs").apply { if (!exists()) mkdirs() }
            val file = File(dir, SessionLogExporter.fileName(System.currentTimeMillis(), ext))
            file.writeText(text, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val mime = when (ext) {
                SessionLogExporter.CSV_EXT -> "text/csv"
                SessionLogExporter.VTT_EXT -> "text/vtt"
                else -> "application/x-subrip"
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "세션 기록 내보내기 ($ext)"))
        } catch (e: Exception) {
            Toast.makeText(this, "내보내지 못했습니다: ${e.message}", Toast.LENGTH_SHORT).show()
        }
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
        if (!TranslatorRuntime.prefs.keyStoreEncrypted) {
            tvKeyWarning.text = "⚠ 이 기기에서는 암호화 저장소를 쓸 수 없어 앱 전용 저장소에 보관합니다."
            tvKeyWarning.visibility = View.VISIBLE
        }
        btnToggleApiKey.text = ApiKeyFieldPolicy.toggleLabel(apiKeyVisible)
        btnCopyApiKey.text = ApiKeyFieldPolicy.BUTTON_COPY
        tvApiSaved.text = ""
        if (::tvFeedbackUploadStatus.isInitialized) {
            val tok = TranslatorFeedbackSettings.token(this)
            val pending = TranslatorVoiceFeedback.pendingCount(this)
            tvFeedbackUploadStatus.text = "저장소 ${TranslatorFeedbackSettings.repo()} · 업로드 대기 ${pending}건 · 토큰 " +
                (if (tok.isNotBlank()) "설정됨" else "없음") +
                (if (TranslatorFeedbackSettings.lastResult.isNotBlank()) " · 마지막 결과: ${TranslatorFeedbackSettings.lastResult}" else "")
        }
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
