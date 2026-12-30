package com.balni.translator.phone

import com.balni.translator.shared.emergency.EmergencyCardPolicy
import com.balni.translator.shared.emergency.MedicalCard
import com.balni.translator.shared.engine.PrepNotes
import com.balni.translator.shared.engine.ProfileEntry
import com.balni.translator.shared.engine.ProfilePackPolicy
import com.balni.translator.shared.hud.QuietModePolicy
import com.balni.translator.shared.lang.LangRegistry
import com.balni.translator.shared.offline.OfflinePhrasePack
import com.balni.translator.shared.session.ConversationArchivePolicy
import com.balni.translator.shared.session.SessionLogExporter
import com.balni.translator.shared.session.TripWipePolicy
import com.balni.translator.shared.turn.CallTranslationPolicy
import com.balni.translator.shared.turn.EchoGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Balni 양방향 통역 v1.5 — 폰 모듈 정적·계약 감사.
 * 소스 배선(런타임·저장소·서비스·매니페스트·화면)과 v1.5 정책 계약을 확인한다.
 */
class V15PhoneAuditTest {

    private fun projectFile(module: String, name: String): File {
        val candidates = listOf(
            File("src/main/$name"), File("$module/src/main/$name"), File("../$module/src/main/$name"),
            File(name), File("$module/$name"), File("../$module/$name")
        )
        return candidates.firstOrNull { it.exists() } ?: error("not found: $module/$name")
    }

    private fun phoneSrc(name: String): String {
        val candidates = listOf(File("src/main/java/com/balni/translator/phone/$name"), File("phone/src/main/java/com/balni/translator/phone/$name"))
        return candidates.first { it.exists() }.readText()
    }

    private fun phoneTestSrc(name: String): String {
        val candidates = listOf(File("src/test/java/com/balni/translator/phone/$name"), File("phone/src/test/java/com/balni/translator/phone/$name"))
        return candidates.first { it.exists() }.readText()
    }

    private fun resource(name: String): String {
        val candidates = listOf(File("src/main/$name"), File("../phone/src/main/$name"), File("phone/src/main/$name"))
        return candidates.first { it.exists() }.readText()
    }

    private fun resDir(): File {
        val candidates = listOf(File("src/main/res"), File("../phone/src/main/res"), File("phone/src/main/res"))
        return candidates.first { it.exists() }
    }

    @Test fun `v1_5 완결성 - 버전 1_5 code 6 · 매니페스트 ACTION_SEND · 권한 추가 없음 · 키 하드코딩 0`() {
        val pg = projectFile("phone", "build.gradle.kts").readText()
        assertTrue(pg.contains("versionCode = 14"))
        assertTrue(pg.contains("versionName = \"1.8.1\""))
        val gg = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(gg.contains("versionCode = 14"))
        assertTrue(gg.contains("versionName = \"1.8.1\""))

        val manifest = resource("AndroidManifest.xml")
        assertTrue("SHARE-IN: ACTION_SEND 필터", manifest.contains("android.intent.action.SEND"))
        assertTrue("SHARE-IN: text/plain", manifest.contains("android:mimeType=\"text/plain\""))
        assertTrue(manifest.contains("android.intent.category.DEFAULT"))
        assertTrue("MAIN/LAUNCHER 유지", manifest.contains("android.intent.category.LAUNCHER"))
        assertTrue(manifest.contains("android:exported=\"true\""))
        // 전화 다이얼은 ACTION_DIAL — CALL_PHONE 권한을 추가하지 않는다
        assertFalse("CALL_PHONE 권한 없음", manifest.contains("android.permission.CALL_PHONE"))

        // API 키 하드코딩 없음 (AIza… 패턴)
        val secret = Regex("AIza[0-9A-Za-z_\\-]{30,}")
        for (f in listOf("TranslatorRuntime.kt", "TranslatorRepository.kt", "GeminiClient.kt", "Prefs.kt", "SettingsActivity.kt", "MainActivity.kt", "HistoryArchiveStore.kt")) {
            assertFalse("키 하드코딩 ${f}", secret.containsMatchIn(phoneSrc(f)))
        }
    }

