package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.1 폰·안경 실행 완결성·기능 정적 감사 — 권한 요청 · `[queries]` · 프라이버시 초기화 ·
 * `mic_req off` · `chunk.seq` 검증 · 펌업 버전 갱신 순서 · TTS 원문 금지 · 적응형 VAD · 오디오 포커스 ·
 * 캡티브 포털 · 온디바이스 전용 · SAFETY · 2지선다 UI · 세션 기록 내보내기.
 */
class V11PhoneAuditTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone/$name").readText()
    private fun glassesSrc(name: String): String = projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()
    private val phoneManifest: String get() = projectFile("phone", "src/main/AndroidManifest.xml").readText()

    @Test fun `런타임 권한 요청 - RECORD_AUDIO · BLUETOOTH_CONNECT · POST_NOTIFICATIONS 와 거부 시 sessionActive 동기화`() {
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("Manifest.permission.RECORD_AUDIO"))
        assertTrue(main.contains("Manifest.permission.BLUETOOTH_CONNECT"))
        assertTrue(main.contains("Manifest.permission.POST_NOTIFICATIONS"))
        assertTrue(main.contains("registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions())"))
        assertTrue(main.contains("ensureRuntimePermissions"))
        assertTrue(main.contains("abortSessionForPermission"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("fun abortSessionForPermission(reason: String)"))
        assertTrue(rt.contains("sessionActive = false"))
        // 설정 화면을 열기 전에도 권한이 없으면 안내 — 시작/턴/직접 입력 모두 ensureRuntimePermissions 사용
        assertTrue(main.contains("ensureRuntimePermissions { TranslatorRuntime.startSession()"))
        assertTrue(main.contains("ensureRuntimePermissions { TranslatorRuntime.chooseMe()"))
        assertTrue(main.contains("ensureRuntimePermissions { TranslatorRuntime.chooseOther()"))
    }

    @Test fun `매니페스트 queries - TTS_SERVICE 와 RecognitionService`() {
        assertTrue(phoneManifest.contains("<queries>"))
        assertTrue(phoneManifest.contains("android.intent.action.TTS_SERVICE"))
        assertTrue(phoneManifest.contains("android.speech.RecognitionService"))
    }

    @Test fun `세션 종료 프라이버시 초기화 - 문맥·페이지·결과·스트립·멱등·prefs last`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val stop = rt.substring(rt.indexOf("fun stopSession()"), rt.indexOf("private fun wipeRecentData()"))
        assertTrue(stop.contains("wipeRecentData()"))
        val wipe = rt.substring(rt.indexOf("private fun wipeRecentData()"), rt.indexOf("fun clearRecentTranslations()"))
        assertTrue(wipe.contains("recentTurns.clear()"))
        assertTrue(wipe.contains("pendingReplies = null"))
        assertTrue(wipe.contains("lastResult = null"))
        assertTrue(wipe.contains("retainedStrip = KeyStrip()"))
        assertTrue(wipe.contains("stripText = \"\""))
        assertTrue(wipe.contains("idempotency.clear()"))
        assertTrue(wipe.contains("prefs.clearRecentTranslations()"))
        assertTrue(wipe.contains("glassesLink?.replayJson = null"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("fun clearRecentTranslations()"))
        for (k in listOf("last_original", "last_korean", "last_pron", "last_badge", "last_engine", "last_at", "session_json")) {
            assertTrue("last 키 초기화 누락: $k", prefs.substring(prefs.indexOf("fun clearRecentTranslations()")).contains(k))
        }
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("btnClearRecent"))
        assertTrue(settings.contains("TranslatorRuntime.clearRecentTranslations()"))
    }

    @Test fun `번역 중 mic_req off · chunk_seq 검증 · 적응형 VAD · 잠금 중 드레인`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val onUtt = rt.substring(rt.indexOf("fun onUtterance("), rt.indexOf("fun submitText("))
        assertTrue("pendingRequest 뒤 안경 마이크 닫기", onUtt.contains("pendingRequest = true") && onUtt.contains("updateGlassesMicRequest()"))
        assertTrue(rt.contains("expectedGlassesSeq"))
        assertTrue(rt.contains("glassesSeq.accept(chunk.seq)"))
        assertTrue(rt.contains("AdaptiveVadDetector"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("AdaptiveVadDetector("))
        assertTrue(svc.contains("rec.read(drainBuf"))
        assertTrue(svc.contains("drainBuf"))
        assertFalse("고정 문턱 VadDetector 를 쓰지 않는다", svc.contains("VadDetector(thresholdRms"))
        assertTrue(svc.contains("requestAudioFocus"))
        assertTrue(svc.contains("abandonAudioFocus"))
    }

    @Test fun `펌업 버전 갱신은 apk_result 성공 후에만 · TTS 내 한국어 원문 금지`() {
        val svc = phoneSrc("TranslatorService.kt")
        val push = svc.substring(svc.indexOf("fun pushGlassesApk("), svc.indexOf("private val mainHandler"))
        assertFalse("전송 직후 lastPushed 를 바로 갱신하면 안 된다", push.contains("lastPushedGlassesVersionCode = release.versionCode"))
        assertTrue(push.contains("pendingPushedGlassesVersionCode = release.versionCode"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        val apkResult = rt.substring(rt.indexOf("Protocol.MessageType.APK_RESULT"), rt.indexOf("private fun replaySessionToGlasses"))
        assertTrue(apkResult.contains("prefs.lastPushedGlassesVersionCode = pendingPushedGlassesVersionCode"))
        assertTrue(apkResult.contains("if (res?.ok == true)"))
        // v1.4 #5: 내 말은 현지어(target_text) TTS, 상대 말은 한국어 번역 TTS — 한국어 원문을 읽지 않는다
        assertTrue(rt.contains("TtsVoice.textForMine(r.targetText, r.pronunciationHangul)"))
        assertTrue(rt.contains("val ttsText = r.translationKo"))
    }

    @Test fun `응답 안전성 - SAFETY 폴백 금지 · 200 파싱 실패 재전송 금지 · 타임아웃 단축`() {
        val gc = phoneSrc("GeminiClient.kt")
        assertTrue(gc.contains("READ_TIMEOUT_MS = NetLatencyPolicy.READ_TIMEOUT_MS"))
        assertTrue(gc.contains("CONNECT_TIMEOUT_MS = NetLatencyPolicy.CONNECT_TIMEOUT_MS"))
        assertTrue(gc.contains("inspectResponse"))
        assertTrue(gc.contains("ins.blocked"))
        assertTrue(gc.contains("KIND_SAFETY"))
        assertTrue(gc.contains("응답 해석 실패 — 재전송하지 않음"))
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("call.errorKind == FallbackPolicy.KIND_SAFETY"))
        assertTrue(repo.contains("if (prefs.onDeviceOnly)"))
        assertTrue(repo.contains("NET_CAPABILITY_VALIDATED"))
        assertTrue(repo.contains("captivePortal = net.captivePortal"))
        assertTrue(repo.contains("toneMode = prefs.toneMode"))
        assertTrue(repo.contains("partnerName = prefs.partnerName"))
        assertTrue(repo.contains("MAX_CONTEXT_TURNS"))
    }

    @Test fun `재연결 replay 중복 제거 · 톤 · 2지선다 · 세션 기록 내보내기 · FLAG_SECURE`() {
        val link = phoneSrc("GlassesLink.kt")
        // v1.2 P1-09: 접속 직후 replayJson 을 보내지 않고 hello 한 경로로만 다시 보낸다
        assertFalse(link.contains("replayJson?.let { sendTo(writer, it); replayJson = null }"))
        assertTrue(link.contains("readLoop(session)"))
        assertTrue(link.contains("var replayJson: String? = null"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("link.replayJson = null"))
        assertTrue(rt.contains("TurnEvent.REPLY_WAIT_OPEN"))
        assertTrue(rt.contains("TurnEvent.REPLY_PICK"))
        assertTrue(rt.contains("fun pickReply(index: Int)"))
        assertTrue(rt.contains("TapMessage.KIND_PICK"))
        assertTrue(rt.contains("FallbackPolicy.MLKIT_NO_CONTEXT_BADGE"))
        assertTrue(rt.contains("SafetyPolicy.badge"))
        assertTrue(rt.contains("appendSessionLog"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("btnReply1"))
        assertTrue(main.contains("TranslatorRuntime.pickReply(0)"))
        assertTrue(main.contains("FLAG_SECURE"))
        assertTrue(main.contains("showLanguageDialog"))
        assertTrue(main.contains("tvMeaning"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("FLAG_SECURE"))
        assertTrue(settings.contains("SessionLogExporter"))
        assertTrue(settings.contains("exportSessionLog"))
        assertTrue(settings.contains("swSessionLog"))
        assertTrue(settings.contains("swOnDeviceOnly"))
        assertTrue(settings.contains("swNightMode"))
        assertTrue(settings.contains("toneChip"))
        assertTrue(settings.contains("btnSavePartner"))
        assertTrue(settings.contains("FileProvider.getUriForFile"))
        val prefs = phoneSrc("Prefs.kt")
        for (key in listOf("tone_mode", "partner_name", "partner_relation", "glossary", "on_device_only", "secure_flag", "night_mode", "session_log_on")) {
            assertTrue("Prefs 저장 키 누락: $key", prefs.contains("\"$key\""))
        }
        assertTrue("glassesLinkOn 기본 ON", prefs.contains("DEFAULT_GLASSES_LINK_ON = true"))
        assertTrue("언어 변경 시 문맥 정리", main.contains("TranslatorRuntime.onTargetLangChanged()"))
        assertTrue("직접 입력 방향 표시", main.contains("직접 입력 — 내 말") && main.contains("직접 입력 — 상대 말"))
        assertTrue("핸들 별도 표시·복사", main.contains("tvHandles") && main.contains("KeyInfoExtractor.handles"))
        assertTrue("상대 보여주기 카드 실시간 갱신", main.contains("liveListener"))
        assertTrue("sessionJson 실제 읽기", rt.contains("SessionCodec.decode(prefs.sessionJson)"))
        assertTrue("autoDetect 뱃지 연동", rt.contains("prefs.autoDetect && r.detectedLang.isNotBlank()"))
        assertTrue("무음 clear 반복 해소", rt.contains("lastSpeechAtMs = 0L"))
        assertTrue("긴 사연 뒤 상대 말 듣기 유지", rt.contains("displayDoneKeepOther"))
        assertTrue("용어집 저장 UI", settings.contains("etGlossary") && settings.contains("btnSaveGlossary"))
        assertTrue("ML Kit 모델 미리 받기", settings.contains("btnMlkitDownload"))
        assertTrue("평문 키 폴백 고지", settings.contains("keyStoreEncrypted"))
        assertTrue("HTTPS 리디렉션 검증", phoneSrc("UpdateManager.kt").contains("HTTPS 가 아닌 리디렉션을 거부"))
        assertTrue("안경 설치 권한 확인", glassesSrc("HudActivity.kt").contains("canRequestPackageInstalls"))
    }

    @Test fun `안경 앱 v1_1 - isEnabled try 이동 · 2지선다 수신 · 원문 로그 제거`() {
        val bt = glassesSrc("BluetoothClient.kt")
        val enabledIdx = bt.indexOf("val adapterEnabled = try { adapter.isEnabled } catch (_: Exception) { false }")
        assertTrue("adapter.isEnabled 를 try 안에서 호출", enabledIdx >= 0)
        assertFalse(bt.contains("if (!adapter.isEnabled)"))
        assertTrue(bt.contains("Protocol.MessageType.REPLY -> onReply"))
        assertTrue(bt.contains("fun sendTap(kind: String = TapMessage.KIND_RESUME, index: Int = -1)"))
        assertFalse(bt.contains("무시: \${line.take(60)}"))
        val activity = glassesSrc("HudActivity.kt")
        assertFalse("자막 원문 로그 금지", activity.contains("message.main.take"))
        assertTrue(activity.contains("message.main.length"))
        val view = glassesSrc("HudView.kt")
        assertTrue(view.contains("replies = state.replyOptions()"))
        assertTrue(view.contains("nightMode = state.nightModeForHud()"))
        assertTrue(view.contains("toneLabel = state.status?.tone.orEmpty()"))
    }
}
