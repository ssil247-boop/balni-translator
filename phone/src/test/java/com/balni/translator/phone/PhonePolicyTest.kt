package com.balni.translator.phone

import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.update.ReleaseInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PhonePolicyTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path (cwd=${File(".").absolutePath})")
    }

    // ── 기본값 · 정규화 (설정 복원 누락 0건) ─────────────────────────

    @Test fun `기본 설정값 - 자동펌업 ON · TTS OFF · 폰 마이크 · 모델 Flash-Lite · 후원 링크`() {
        assertTrue(Prefs.DEFAULT_AUTO_PUSH_GLASSES)
        assertFalse(Prefs.DEFAULT_TTS_ON)
        assertEquals("phone", Prefs.DEFAULT_MIC_PATH)
        assertEquals("en", Prefs.DEFAULT_TARGET_LANG)
        assertEquals(3, Prefs.DEFAULT_MAX_LINES)
        assertEquals("gemini-3.5-flash-lite", Prefs.DEFAULT_MODEL_ID)
        assertEquals(DonationPolicy.DEFAULT_LINK, Prefs.DEFAULT_DONATE_LINK)
        assertTrue(DonationPolicy.DEFAULT_LINK.startsWith("https://qr.kakaopay.com/"))
        assertFalse(Prefs.DEFAULT_ONBOARDING_ACCEPTED)
        assertFalse(Prefs.DEFAULT_AUTO_DETECT)
        assertEquals("other", Prefs.DEFAULT_TURN)
        assertEquals(
            listOf("en", "ja", "zh", "zh-tw", "th", "vi", "id", "fr", "de", "es", "it", "pt", "ru", "hi", "nl", "ms", "yue", "ar"),
            Prefs.SUPPORTED_TARGET_LANGS
        )
        assertEquals("auto", Prefs.DEFAULT_TONE_MODE)
        assertFalse(Prefs.DEFAULT_ON_DEVICE_ONLY)
        assertFalse(Prefs.DEFAULT_SECURE_FLAG)
        assertFalse(Prefs.DEFAULT_NIGHT_MODE)
        assertFalse(Prefs.DEFAULT_SESSION_LOG_ON)
    }

    @Test fun `설정 정규화 - 언어·글자 크기`() {
        assertEquals("ja", Prefs.normalizeTargetLang("JA"))
        assertEquals("zh", Prefs.normalizeTargetLang("zh-CN"))
        assertEquals("zh-tw", Prefs.normalizeTargetLang("zh-TW"))
        assertEquals("zh-tw", Prefs.normalizeTargetLang("zh_Hant"))
        assertEquals("th", Prefs.normalizeTargetLang("th"))
        assertEquals("vi", Prefs.normalizeTargetLang("VI"))
        assertEquals("en", Prefs.normalizeTargetLang("xx"))
        assertEquals("en", Prefs.normalizeTargetLang(null))
        // v1.3 ⑧: 자동(기본) · 작게 · 보통 · 크게
        assertEquals("small", Prefs.normalizeFontSizeKey("small"))
        assertEquals("medium", Prefs.normalizeFontSizeKey("medium"))
        assertEquals("large", Prefs.normalizeFontSizeKey("large"))
        assertEquals("auto", Prefs.normalizeFontSizeKey("auto"))
        assertEquals("auto", Prefs.normalizeFontSizeKey("huge"))
        assertEquals("auto", Prefs.normalizeFontSizeKey(null))
        assertEquals(4, Prefs.linesForFontKey("small"))
        assertEquals(3, Prefs.linesForFontKey("medium"))
        assertEquals(2, Prefs.linesForFontKey("large"))
        assertEquals(3, Prefs.linesForFontKey("auto"))
        assertEquals(24f, Prefs.wrapFontPx("small", false), 0.001f)
        assertEquals(36f, Prefs.wrapFontPx("large", false), 0.001f)
    }

    @Test fun `Prefs 소스 - 복원 대상 필드가 모두 SharedPreferences 에 저장된다`() {
        val src = projectFile("phone", "src/main/java/com/balni/translator/phone/Prefs.kt").readText()
        for (key in listOf("target_lang", "auto_detect", "mic_path", "font_size", "max_lines", "tts_on", "model_id",
            "onboarding_accepted", "last_turn", "session_json", "last_original", "last_korean", "last_pron",
            "auto_push_glasses", "glasses_link_on", "donate_link", "usage_requests", "glasses_version_code")) {
            assertTrue("저장 키 누락: $key", src.contains("\"$key\""))
        }
        assertTrue("API 키는 EncryptedSharedPreferences(SecureKeyStore)로 저장해야 한다", src.contains("SecureKeyStore.get"))
        assertFalse("API 키를 평문 prefs 에 putString 하면 안 된다", src.contains("putString(\"gemini_api_key\""))
        val secure = projectFile("phone", "src/main/java/com/balni/translator/phone/SecureKeyStore.kt").readText()
        assertTrue(secure.contains("EncryptedSharedPreferences.create"))
        assertTrue(secure.contains("MasterKey.Builder"))
        assertTrue(secure.contains("AES256_SIV"))
        assertTrue(secure.contains("AES256_GCM"))
    }

    // ── 설정 정책 ────────────────────────────────────────────────────

    @Test fun `API 키 마스킹과 형식 경고`() {
        assertEquals("저장된 키 없음", SettingsPolicy.maskKey(""))
        assertEquals("•••••••• (저장됨)", SettingsPolicy.maskKey("AIza1234"))
        val masked = SettingsPolicy.maskKey("AIzaSyTESTKEY1234567890")
        assertTrue(masked.startsWith("AIza…"))
        assertFalse("원문 키가 요약에 드러나면 안 된다", masked.contains("TESTKEY"))
        assertNull(SettingsPolicy.keyFormatWarning("AIzaSySomething"))
        assertNotNull(SettingsPolicy.keyFormatWarning("sk-openai-key"))
        assertNull(SettingsPolicy.keyFormatWarning(""))
        assertEquals("AIzaabc", SettingsPolicy.normalizeApiKey("  AIzaabc  "))
        assertTrue(SettingsPolicy.apiSaveMessage("AIzaabc").contains("암호화"))
        assertEquals(SettingsPolicy.API_CLEARED_MESSAGE, SettingsPolicy.apiSaveMessage("   "))
    }

    @Test fun `모델 ID 검증 - 종료 모델은 기본값으로`() {
        assertEquals("gemini-3.5-flash-lite", SettingsPolicy.resolveModelId("gemini-2.5-flash"))
        assertEquals("gemini-3.5-flash-lite", SettingsPolicy.resolveModelId("gemini-2.5-pro"))
        assertEquals("gemini-3.5-flash-lite", SettingsPolicy.resolveModelId(""))
        assertEquals("gemini-3.8-flash", SettingsPolicy.resolveModelId("gemini-3.8-flash"))
        assertTrue(SettingsPolicy.modelNote("gemini-2.5-flash").contains("종료"))
        assertTrue(SettingsPolicy.modelNote("gemini-3.5-flash-lite").contains("500"))
        val notes = SettingsPolicy.apiNotes("gemini-3.5-flash-lite")
        assertTrue(notes.any { it.contains("500") })
        assertTrue(notes.any { it.contains("Google 제품 개선") })
        assertTrue(notes.any { it.contains("미국") })
        assertTrue(notes.any { it.contains("ML Kit") })
    }

    @Test fun `API 키 필드 정책 - 보기 숨기기 복사`() {
        assertFalse(ApiKeyFieldPolicy.DEFAULT_VISIBLE)
        assertEquals("👁️ 보기", ApiKeyFieldPolicy.toggleLabel(false))
        assertEquals("🙈 숨기기", ApiKeyFieldPolicy.toggleLabel(true))
        assertTrue(ApiKeyFieldPolicy.nextVisible(false))
        assertFalse(ApiKeyFieldPolicy.nextVisible(true))
        assertEquals(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, ApiKeyFieldPolicy.inputType(true))
        assertEquals(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD, ApiKeyFieldPolicy.inputType(false))
        assertEquals("AIza", ApiKeyFieldPolicy.copyValue(" AIza "))
        assertNull(ApiKeyFieldPolicy.copyValue("   "))
        assertEquals(ApiKeyFieldPolicy.COPIED_MESSAGE, ApiKeyFieldPolicy.copyMessage("AIza"))
        assertEquals(ApiKeyFieldPolicy.NOTHING_TO_COPY_MESSAGE, ApiKeyFieldPolicy.copyMessage(""))
        assertTrue(ApiKeyFieldPolicy.note().contains("펌업 비밀번호"))
        assertEquals("Balni 양방향 통역 API 키", ApiKeyFieldPolicy.CLIP_LABEL)
    }

    @Test fun `펌업 비밀번호 정책 - 해시 검증 · 평문 없음 · 잘못된 입력 거부`() {
        assertTrue(UpdatePasswordPolicy.EXPECTED_HASH.length == 64)
        assertTrue(UpdatePasswordPolicy.EXPECTED_HASH.all { it in "0123456789abcdef" })
        assertFalse(UpdatePasswordPolicy.verify(""))
        assertFalse(UpdatePasswordPolicy.verify(null))
        assertFalse(UpdatePasswordPolicy.verify("0000"))
        assertFalse(UpdatePasswordPolicy.verify("9999"))
        assertFalse(UpdatePasswordPolicy.verify("12345"))
        assertFalse(UpdatePasswordPolicy.verify("abcd"))
        assertFalse(UpdatePasswordPolicy.verify("12 3"))
        assertTrue(UpdatePasswordPolicy.isWellFormed("1234"))
        assertFalse(UpdatePasswordPolicy.isWellFormed("12345"))
        assertFalse(UpdatePasswordPolicy.isWellFormed("123a"))
        assertTrue(UpdatePasswordPolicy.SALT.startsWith("BalniTranslatorUpdateGate"))
        assertEquals(UpdatePasswordPolicy.WRONG_MESSAGE, UpdatePasswordPolicy.resultMessage("9999"))
        assertEquals(UpdatePasswordPolicy.WRONG_MESSAGE, UpdatePasswordPolicy.resultMessage(null))
        // 해시는 실제 비밀번호 원문을 어디에도 담지 않는다
        assertEquals(64, UpdatePasswordPolicy.hashOf("0000").length)
        assertFalse(UpdatePasswordPolicy.EXPECTED_HASH == UpdatePasswordPolicy.hashOf("0000"))
        assertFalse(UpdatePasswordPolicy.EXPECTED_HASH == UpdatePasswordPolicy.hashOf("1234"))
    }

    @Test fun `펌업 비밀번호 게이트는 보기·복사 없이 numberPassword 마스킹`() {
        val gate = projectFile("phone", "src/main/java/com/balni/translator/phone/UpdatePasswordGate.kt").readText()
        assertTrue(gate.contains("TYPE_NUMBER_VARIATION_PASSWORD"))
        assertTrue(gate.contains("InputFilter.LengthFilter"))
        assertTrue(gate.contains("importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO"))
        assertFalse(gate.contains("ApiKeyFieldPolicy"))
        assertFalse(gate.contains("ClipboardManager"))
    }

    @Test fun `마이크 경로 3종 - 기본 폰 · HFP 경고 · 안경 직접 녹음 실기기 미확인`() {
        assertEquals(MicPath.PHONE, MicPath.fromKey(null))
        assertEquals(MicPath.PHONE, MicPath.fromKey("weird"))
        assertEquals(MicPath.GLASSES, MicPath.fromKey("glasses"))
        assertEquals(MicPath.HFP, MicPath.fromKey("hfp"))
        assertTrue(MicPath.GLASSES.usesGlassesMic)
        assertFalse(MicPath.PHONE.usesGlassesMic)
        assertTrue(MicPath.GLASSES.note.contains("실기기 미확인"))
        assertTrue(MicPath.HFP.warning.contains("빔포밍"))
        assertTrue(MicPath.HFP.warning.contains("A2DP"))
        assertFalse(MicPath.HFP.usableForOtherSpeech())
        assertTrue(MicPath.PHONE.usableForOtherSpeech())
        assertEquals("폰", MicPath.PHONE.short)
        assertEquals("안경", MicPath.GLASSES.short)
        assertEquals("HFP", MicPath.HFP.short)
        assertEquals(3, MicPath.all().size)
    }

    @Test fun `후원 정책 - 카카오페이 링크 · 1천원 2천원`() {
        assertEquals(listOf("1,000원", "2,000원"), DonationPolicy.choiceLabels())
        assertEquals(DonationPolicy.DEFAULT_LINK, DonationPolicy.resolveLink(""))
        assertEquals(DonationPolicy.DEFAULT_LINK, DonationPolicy.resolveLink("not a url"))
        assertEquals("https://example.com/x", DonationPolicy.resolveLink("example.com/x"))
        assertTrue(DonationPolicy.confirmMessage(1000).contains("1,000원"))
    }

    @Test fun `UI 정책 - ⚙ 드롭다운 5줄과 심플 메인 문구`() {
        // v1.3 ⑥: ⭐ 자주 쓰는 문장 패널 추가
        assertEquals(5, UiPolicy.MENU.size)
        assertEquals(listOf(UiPolicy.PANEL_CAPTION, UiPolicy.PANEL_PHRASES, UiPolicy.PANEL_API, UiPolicy.PANEL_UPDATE, UiPolicy.PANEL_SUPPORT), UiPolicy.MENU_ORDER)
        assertEquals(5, UiPolicy.POPUP_ROW_IDS.size)
        assertEquals("⚙️ 통역 설정", UiPolicy.menuRow(UiPolicy.PANEL_CAPTION)!!.text)
        assertEquals("⭐ 자주 쓰는 문장", UiPolicy.menuRow(UiPolicy.PANEL_PHRASES)!!.text)
        assertEquals("🔑 API 입력", UiPolicy.menuRow(UiPolicy.PANEL_API)!!.text)
        assertEquals("🔄 펌업 (업데이트)", UiPolicy.menuRow(UiPolicy.PANEL_UPDATE)!!.text)
        assertEquals("☕ 후원하기", UiPolicy.menuRow(UiPolicy.PANEL_SUPPORT)!!.text)
        assertEquals("자동", UiPolicy.fontChipLabel("auto"))
        assertEquals("작게 24px·4줄", UiPolicy.fontChipLabel("small"))
        assertEquals("보통 30px·3줄", UiPolicy.fontChipLabel("medium"))
        assertEquals("크게 36px·2줄", UiPolicy.fontChipLabel("large"))
        assertTrue(UiPolicy.voiceReplyNote().contains("직접 말하기"))
        assertEquals(3, UiPolicy.ONBOARDING_NOTICES.size)
        assertTrue(UiPolicy.ONBOARDING_NOTICES[0].contains("Google") && UiPolicy.ONBOARDING_NOTICES[0].contains("미국"))
        assertTrue(UiPolicy.ONBOARDING_NOTICES[1].contains("학습"))
        assertTrue(UiPolicy.ONBOARDING_NOTICES[2].contains("상대"))
        assertEquals("한↔영", UiPolicy.langChipText("en"))
        assertEquals("한↔일", UiPolicy.langChipText("ja"))
        assertEquals("한↔중", UiPolicy.langChipText("zh"))
        assertEquals("한국어 ↔ 영어", UiPolicy.langPairText("en"))
        assertEquals("[EN → KO] 상대 말", UiPolicy.otherBadge("en"))
        assertTrue(UiPolicy.myBadge("ja").startsWith("[KO → JA]"))
        assertEquals("내 차례", UiPolicy.turnLabel("me"))
        assertEquals("상대 차례", UiPolicy.turnLabel("other"))
        assertTrue(UiPolicy.autoPushNote(true).contains("기본값 ON"))
        assertTrue(UiPolicy.autoPushNote(false).contains("꺼짐"))
        assertTrue(UiPolicy.privacyNote().contains("로그"))
        assertTrue(UiPolicy.benchmarkNote().contains("Even Realities"))
        assertTrue(UiPolicy.benchmarkNote().contains("MentraOS"))
        assertTrue(UiPolicy.partnerCardNote().contains("180°"))
        assertEquals(240, UiPolicy.POPUP_WIDTH_DP)
        assertEquals(-100, UiPolicy.popupXOffset(40, 140))
        assertEquals(5, UiPolicy.POPUP_ROW_COUNT)
    }

    @Test fun `EdgeInsetPolicy - 상태바·내비바·키보드 중 큰 쪽`() {
        val p = EdgeInsetPolicy.padding(80, 48, 0, 0, 600)
        assertEquals(80, p.top)
        assertEquals(600, p.bottom)
        assertEquals(48, EdgeInsetPolicy.padding(80, 48, 0, 0).bottom)
        assertEquals(30, EdgeInsetPolicy.topWithFallback(0, 30))
        assertEquals(80, EdgeInsetPolicy.topWithFallback(80, 30))
    }

    @Test fun `CrashRecorder - 형식과 요약(원문·키 로그 없음)`() {
        val entry = CrashRecorder.formatEntry(1_700_000_000_000L, "main", IllegalStateException("boom"))
        assertTrue(entry.startsWith("═══"))
        assertTrue(entry.contains("thread=main"))
        assertTrue(entry.contains("IllegalStateException"))
        val two = entry + CrashRecorder.formatEntry(1_700_000_001_000L, "worker", RuntimeException("x"))
        val summary = CrashRecorder.summaryOf(two)
        assertTrue(summary.contains("2건"))
        assertEquals("최근 오류 기록 없음", CrashRecorder.summaryOf(""))
        val trimmed = CrashRecorder.trimToMax(two, 400)
        assertTrue(trimmed.toByteArray().size <= 400)
        assertTrue(trimmed.isNotBlank())
        assertFalse("오래된 기록은 잘려야 한다", trimmed.contains("boom"))
        val keptAll = CrashRecorder.trimToMax(two, 100_000)
        assertEquals(2, Regex("═══").findAll(keptAll).count())
    }

    @Test fun `업데이트 저장소 - balni-translator · 자산 접두사`() {
        assertTrue(UpdateManager.RELEASE_API.contains("ssil247-boop/balni-translator/releases/tags/apk-latest"))
        assertEquals("BalniTranslator-Phone-", ReleaseInfo.PHONE_ASSET_PREFIX)
        assertEquals("BalniTranslator-Glasses-", ReleaseInfo.GLASSES_ASSET_PREFIX)
        assertTrue(UpdateManager.PASSWORD_REQUIRED_MESSAGE.contains("비밀번호"))
        assertTrue(GeminiModelPolicy.DEFAULT_MODEL.startsWith("gemini-3.5"))
    }
}
