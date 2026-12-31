package com.balni.translator.phone

import android.app.Activity
import android.app.Service
import androidx.appcompat.app.AppCompatActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

/**
 * **앱 실행 완결성 정적 전수 점검** (2026-12-21 공통 가이드라인 — "시뮬레이션할 때 앱 정상작동 여부 완결성도 항상 검토").
 *
 * 1. onCreate → bindViews → wire 순서와 lateinit 초기화 시점(etOpinetKey 형 크래시 0건)
 * 2. XML 레이아웃 R.id · 리소스 타입 일치
 * 3. 설정 저장 → 재시작 복원 필드 누락 0건
 * 4. 권한 거부 · 네트워크 단절 · API 키 공란 · BT 미연결에서도 크래시 없이 안내
 * 5. AndroidManifest 컴포넌트 · FGS 타입 · targetSdk 36 · 버전 정합성
 */
class CompletenessAuditTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path (cwd=${File(".").absolutePath})")
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone/$name").readText()
    private fun glassesSrc(name: String): String = projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()
    private val phoneManifest: String get() = projectFile("phone", "src/main/AndroidManifest.xml").readText()
    private val glassesManifest: String get() = projectFile("glasses", "src/main/AndroidManifest.xml").readText()

    private fun indexOfOrFail(src: String, needle: String, what: String): Int {
        val i = src.indexOf(needle)
        assertTrue("$what 를 찾지 못했습니다: $needle", i >= 0)
        return i
    }

    // ── 1. 생명주기 순서 · lateinit 초기화 시점 ─────────────────────

    @Test fun `MainActivity onCreate 순서 - init → buildRoot → addCallback → refreshUi`() {
        val src = phoneSrc("MainActivity.kt")
        val onCreate = src.substring(indexOfOrFail(src, "override fun onCreate", "MainActivity.onCreate"), indexOfOrFail(src, "override fun onResume", "MainActivity.onResume"))
        val iInit = indexOfOrFail(onCreate, "TranslatorRuntime.init(this)", "init")
        val iSet = indexOfOrFail(onCreate, "setContentView(buildRoot())", "setContentView")
        val iCb = indexOfOrFail(onCreate, "onBackPressedDispatcher.addCallback(this, backCallback)", "OnBackPressedCallback")
        val iUi = indexOfOrFail(onCreate, "refreshUi()", "refreshUi")
        val iEdge = indexOfOrFail(onCreate, "applyEdgeInsets()", "applyEdgeInsets")
        assertTrue("init 이 가장 먼저", iInit < iSet)
        assertTrue("setContentView 후 callback", iSet < iCb)
        assertTrue("buildRoot 후 refreshUi", iSet < iUi)
        assertTrue("refreshUi 전에 inset 적용", iEdge < iUi)
        // refreshUi 는 lateinit 방어가 있어야 한다
        val refresh = src.substring(indexOfOrFail(src, "private fun refreshUi()", "refreshUi body"))
        assertTrue("refreshUi 는 tvStatus 초기화 여부를 먼저 확인해야 한다", refresh.contains("if (!::tvStatus.isInitialized) return"))
    }

    @Test fun `MainActivity lateinit 뷰 필드는 모두 buildRoot 안에서 초기화된다`() {
        val src = phoneSrc("MainActivity.kt")
        val lateinitVars = Regex("private lateinit var (\\w+):").findAll(src).map { it.groupValues[1] }.toList()
        val buildRoot = src.substring(indexOfOrFail(src, "private fun buildRoot()", "buildRoot"), indexOfOrFail(src, "private fun sectionLabel", "sectionLabel"))
        for (name in lateinitVars) {
            if (name == "root") {
                assertTrue("root 는 buildRoot 에서 초기화", buildRoot.contains("root = LinearLayout(this)"))
                continue
            }
            val assigned = Regex("""(?m)^\s*${Regex.escape(name)}\s*=\s""").containsMatchIn(buildRoot) ||
                buildRoot.contains("$name = ") || src.contains("$name = ")
            assertTrue("lateinit 필드 $name 초기화 누락", assigned)
        }
        // MainActivity 의 lateinit 은 root · 뷰뿐 — refreshUi 전에 buildRoot 가 실행되어야 한다
        assertTrue(lateinitVars.isNotEmpty())
    }

    @Test fun `SettingsActivity onCreate 순서 - 셸 → callback → bindViews → wireApiKeyRevealAndCopy → wireEvents → showPanel`() {
        val src = phoneSrc("SettingsActivity.kt")
        val onCreate = src.substring(indexOfOrFail(src, "override fun onCreate(", "SettingsActivity.onCreate"), indexOfOrFail(src, "override fun onResume", "SettingsActivity.onResume"))
        val order = listOf(
            "setContentView(buildShell())",
            "onBackPressedDispatcher.addCallback(this, backCallback)",
            "bindViews()",
            "wireApiKeyRevealAndCopy()",
            "wireEvents()",
            "showPanel()"
        ).map { indexOfOrFail(onCreate, it, it) }
        for (i in 0 until order.size - 1) {
            assertTrue("순서 위반: ${order[i]} < ${order[i + 1]}", order[i] < order[i + 1])
        }
        // wireApiKeyRevealAndCopy 는 bindViews 안이 아니라 onCreate 에서 bindViews 다음에 호출된다
        assertTrue(onCreate.indexOf("wireApiKeyRevealAndCopy()") > onCreate.indexOf("bindViews()"))
        // wireApiKeyRevealAndCopy 는 etApiKey/isInitialized 가드
        val wire = src.substring(indexOfOrFail(src, "private fun wireApiKeyRevealAndCopy()", "wireApiKeyRevealAndCopy"), indexOfOrFail(src, "private fun setApiKeyVisible", "setApiKeyVisible"))
        assertTrue(wire.contains("btnToggleApiKey.setOnClickListener"))
        assertTrue(wire.contains("btnCopyApiKey.setOnClickListener"))
        assertTrue(wire.contains("if (panel != PANEL_API) return"))
        assertTrue(wire.contains("ApiKeyFieldPolicy.nextVisible"))
        // setApiKeyVisible 은 etApiKey 초기화 전 호출(onPause)을 방어한다
        val setVis = src.substring(indexOfOrFail(src, "private fun setApiKeyVisible", "setApiKeyVisible"), indexOfOrFail(src, "private fun copySensitiveToClipboard", "clipboard"))
        assertTrue(setVis.contains("::etApiKey.isInitialized"))
        // onPause 에서 자동 가림
        val onPause = src.substring(indexOfOrFail(src, "override fun onPause()", "onPause"), indexOfOrFail(src, "// ── 공통 UI 도우미", "공통 UI"))
        assertTrue("onPause 자동 가림 누락", onPause.contains("setApiKeyVisible(false)"))
    }

    @Test fun `SettingsActivity bindViews - 패널 4종 뷰를 모두 초기화하고 switchRow 는 null 리스너로 만든다`() {
        val src = phoneSrc("SettingsActivity.kt")
        val bind = src.substring(indexOfOrFail(src, "private fun bindViews()", "bindViews"), indexOfOrFail(src, "private fun bindCaptionPanel", "bindCaptionPanel"))
        for (p in listOf("PANEL_CAPTION -> bindCaptionPanel()", "PANEL_PHRASES -> bindPhrasesPanel()", "PANEL_API -> bindApiPanel()", "PANEL_UPDATE -> bindUpdatePanel()", "PANEL_SUPPORT -> bindSupportPanel()")) {
            assertTrue("패널 분기 누락: $p", bind.contains(p))
        }
        for (fn in listOf("bindCaptionPanel", "bindPhrasesPanel", "bindApiPanel", "bindUpdatePanel", "bindSupportPanel")) {
            assertTrue("$fn 정의 누락", src.contains("private fun $fn()"))
        }
        // 새 Switch 는 리스너를 먼저 비워 둔 뒤 wireEvents 에서 붙인다(초기값 설정 시 저장 덮어쓰기 방지)
        assertTrue(src.contains("setOnCheckedChangeListener(null)"))
    }

    // ── 2. R.id · 리소스 타입 일치 ──────────────────────────────────

    @Test fun `Kotlin 이 쓰는 R_id 가 ids_xml 또는 레이아웃에 모두 존재한다`() {
        val ids = Regex("<item name=\"(\\w+)\" type=\"id\"").findAll(projectFile("phone", "src/main/res/values/ids.xml").readText()).map { it.groupValues[1] }.toSet()
        val layoutIds = Regex("@\\+id/(\\w+)").findAll(projectFile("phone", "src/main/res/layout/popup_settings_menu.xml").readText()).map { it.groupValues[1] }.toSet()
        val known = ids + layoutIds
        val used = Regex("R\\.id\\.(\\w+)").findAll(projectFile("phone", "src/main/java/com/balni/translator/phone/MainActivity.kt").readText() + "\n" +
            projectFile("phone", "src/main/java/com/balni/translator/phone/SettingsActivity.kt").readText()).map { it.groupValues[1] }.toSet()
        assertTrue(used.isNotEmpty())
        for (id in used) {
            assertTrue("R.id.$id 가 ids.xml·레이아웃에 없다", id in known)
        }
        for (rowId in UiPolicy.POPUP_ROW_IDS) {
            assertTrue("팝업 레이아웃에 $rowId 누락", rowId in layoutIds)
        }
        assertEquals(5, UiPolicy.POPUP_ROW_IDS.size)
    }

    @Test fun `리소스 파일 타입 일치 - drawable string color style layout xml`() {
        val resDir = projectFile("phone", "src/main/res")
        val main = projectFile("phone", "src/main/java/com/balni/translator/phone/MainActivity.kt").readText() +
            projectFile("phone", "src/main/java/com/balni/translator/phone/SettingsActivity.kt").readText() +
            projectFile("phone", "src/main/java/com/balni/translator/phone/TranslatorService.kt").readText() +
            projectFile("phone", "src/main/java/com/balni/translator/phone/GlassesLinkService.kt").readText()
        Regex("R\\.drawable\\.(\\w+)").findAll(main).map { it.groupValues[1] }.toSet().forEach { name ->
            val f = File(resDir, "drawable/$name.xml")
            assertTrue("drawable/$name.xml 없음", f.exists())
        }
        Regex("R\\.layout\\.(\\w+)").findAll(main).map { it.groupValues[1] }.toSet().forEach { name ->
            assertTrue("layout/$name.xml 없음", File(resDir, "layout/$name.xml").exists())
        }
        val colorsXml = File(resDir, "values/colors.xml").readText()
        Regex("R\\.color\\.(\\w+)").findAll(main).map { it.groupValues[1] }.toSet().forEach { name ->
            assertTrue("color/$name 없음", colorsXml.contains("name=\"$name\""))
        }
        val stringsXml = File(resDir, "values/strings.xml").readText()
        Regex("R\\.string\\.(\\w+)").findAll(main).map { it.groupValues[1] }.toSet().forEach { name ->
            assertTrue("string/$name 없음", stringsXml.contains("name=\"$name\""))
        }
        val themesXml = File(resDir, "values/themes.xml").readText()
        assertTrue(themesXml.contains("Theme.BalniTranslator"))
        assertTrue(themesXml.contains("PopupMenuItem"))
        val ids = Regex("<item name=\"(\\w+)\" type=\"id\"").findAll(File(resDir, "values/ids.xml").readText()).map { it.groupValues[1] }.toSet()
        val layoutIds = Regex("@\\+id/(\\w+)").findAll(File(resDir, "layout/popup_settings_menu.xml").readText()).map { it.groupValues[1] }.toSet()
        for (r in Regex("R\\.id\\.(\\w+)").findAll(main + phoneSrc("TranslatorRuntime.kt") + phoneSrc("TranslatorService.kt")).map { it.groupValues[1] }.toSet()) {
            // 서비스·리액티비티 밖에서 참조하는 id 는 레이아웃·ids 에 있어야 한다
            if (r !in layoutIds) assertTrue("R.id.$r 없음", r in ids)
        }
    }

    // ── 3. 설정 저장 → 재시작 복원 ─────────────────────────────────

    @Test fun `복원 필드 - Prefs getter 22종이 모두 존재한다`() {
        val src = phoneSrc("Prefs.kt")
        for (prop in listOf("geminiApiKey", "targetLang", "autoDetect", "micPath", "fontSizeKey", "maxLines", "ttsOn",
            "modelId", "onboardingAccepted", "lastTurn", "sessionJson", "lastOriginal", "lastKorean", "lastPron",
            "lastBadge", "lastEngine", "lastAt", "autoPushGlasses", "glassesLinkOn", "glassesVersionCode",
            "glassesVersionName", "lastPushedGlassesVersionCode", "lastUpdateCheckAt", "donateLink", "loadUsage", "saveUsage")) {
            assertTrue("Prefs 누락: $prop", src.contains("var $prop") || src.contains("val $prop") || src.contains("fun $prop"))
        }
        // 마지막 턴과 최근 번역을 맞춰 저장한다
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("prefs.lastTurn = turnMachine.turn"))
        assertTrue(rt.contains("prefs.lastKorean = r.translationKo"))
        assertTrue(rt.contains("prefs.sessionJson = SessionCodec.encode(session)"))
        assertTrue(rt.contains("SessionCodec.decode(prefs.sessionJson)"))
        assertTrue(rt.contains("turnMachine.primeTurn("))
    }

    // ── 4. 실패해도 크래시 0건 — 안내 경로 ─────────────────────────

    @Test fun `권한 거부 · 키 공란 · 오프라인 · BT 미연결 · 재연결 복원 안내`() {
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("apiKeyBlank = apiKey.isBlank()"))
        assertTrue(repo.contains("exhausted = exhausted"))
        assertTrue(repo.contains("online = online"))
        assertTrue(repo.contains("fallbackToMlKit"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue("마이크 생성 실패 안내", svc.contains("폰 마이크를 열지 못했습니다"))
        assertTrue("서비스 시작 오류 catch", svc.contains("통역 서비스 시작 오류"))
        assertTrue("onTimeout 안전 종료", svc.contains("override fun onTimeout"))
        val link = phoneSrc("GlassesLink.kt")
        assertTrue("본드 검증", link.contains("isBondedDevice") && link.contains("bondState == BluetoothDevice.BOND_BONDED"))
        assertTrue("innocuous 본드 거부 로그", link.contains("본드되지 않은 기기"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue("안경 미연결 시 문구", phoneSrc("TranslatorService.kt").contains("안경이 연결되어 있지 않습니다") || rt.contains("안경이 연결"))
        assertTrue("hello 재연결 복원", rt.contains("Protocol.MessageType.HELLO") && rt.contains("replaySessionToGlasses()"))
        assertTrue(rt.contains("Protocol.MessageType.VERSION_INFO"))
        assertTrue(rt.contains("Protocol.MessageType.MIC_CHUNK"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue("빈 직접 입력은 보내지 않는다", main.contains("if (t.isNotBlank())"))
        val glasses = glassesSrc("BluetoothClient.kt")
        assertTrue("BT 없음 처리", glasses.contains("블루투스 없음"))
        assertTrue("연결 재시도", glasses.contains("RECONNECT_DELAY_MS"))
        assertTrue("읽기 오류 catch", glasses.contains("읽기 종료"))
    }

    // ── 5. AndroidManifest · 버전 · FGS · 테마 정합성 ────────────────

    @Test fun `폰 Manifest - Activity Service FGS provider 권한 targetSdk 36`() {
        val m = phoneManifest
        assertTrue(m.contains("android:name=\".TranslatorApplication\""))
        val acts = Regex("<activity[\\s\\S]*?(?:/>|</activity>)").findAll(m).map { it.value }.toList()
        assertEquals("폰 Activity 2개", 2, acts.size)
        val main = acts.first { it.contains(".MainActivity") }
        val settings = acts.first { it.contains(".SettingsActivity") }
        assertTrue(main.contains("android:exported=\"true\""))
        assertTrue(main.contains("android.intent.action.MAIN"))
        assertTrue(settings.contains("android:exported=\"false\""))
        assertTrue(m.contains("android:name=\".TranslatorService\""))
        assertTrue(m.contains("android:name=\".GlassesLinkService\""))
        assertTrue(Regex("TranslatorService[\\s\\S]{0,200}foregroundServiceType=\"microphone\"").containsMatchIn(m))
        assertTrue(Regex("GlassesLinkService[\\s\\S]{0,200}foregroundServiceType=\"connectedDevice\"").containsMatchIn(m))
        assertTrue(m.contains("FileProvider"))
        assertTrue(m.contains("\${applicationId}.fileprovider"))
        for (perm in listOf("RECORD_AUDIO", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MICROPHONE", "FOREGROUND_SERVICE_CONNECTED_DEVICE",
            "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "REQUEST_INSTALL_PACKAGES", "INTERNET", "ACCESS_NETWORK_STATE",
            "POST_NOTIFICATIONS", "MODIFY_AUDIO_SETTINGS")) {
            assertTrue("권한 누락: $perm", m.contains("android.permission.$perm"))
        }
        // Activity·Service 클래스가 실제로 존재하고 상속 관계가 맞다
        assertTrue(AppCompatActivity::class.java.isAssignableFrom(Class.forName("com.balni.translator.phone.MainActivity")))
        assertTrue(AppCompatActivity::class.java.isAssignableFrom(Class.forName("com.balni.translator.phone.SettingsActivity")))
        assertTrue(Service::class.java.isAssignableFrom(Class.forName("com.balni.translator.phone.TranslatorService")))
        assertTrue(Service::class.java.isAssignableFrom(Class.forName("com.balni.translator.phone.GlassesLinkService")))
        assertFalse(Modifier.isAbstract(Class.forName("com.balni.translator.phone.MainActivity").modifiers))
        assertTrue(Activity::class.java.isAssignableFrom(Class.forName("com.balni.translator.phone.SettingsActivity")))
    }

    @Test fun `안경 Manifest 와 빌드 설정 - 권한 · Activity · 서명 release`() {
        val m = glassesManifest
        assertTrue(m.contains("android:name=\".HudActivity\""))
        assertTrue(m.contains("android:exported=\"true\""))
        assertTrue(m.contains("RECORD_AUDIO"))
        assertTrue(m.contains("BLUETOOTH_CONNECT"))
        assertTrue(m.contains("REQUEST_INSTALL_PACKAGES"))
        assertTrue(m.contains("FileProvider"))
        val gb = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(gb.contains("versionCode = 19"))
        assertTrue(gb.contains("versionName = \"1.8.6\""))
        assertTrue(gb.contains("targetSdk = 36"))
        assertTrue(gb.contains("applicationId = \"com.balni.translator.glasses\""))
        assertTrue(gb.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        val pb = projectFile("phone", "build.gradle.kts").readText()
        assertTrue(pb.contains("versionCode = 19"))
        assertTrue(pb.contains("versionName = \"1.8.6\""))
        assertTrue(pb.contains("targetSdk = 36"))
        assertTrue(pb.contains("applicationId = \"com.balni.translator.phone\""))
        assertTrue(pb.contains("androidx.security:security-crypto"))
        assertTrue(pb.contains("com.google.mlkit:translate"))
        assertTrue(pb.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        val hud = glassesSrc("HudActivity.kt")
        assertTrue("HudActivity 는 AppCompatActivity 를 상속한다", hud.contains("class HudActivity : AppCompatActivity()"))
        assertTrue(glassesSrc("HudView.kt").contains("class HudView"))
    }

    @Test fun `뒤로가기 → ⚙️ 드롭다운 복귀 (OnBackPressedCallback · RESULT_OK)`() {
        val main = phoneSrc("MainActivity.kt")
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(main.contains("OnBackPressedCallback"))
        assertTrue(main.contains("onBackPressedDispatcher.addCallback(this, backCallback)"))
        assertTrue(settings.contains("OnBackPressedCallback"))
        assertTrue(settings.contains("onBackPressedDispatcher.addCallback(this, backCallback)"))
        assertTrue(settings.contains("setResult(RESULT_OK)"))
        assertTrue(settings.contains("private fun returnToMenu()"))
        assertTrue("설정 화면 백 버튼도 메뉴 복귀", settings.contains("setOnClickListener { returnToMenu() }"))
        assertTrue(main.contains("registerForActivityResult(ActivityResultContracts.StartActivityForResult())"))
        assertTrue(main.contains("if (result.resultCode == RESULT_OK)"))
        assertTrue(main.contains("showSettingsPopup()"))
    }

    @Test fun `API 키 보안 - 민감 클립보드 · 마스킹 · onPause 가림 · 로그 금지`() {
        val src = phoneSrc("SettingsActivity.kt")
        assertTrue(src.contains("ClipDescription.EXTRA_IS_SENSITIVE"))
        assertTrue(src.contains("PasswordTransformationMethod.getInstance()"))
        assertTrue(src.contains("IMPORTANT_FOR_AUTOFILL_NO"))
        assertTrue(src.contains("setApiKeyVisible(false)"))
        assertTrue(src.contains("ApiKeyFieldPolicy.inputType"))
        val all = listOf("TranslatorRuntime.kt", "TranslatorService.kt", "GeminiClient.kt", "TranslatorRepository.kt", "MainActivity.kt", "SettingsActivity.kt")
            .joinToString("\n") { phoneSrc(it) }
        assertFalse("Log 에 키 원문을 남기면 안 된다", Regex("Log\\.[dwei]\\([^\\n]*geminiApiKey").containsMatchIn(all))
        assertFalse("Log 에 발화 원문을 남기면 안 된다", Regex("Log\\.[dwei]\\([^\\n]*(r\\.translationKo|r\\.targetText|subtitle\\.main|message\\.main)").containsMatchIn(all))
        val gem = phoneSrc("GeminiClient.kt")
        assertTrue("헤더 전송만", gem.contains("GeminiSecurity.headers(key)"))
        assertTrue("URL 에 키 금지 검증", gem.contains("assertSafeUrl(url, key)"))
        assertFalse("URL 에 ?key= 를 붙이면 안 된다", gem.contains("?key="))
        assertTrue("오류 메시지 키 마스킹", gem.contains("maskSecrets"))
    }
}