    @Test fun `v1_5 Prefs - 18개 언어 파생 · 전화통역 기본 OFF · 데이터절약 · 기록함 · 일괄 비우기`() {
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("val SUPPORTED_TARGET_LANGS: List<String> = com.balni.translator.shared.lang.LangRegistry.SUPPORTED_CODES"))
        assertTrue(prefs.contains("val VARIANT_TARGET_LANGS: List<String> = com.balni.translator.shared.lang.LangRegistry.VARIANT_CODES"))
        assertTrue(prefs.contains("fun normalizeTargetLang(code: String?): String = com.balni.translator.shared.lang.LangRegistry.normalize(code)"))
        assertTrue(prefs.contains("DEFAULT_CALL_TRANSLATION_MODE = false"))
        assertTrue(prefs.contains("DEFAULT_DATA_SAVER = false"))
        assertTrue(prefs.contains("DEFAULT_ARCHIVE_ON = false"))
        assertTrue(prefs.contains("DEFAULT_ARCHIVE_RETENTION_DAYS = 90"))
        assertTrue(prefs.contains("DEFAULT_OUTDOOR_MODE = false"))
        assertTrue(prefs.contains("DEFAULT_QUIET_MODE = false"))
        for (k in listOf("callTranslationMode", "dataSaverOn", "archiveOn", "archiveRetentionDays", "medicalCardJson", "profilePackJson",
            "activeProfileId", "offlinePackCacheJson", "outdoorMode", "quietMode", "quietPrevTtsOn", "quietPrevEarbudOnly", "quietPrevEcoOn")) {
            assertTrue("Prefs.$k", prefs.contains("var $k"))
        }
        assertTrue(prefs.contains("fun wipeAllForTrip(): Int"))
        assertTrue(prefs.contains("\"session_json\"") && prefs.contains("\"favorite_phrases_json\"") && prefs.contains("\"offline_pack_cache_json\"") && prefs.contains("\"medical_card_json\""))
        assertEquals(18, Prefs.SUPPORTED_TARGET_LANGS.size)
        assertEquals(listOf("en-GB", "en-AU", "es-419", "pt-BR"), Prefs.VARIANT_TARGET_LANGS)
        // 정규화 계약
        assertEquals("yue", Prefs.normalizeTargetLang("zh-HK"))
        assertEquals("nl", Prefs.normalizeTargetLang("NL"))
        assertEquals("ms", Prefs.normalizeTargetLang("ms_MY"))
        assertEquals("ar", Prefs.normalizeTargetLang("ar"))
        assertEquals("en-GB", Prefs.normalizeTargetLang("en-gb"))
        assertEquals("zh-tw", Prefs.normalizeTargetLang("zh-Hant"))
        assertEquals("en", Prefs.normalizeTargetLang("xx"))
    }

    @Test fun `v1_5 Repository - NET VALIDATED 오판 제거 · 자동감지 언어 전달 · 데이터 절약 글자 우선 · WAV 재전송 금지`() {
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("online = FallbackPolicy.shouldAttemptGemini(hasInternet, validated)"))
        assertTrue("v1.7.2: 캡티브 포털 감지 복원", repo.contains("NET_CAPABILITY_CAPTIVE_PORTAL"))
        assertTrue("VALIDATED=false 만으로 차단하지 않는다", repo.contains("NET_CAPABILITY_INTERNET"))
        assertTrue(repo.contains("NET_CAPABILITY_VALIDATED"))
        assertTrue(repo.contains("NET_CAPABILITY_NOT_METERED"))
        assertTrue(repo.contains("isNetworkRoaming"))
        assertTrue(repo.contains("fun netInfo(): NetInfo"))
        assertTrue(repo.contains("autoDetectedLang: String = \"\""))
        assertTrue(repo.contains("autoLang && direction == Direction.TARGET_TO_KO -> \"auto\""))
        assertTrue("v1.5: 자동 감지 언어로 내 말 번역", repo.contains("autoLang && direction == Direction.KO_TO_TARGET && autoDetectedLang.isNotBlank() -> autoDetectedLang"))
        assertTrue("notValidated 전달", repo.contains("notValidated = !net.validated"))
        assertTrue("오프라인 팩 안내 전달", repo.contains("offlinePackReady = offlinePackReady"))
        assertTrue("데이터 절약 글자 우선 STT", repo.contains("if (dataSaver && audioPcm != null && audioPcm.isNotEmpty()) {"))
        assertTrue(repo.contains("OfflineSpeechRecognizer.recognize(context, sttLang) {"))
        assertTrue("v1.7.2: 차단망·오디오 시도 상한 정책", repo.contains("val attempts = BlockedNetPolicy.attemptsFor(") && repo.contains("dataSaver = dataSaver"))
        assertTrue(repo.contains("client.call(request, nowMs, maxAttempts = attempts, onPartial = onPartial, isCancelled = isCancelled)"))
        assertTrue(repo.contains("DataSaverPolicy.estimateLine(audioSec, textFirst = audioWav == null, textLen = typedText?.length ?: 0)"))
        assertTrue(repo.contains("OfflineSpeechRecognizer.recognize(context, sourceLang)"))
        // GeminiClient maxAttempts
        val client = phoneSrc("GeminiClient.kt")
        assertTrue(client.contains("maxAttempts: Int = BackoffPolicy.MAX_ATTEMPTS"))
        assertTrue(client.contains("val attempts = maxAttempts.coerceIn(1, BackoffPolicy.MAX_ATTEMPTS)"))
        assertTrue(client.contains("if (attempt + 1 >= attempts) break"))
        // EchoGuard 기본 차단
        assertEquals("통화 중에는 마이크를 열지 않습니다", EchoGuard.CALL_BLOCK_REASON)
        assertFalse(EchoGuard().callTranslationMode)
    }

    @Test fun `v1_5 Runtime - 말풍선 필드 · 자동감지 보존 · 기록 상대시간 · 기록함 · 오프라인 팩 · 모드 · 일괄 비우기`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        // AUTO-DETECT-02
        assertTrue(rt.contains("var lang = if (prefs.autoLangMode && autoDetectedLang.isNotBlank()) autoDetectedLang else prefs.targetLang"))
        assertTrue(rt.contains("AutoLangDetect.unsupportedNoticeKeptTranslation(d.detected)"))
        assertTrue(rt.contains("r = r.copy(replySuggestions = emptyList(), followUps = emptyList())"))
        assertFalse("지원 밖 번역을 지우지 않는다", rt.contains("r.copy(translationKo = \"\""))
        assertTrue("감지 언어 전달", rt.contains("autoDetectedLang = autoDetectedLang"))
        assertTrue("프로필 문맥", rt.contains("prepNote = effectivePrepNote()"))
        // 말풍선 데이터
        assertTrue(rt.contains("langName = if (idx == 0) LangRegistry.ttsName(lang) else \"\""))
        assertTrue(rt.contains("koSource = mp.koText(idx)"))
        assertTrue("v1.7.2: 상대 말 원문도 페이지 분배(120자 잘림 완화)", rt.contains("BubblePagePolicy.paginateOtherOriginal(r.targetText, origLang)"))
        assertTrue("태국어 줄바꿈 langTag", rt.contains("BubblePagePolicy.paginateOther(mainRaw, hasReplies, fontKey)") &&
            projectFile("shared", "src/main/java/com/balni/translator/shared/hud/BubblePagePolicy.kt").readText().contains("\"th\""))
        assertTrue(rt.contains("var lang = activeTargetLang()") || rt.contains("val lang = activeTargetLang()"))
        // LOG-TIME
        assertTrue(rt.contains("sessionLogOriginMs = lastActivityAtMs"))
        assertTrue(rt.contains("val relStart = (absStart - origin).coerceAtLeast(0L)"))
        assertTrue(rt.contains("val relEnd = maxOf(now - origin, relStart + 500L)"))
        // ARCHIVE
        assertTrue(rt.contains("if (prefs.archiveOn) {"))
        assertTrue(rt.contains("HistoryArchiveStore.append("))
        assertTrue(rt.contains("fun archiveEntries("))
        assertTrue(rt.contains("fun archiveWipeAll()"))
        assertTrue(rt.contains("fun archiveCleanupExpired()"))
        // OFFLINE PACK
        assertTrue(rt.contains("fun requestOfflinePack()"))
        assertTrue(rt.contains("OfflinePhrasePack.buildBody(lang, model)"))
        assertTrue(rt.contains("OfflinePhrasePack.parseResponse(call.text, lang, now)"))
        assertTrue(rt.contains("fun sendOfflinePhrase(index: Int)"))
        assertTrue("오프라인 재생 API 0회", rt.contains("deliverMineStored("))
        // CALL / QUIET / OUTDOOR / DATA SAVER
        assertTrue(rt.contains("fun setCallTranslationMode(on: Boolean)"))
        assertTrue(rt.contains("echoGuard.setCallTranslationMode(on, now)"))
        assertTrue(rt.contains("private fun checkCallModeAutoOff()"))
        assertTrue(rt.contains("prefs.callTranslationMode = false"))
        assertTrue(rt.contains("CallTranslationPolicy.ENDED_NOTICE"))
        assertTrue(rt.contains("fun setQuietMode(on: Boolean)"))
        assertTrue(rt.contains("QuietModePolicy.applyOn()"))
        assertTrue(rt.contains("QuietModePolicy.applyOff("))
        assertTrue(rt.contains("outdoor = prefs.outdoorMode"))
        assertTrue(rt.contains("bubble = true"))
        assertTrue(rt.contains("quiet = prefs.quietMode"))
        assertTrue(rt.contains("fun onDataSaverChanged()"))
        assertTrue(rt.contains("fun onOutdoorChanged()"))
        // TRIP WIPE / MEDICAL / PROFILE
        assertTrue(rt.contains("fun wipeAllForTrip()"))
        assertTrue(rt.contains("TripWipePolicy.DONE_MESSAGE"))
        assertTrue(rt.contains("fun saveMedicalCard(card: MedicalCard)"))
        assertTrue(rt.contains("fun profiles()"))
        assertTrue(rt.contains("fun addProfile("))
        assertTrue(rt.contains("fun removeProfile(id: String)"))
        assertTrue(rt.contains("fun setActiveProfile(id: String)"))
        // stopSession 에서 전화 통역 모드 리셋 + 세션 시작 시 설정 동기화
        val stop = rt.substring(rt.indexOf("fun stopSession()"), rt.indexOf("private fun wipeRecentData()"))
        assertTrue(stop.contains("echoGuard.setCallTranslationMode(false, System.currentTimeMillis())"))
        assertTrue(stop.contains("prefs.callTranslationMode = false"))
        val start = rt.substring(rt.indexOf("fun startSession()"), rt.indexOf("fun stopSession()"))
        assertTrue(start.contains("echoGuard.setCallTranslationMode(prefs.callTranslationMode, lastActivityAtMs)"))
        assertTrue(start.contains("sessionLogOriginMs = lastActivityAtMs"))
        // HistoryArchiveStore — 날짜별 파일 · 자동 정리 · 전체 삭제
        val store = phoneSrc("HistoryArchiveStore.kt")
        assertTrue(store.contains("File(context.filesDir, DIR)"))
        assertTrue(store.contains("fun cleanupExpired("))
        assertTrue(store.contains("ConversationArchivePolicy.expiredDays("))
        assertTrue(store.contains("fun wipe("))
        assertTrue(store.contains("MAX_PER_DAY = 500"))
    }

    @Test fun `v1_5 Service - 전화 통역 게이트 · 데이터 절약 15초 상한 · 조용한 곳 알림 · 통화 모드 소스`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("rt.echoGuard.callActive && !rt.echoGuard.callTranslationMode"))
        assertTrue(svc.contains("com.balni.translator.shared.audio.DataSaverPolicy.maxUtteranceMs(rt.prefs.dataSaverOn, range.maxUtteranceMs)"))
        assertTrue(svc.contains("rt.prefs.quietMode"))
        assertTrue(svc.contains("☎ 전화 통역 모드"))
        val echo = File("../shared/src/main/java/com/balni/translator/shared/turn/TurnAndEcho.kt").takeIf { it.exists() }
            ?: File("shared/src/main/java/com/balni/translator/shared/turn/TurnAndEcho.kt")
        val e = echo.readText()
        assertTrue(e.contains("var callTranslationMode: Boolean = false"))
        assertTrue(e.contains("fun setCallTranslationMode(on: Boolean, nowMs: Long)"))
        assertTrue(e.contains("callActive && !callTranslationMode -> CALL_BLOCK_REASON"))
        assertTrue("통화 종료 시 자동 OFF", e.contains("callTranslationMode = false"))
    }

    @Test fun `v1_5 MainActivity - 원탭 모드 · 응급 카드 · 오프라인 팩 · 공유 수신 · 18개 언어 + 변이 · 초기화 시각`() {
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("btnQuietMode") && main.contains("btnOutdoorMode") && main.contains("btnCallMode"))
        assertTrue(main.contains("btnEmergency") && main.contains("btnOfflinePack") && main.contains("tvV15Note"))
        assertTrue(main.contains("QuietModePolicy.ONE_TOUCH"))
        assertTrue(main.contains("TranslatorRuntime.setQuietMode(!TranslatorRuntime.prefs.quietMode)"))
        assertTrue(main.contains("TranslatorRuntime.setCallTranslationMode(!TranslatorRuntime.prefs.callTranslationMode)"))
        assertTrue(main.contains("TranslatorRuntime.prefs.outdoorMode = !TranslatorRuntime.prefs.outdoorMode"))
        assertTrue(main.contains("TranslatorRuntime.requestOfflinePack()"))
        assertTrue(main.contains("showOfflinePackDialog()"))
        assertTrue(main.contains("TranslatorRuntime.sendOfflinePhrase(i)"))
        assertTrue(main.contains("showEmergencyCard()"))
        assertTrue("v1.7.2: 국가 선택/지역 감지", main.contains("EmergencyCardPolicy.resolve(lang, rt.prefs.emergencyCountryCode)"))
        assertTrue(main.contains("Intent.ACTION_DIAL"))
        assertTrue(main.contains("EmergencyCardPolicy.dialUri(number)"))
        assertTrue("180° 회전", main.contains("cardView.rotation = if (rotated) 180f else 0f"))
        assertTrue(main.contains("showMedicalCardEdit()"))
        assertTrue("공유 수신", main.contains("override fun onNewIntent(intent: Intent)"))
        assertTrue(main.contains("private fun handleSharedTextIntent(intent: Intent?)"))
        assertTrue(main.contains("intent?.action != Intent.ACTION_SEND"))
        assertTrue(main.contains("Intent.EXTRA_TEXT"))
        assertTrue(main.contains("TranslatorRuntime.submitText(text)"))
        assertTrue("변이 언어", main.contains("Prefs.VARIANT_TARGET_LANGS"))
        assertTrue(main.contains("18개 지원 언어 밖이어도 한국어 번역은 그대로"))
        assertTrue("초기화 시각 기기 시간대", main.contains("UsageMeter.resetNote(now)"))
        assertFalse(main.contains("UsageMeter.resetNote()"))
        assertTrue(main.contains("지금 상대 언어"))
        assertTrue(main.contains("rt.hasOfflinePack(rt.prefs.targetLang)"))
        assertTrue(main.contains("rt.dataSaverNote"))
    }

    @Test fun `v1_5 SettingsActivity - 새 스위치·기록함 검색·내보내기·일괄 비우기·의료 카드·프로필 팩·온디바이스 안내`() {
        val s = phoneSrc("SettingsActivity.kt")
        for (id in listOf("swCallTranslation", "swDataSaver", "swArchive", "swOutdoor", "swQuiet", "archiveChip30", "archiveChip90",
            "archiveChip180", "archiveChipForever", "etArchiveSearch", "btnArchiveSearch", "tvArchiveResult", "btnArchiveCsv", "btnArchiveWipe",
            "btnOfflinePackSetting", "btnTripWipe", "etMedicalBlood", "etMedicalAllergy", "etMedicalMeds", "etMedicalCond", "etMedicalIns",
            "etMedicalContact", "btnSaveMedical", "etProfileLabel", "etProfileName", "etProfileAddr", "etProfileNote", "btnAddProfile",
            "profileList", "tvProfileSummary")) {
            assertTrue("Settings R.id.$id", s.contains("R.id.$id"))
        }
        assertTrue(s.contains("CallTranslationPolicy.SETTING_NOTE"))
        assertTrue(s.contains("OfflinePhrasePack.buttonLabel(label)"))
        assertTrue(s.contains("TranslatorRuntime.requestOfflinePack()"))
        assertTrue(s.contains("private fun confirmTripWipe()"))
        assertTrue(s.contains("TripWipePolicy.CONFIRM_TITLE") && s.contains("TripWipePolicy.CONFIRM_BODY"))
        assertTrue(s.contains("TranslatorRuntime.wipeAllForTrip()"))
        assertTrue(s.contains("private fun exportArchive(ext: String)"))
        assertTrue(s.contains("TranslatorRuntime.archiveEntries(archiveQuery, \"\", \"\")"))
        assertTrue(s.contains("SessionLogExporter.fileName(System.currentTimeMillis(), ext)"))
        assertTrue(s.contains("private fun refreshV15Status()"))
        assertTrue(s.contains("private fun refreshProfiles()"))
        assertTrue(s.contains("TranslatorRuntime.addProfile("))
        assertTrue(s.contains("TranslatorRuntime.saveMedicalCard("))
        assertTrue(s.contains("PrepNotes.WORLD_PRESETS"))
        assertTrue(s.contains("ConversationArchivePolicy.RETENTION_OPTIONS"))
        assertTrue("온디바이스 지원 범위 표시", s.contains("인터넷 없이 폰 안에서만 번역 (한↔영/일/중(간체)만 지원)"))
        assertTrue(s.contains("ML Kit 은 한국어↔영어/일본어/중국어(간체)만 지원합니다"))
        assertTrue(s.contains("swCallTranslation.setOnCheckedChangeListener"))
        assertTrue(s.contains("swQuiet.setOnCheckedChangeListener"))
        assertTrue(s.contains("swArchive.setOnCheckedChangeListener"))
        assertTrue(s.contains("refreshV15Status()"))
        assertTrue(s.contains("EcoModePolicy.OUTDOOR_NOTE"))
        assertTrue(s.contains("QuietModePolicy.NAME"))
    }

    @Test fun `v1_5 리소스 - 새 R_id 전부 ids_xml 에 존재(CompletenessAudit 규칙)`() {
        val ids = resource("res/values/ids.xml")
        val defined = LinkedHashSet<String>()
        Regex("<item name=\"([^\"]+)\" type=\"id\"").findAll(ids).forEach { defined.add(it.groupValues[1]) }
        // 레이아웃·메뉴 XML 에서 @+id/ 로 정의된 것도 포함(CompletenessAudit 과 같은 기준)
        resDir().walkTopDown().filter { it.isFile && (it.extension == "xml") }.forEach { f ->
            Regex("@\\+id/([A-Za-z0-9_]+)").findAll(f.readText()).forEach { defined.add(it.groupValues[1]) }
        }
        val used = LinkedHashSet<String>()
        for (src in listOf(phoneSrc("MainActivity.kt"), phoneSrc("SettingsActivity.kt"))) {
            Regex("R\\.id\\.([A-Za-z0-9_]+)").findAll(src).forEach { used.add(it.groupValues[1]) }
        }
        val missing = used.filter { it !in defined }
        assertTrue("ids.xml 누락: $missing", missing.isEmpty())
        for (need in listOf("btnQuietMode", "btnOutdoorMode", "btnCallMode", "btnEmergency", "btnOfflinePack", "tvV15Note",
            "swCallTranslation", "swDataSaver", "swArchive", "swOutdoor", "swQuiet", "archiveChip30", "archiveChip90", "archiveChip180",
            "archiveChipForever", "btnOfflinePackSetting", "btnTripWipe", "etArchiveSearch", "btnArchiveSearch", "tvArchiveResult",
            "btnArchiveCsv", "btnArchiveWipe", "etMedicalBlood", "etMedicalAllergy", "etMedicalMeds", "etMedicalCond", "etMedicalIns",
            "etMedicalContact", "btnSaveMedical", "etProfileLabel", "etProfileName", "etProfileAddr", "etProfileNote", "btnAddProfile",
            "profileList", "tvProfileSummary")) {
            assertTrue("ids.xml $need", need in defined)
        }
    }

    @Test fun `v1_5 정책 계약 - 응급·오프라인·기록함·프로필·일괄비우기·조용한곳·전화통역 상수`() {
        assertEquals(10, OfflinePhrasePack.COUNT)
        assertTrue(OfflinePhrasePack.buttonLabel("태국어").startsWith("이 나라 오프라인 팩 받기"))
        assertEquals("1669", EmergencyCardPolicy.forLang("th").ambulance)
        assertEquals("CN", EmergencyCardPolicy.forLang("zh").code)
        assertEquals("tel:112", EmergencyCardPolicy.dialUri("112"))
        assertTrue(EmergencyCardPolicy.MEDICAL_TITLE.contains("알레르기"))
        val c = MedicalCard(bloodType = "O+", allergies = "땅콩", insurance = "DB 9999")
        assertEquals(c, EmergencyCardPolicy.decodeMedical(EmergencyCardPolicy.encodeMedical(c)))
        assertEquals(90, ConversationArchivePolicy.normalizeRetention(Prefs.DEFAULT_ARCHIVE_RETENTION_DAYS))
        assertTrue(ConversationArchivePolicy.retentionLabel(180).contains("6개월"))
        assertEquals(SessionLogExporter.CSV_EXT, "csv")
        val list = ProfilePackPolicy.add(emptyList(), ProfileEntry(label = "집주인", name = "김철수", address = "서울"), 1L)
        assertEquals(1, ProfilePackPolicy.decode(ProfilePackPolicy.encode(list)).size)
        assertTrue(PrepNotes.WORLD_PRESETS.size >= 6)
        assertEquals(PrepNotes.PRESETS.size + PrepNotes.WORLD_PRESETS.size, PrepNotes.presetsFor("en").size)
        assertTrue(TripWipePolicy.WIPE_ITEMS.contains("대화 기록함"))
        assertTrue(CallTranslationPolicy.NOTICE.contains("이번 세션"))
        assertEquals("🤫 조용한 곳 모드", QuietModePolicy.ONE_TOUCH)
        assertEquals(18, LangRegistry.SUPPORTED.size)
        assertNotNull(phoneTestSrc("V15PhoneAuditTest.kt"))
    }
}
