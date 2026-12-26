package com.balni.translator.phone

import com.balni.translator.shared.feedback.VoiceFeedbackMeta
import com.balni.translator.shared.feedback.VoiceFeedbackPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Balni 양방향 통역 v1.6 — 폰 모듈 정적·계약 감사.
 *
 * 1. `VOICE-FEEDBACK-TAB-01`: `음성제보` 탭 · 통역 마이크 일시 해제 · AudioRecord+PCM 파이프 STT · `.m4a` · 자동 저장 트리거 · 수동 저장/취소
 * 2. `FEEDBACK-EXIT-UPLOAD-01`: WorkManager 백오프 재시도 · `translator-feedback/` · dedupe · private 검증 · 토큰 미하드코딩 · 시작 enqueueIfPending
 * 3. `REPLY-SPEAKER-TTS-01` / `AUTO-TURN-HANDOFF-10S-01`: 답장 스피커(TTS force) · 10초 카운트 · 자동 화자 전환 · 0.4초 에코 가드
 * 4. `GLASSES-TAP-SPEAKER-SWAP-01`: 안경 1탭 답장 대기 중 즉시 전환(폰 처리부)
 */
class V16PhoneAuditTest {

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

    private fun glassesSrc(name: String): String {
        val candidates = listOf(
            File("src/main/java/com/balni/translator/glasses/$name"), File("glasses/src/main/java/com/balni/translator/glasses/$name"),
            File("../glasses/src/main/java/com/balni/translator/glasses/$name")
        )
        return candidates.first { it.exists() }.readText()
    }

    @Test fun `v1_6 완결성 - 버전 1_6 code 7 · WorkManager 의존성 · 매니페스트 새 Activity 없음 · 토큰 하드코딩 0`() {
        val pg = projectFile("phone", "build.gradle.kts").readText()
        assertTrue("폰 versionCode 8 (v1.7)", pg.contains("versionCode = 8"))
        assertTrue("폰 versionName 1.7", pg.contains("versionName = \"1.7\""))
        assertTrue("WorkManager 의존성", pg.contains("androidx.work:work-runtime-ktx"))
        val gg = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue("안경 versionCode 8 (v1.7)", gg.contains("versionCode = 8"))
        assertTrue("안경 versionName 1.7", gg.contains("versionName = \"1.7\""))

        val manifest = projectFile("phone", "AndroidManifest.xml").readText()
        assertEquals("폰 Activity 는 그대로 2개(탭은 MainActivity 안)", 2, Regex("<activity[\\s\\S]*?(?:/>|</activity>)").findAll(manifest).count())
        // 새 권한을 매니페스트에 직접 추가하지 않는다(기존 SD 카드·위치 권한도 없음)
        assertFalse(manifest.contains("WRITE_EXTERNAL_STORAGE"))
        assertFalse(manifest.contains("CALL_PHONE"))
        // GitHub 토큰·API 키 하드코딩 없음
        val tokenLike = Regex("(ghp_[0-9A-Za-z]{20,}|github_pat_[0-9A-Za-z_]{20,}|AIza[0-9A-Za-z_\\-]{30,})")
        for (f in listOf("VoiceFeedbackRecorder.kt", "TranslatorFeedbackUploadWorker.kt", "M4aAudioEncoder.kt", "TranslatorRuntime.kt",
            "TranslatorService.kt", "MainActivity.kt", "SettingsActivity.kt", "SecureKeyStore.kt", "Prefs.kt", "TranslatorApplication.kt")) {
            assertFalse("비밀값 하드코딩 금지 $f", tokenLike.containsMatchIn(phoneSrc(f)))
        }
    }

    @Test fun `VOICE-FEEDBACK-TAB - 음성제보 탭 · 마이크 일시 해제 · PCM 파이프 STT · m4a 인코딩 · 자동 저장 트리거`() {
        val main = phoneSrc("MainActivity.kt")
        assertTrue("통역/음성제보 탭", main.contains("btnTabTranslate") && main.contains("btnTabFeedback"))
        assertTrue(main.contains("private fun buildFeedbackPanel()"))
        assertTrue(main.contains("private fun switchTab(feedback: Boolean)"))
        assertTrue("탭을 열면 바로 듣기", main.contains("TranslatorVoiceFeedback.start(this)"))
        assertTrue("수동 저장", main.contains("TranslatorVoiceFeedback.saveNow(this@MainActivity)"))
        assertTrue("수동 취소", main.contains("TranslatorVoiceFeedback.cancel()"))

        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("var feedbackMicActive: Boolean = false"))
        assertTrue(rt.contains("fun beginFeedbackMic()"))
        assertTrue(rt.contains("fun endFeedbackMic()"))
        assertTrue("통역 세션은 유지하고 폰 마이크 루프만 일시 해제", rt.contains("TranslatorService.instance?.suspendPhoneMic()"))
        assertTrue(rt.contains("TranslatorService.instance?.resumePhoneMic()"))
        assertTrue("안경 mic_req 도 끈다", rt.contains("val want = sessionActive && !idlePaused && !feedbackMicActive && prefs.micPath.usesGlassesMic"))
        assertTrue("제보 중 통역 발화 무시", rt.contains("if (feedbackMicActive) return"))

        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("fun suspendPhoneMic()"))
        assertTrue(svc.contains("fun resumePhoneMic()"))
        assertTrue("마이크 루프도 제보 중엔 닫힘", svc.contains("!rt.pendingRequest && !rt.idlePaused && !rt.feedbackMicActive"))

        val rec = phoneSrc("VoiceFeedbackRecorder.kt")
        assertTrue("AudioRecord 직접 녹음", rec.contains("AudioRecord(") && rec.contains("MediaRecorder.AudioSource.VOICE_RECOGNITION"))
        assertTrue("API 33+ PCM 파이프로 SpeechRecognizer 에 흘려보냄", rec.contains("ParcelFileDescriptor.createPipe()"))
        assertTrue(rec.contains("RecognizerIntent.EXTRA_AUDIO_SOURCE"))
        assertTrue(rec.contains("RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT"))
        assertTrue(rec.contains("EXTRA_AUDIO_SOURCE_ENCODING"))
        assertTrue(rec.contains("EXTRA_AUDIO_SOURCE_SAMPLING_RATE"))
        assertTrue("API 32 이하 폴백은 onBufferReceived PCM", rec.contains("override fun onBufferReceived(buffer: ByteArray?)"))
        assertTrue("자동 종료 VAD", rec.contains("AdaptiveVadDetector("))
        assertTrue("자동 저장 트리거", rec.contains("VoiceFeedbackPolicy.containsSavePhrase(text)"))
        assertTrue("최종 글에서도 트리거 확인", rec.contains("VoiceFeedbackPolicy.containsSavePhrase(raw)"))
        assertTrue("m4a 인코딩", rec.contains("M4aAudioEncoder.encodePcmToM4a(usePcm, out)"))
        assertTrue("로컬 저장 경로", rec.contains("VoiceFeedbackPolicy.DIR_NAME") && rec.contains("VoiceFeedbackPolicy.fileNameOf(epoch, \"json\")"))
        assertTrue("검토 상태(수동 저장/취소)", rec.contains("FeedbackRecordState.REVIEW"))
        assertTrue("통역 마이크 반납 호출", rec.contains("TranslatorRuntime.beginFeedbackMic()") && rec.contains("TranslatorRuntime.endFeedbackMic()"))
        assertTrue("저장 후 자동 정리", rec.contains("VoiceFeedbackPolicy.pruneLocal(dir)"))
        val enc = phoneSrc("M4aAudioEncoder.kt")
        assertTrue(enc.contains("MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)"))
        assertTrue(enc.contains("MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4"))
        assertTrue("5초 상한", enc.contains("maxLoopMs = 5_000L"))
    }

    @Test fun `FEEDBACK-EXIT-UPLOAD - WorkManager 백오프 · 유니크 작업 · translator-feedback path · dedupe · private 검증 · 시작과 종료 훅`() {
        val up = phoneSrc("TranslatorFeedbackUploadWorker.kt")
        assertTrue(up.contains("class TranslatorFeedbackWorker"))
        assertTrue(up.contains("override fun doWork(): Result"))
        assertTrue("WorkManager 제약", up.contains("NetworkType.CONNECTED"))
        assertTrue("지수 백오프 30초", up.contains("BackoffPolicy.EXPONENTIAL") && up.contains("30, TimeUnit.SECONDS"))
        assertTrue("유니크 작업 KEEP", up.contains("ExistingWorkPolicy.KEEP") && up.contains("enqueueUniqueWork(VoiceFeedbackPolicy.WORK_NAME"))
        assertTrue("실패 시 재시도", up.contains("Result.retry()"))
        assertTrue("private 검증", up.contains("fun isPrivateRepo(repo: String, token: String): Boolean") && up.contains("VoiceFeedbackPolicy.isPrivateRepoJson(body)"))
        assertTrue("업로드 경로 translator-feedback/", up.contains("VoiceFeedbackPolicy.remotePath(") && up.contains("VoiceFeedbackPolicy.contentsApiUrl("))
        assertTrue("중복 방지 dedupe — 원격 존재 확인", up.contains("if (remoteExists(repo, token, remoteJson))"))
        assertTrue("422 중복 처리", up.contains("if (e.code == 422)"))
        assertTrue("성공 시 로컬 삭제", up.contains("removeLocal(jsonFile, audioFile)"))
        assertTrue(".m4a 함께 업로드", up.contains("VoiceFeedbackPolicy.audioNameFor(name, hasAudio)"))
        assertTrue("토큰은 Keystore 에서만", up.contains("SecureKeyStore.get(context.applicationContext ?: context).getFeedbackToken()"))
        assertTrue("공개 저장소 거부 시 success(로컬 보관)", up.contains("BatchResult(0, 0, 0, retry = false)"))
        assertTrue(up.contains("fun enqueueIfPending(context: Context): Boolean"))
        assertTrue(up.contains("fun enqueue(context: Context): Boolean"))

        val ks = phoneSrc("SecureKeyStore.kt")
        assertTrue(ks.contains("KEY_FEEDBACK_TOKEN"))
        assertTrue(ks.contains("fun getFeedbackToken()") && ks.contains("fun setFeedbackToken(value: String)"))
        val app = phoneSrc("TranslatorApplication.kt")
        assertTrue("시작 시 enqueueIfPending", app.contains("TranslatorFeedbackScheduler.enqueueIfPending(this)"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue("앱 종료 시 업로드 예약", main.contains("if (isFinishing) {") && main.contains("TranslatorFeedbackScheduler.enqueueIfPending(applicationContext)"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue("토큰 입력칸", settings.contains("etFeedbackToken") && settings.contains("TranslatorFeedbackSettings.saveToken("))
        assertTrue("업로드 상태 표시", settings.contains("tvFeedbackUploadStatus"))
        // 새 R.id 전부 ids.xml 에 존재
        val ids = projectFile("phone", "src/main/res/values/ids.xml").readText()
        for (id in listOf("btnTabTranslate", "btnTabFeedback", "tvFeedbackStatus", "tvFeedbackText", "btnFeedbackMic", "btnFeedbackSave",
            "btnFeedbackCancel", "tvFeedbackCount", "btnReply1Speak", "btnReply2Speak", "btnReplyCustomSpeak", "etFeedbackToken",
            "btnSaveFeedbackToken", "tvFeedbackUploadStatus", "btnFeedbackUploadNow")) {
            assertTrue("R.id.$id", ids.contains("<item name=\"$id\" type=\"id\""))
        }
        // 정책 계약 값
        assertEquals("translator-feedback", VoiceFeedbackPolicy.REMOTE_FOLDER)
        assertEquals("사설 저장소 기본값", "ssil247-boop/Balni-navi-feedback-", TranslatorFeedbackSettings.repo())
        assertTrue(VoiceFeedbackPolicy.containsSavePhrase("음성저장"))
        assertTrue(VoiceFeedbackPolicy.buildJson(VoiceFeedbackMeta(1L, sttText = "x", hasAudio = false)).contains("\"sttText\":\"x\""))
    }

    @Test fun `REPLY-SPEAKER-TTS · AUTO-TURN-HANDOFF - 스피커 TTS force · 10초 카운트 · 0_4초 에코 가드 · 자동 상대 차례 전환`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        // 10초 대기 + 카운트
        assertTrue(rt.contains("REPLY_WAIT_MS = 10_000L"))
        assertTrue(rt.contains("CUSTOM_REPLY_WAIT_MS = 10_000L"))
        assertTrue(rt.contains("var replyCountdownSec: Int = 0"))
        assertTrue(rt.contains("private fun startReplyCountdown()"))
        assertTrue(rt.contains("count = if (replyCountdownSec > 0) replyCountdownSec else 0"))
        // 스피커 버튼 · TTS 강제 재생
        assertTrue(rt.contains("TapMessage.KIND_SPEAK -> {"))
        assertTrue(rt.contains("fun speakReplyOption(index: Int)"))
        assertTrue(rt.contains("private fun pickReplyWith(index: Int, byVoice: Boolean, bySpeaker: Boolean = false, byReading: Boolean = false)"))
        assertTrue("스피커 버튼은 TTS 설정 OFF 여도 재생", rt.contains("force = true"))
        assertTrue(rt.contains("fun replayLastSpeechForced()"))
        // 자동 화자 전환 + 에코 가드
        assertTrue(rt.contains("REPLY_HANDOFF_ECHO_GUARD_MS = 400L"))
        assertTrue(rt.contains("var replyHandoffPending: Boolean = false"))
        assertTrue(rt.contains("private fun scheduleReplyHandoff(delayMs: Long, noticeAfter: String = \"\")"))
        assertTrue(rt.contains("fun onTtsFinishedForHandoff()"))
        assertTrue(rt.contains("turnMachine.handle(TurnEvent.LONG_PRESS_OTHER)"))
        assertTrue("TTS 끝나도 에코 가드 전에는 마이크를 열지 않는다", rt.contains("&& !echoGuard.ttsPlaying && !replyHandoffPending"))
        assertTrue("직접 발음 완료(byReading)", rt.contains("pickReplyWith(idx, byVoice = true, byReading = true)"))
        assertTrue("스피커 버튼 선택(bySpeaker)", rt.contains("pickReplyWith(index, byVoice = false, bySpeaker = true)"))
        assertTrue("자동 전환 앞 타임아웃", rt.contains("cancelReplyHandoff()"))
        // 안경 원터치 답장 대기 중 즉시 전환(폰 처리)
        assertTrue("KIND_TOGGLE 답장 대기 중 swapToOtherNow", rt.contains("swapToOtherNow()"))
        assertTrue(rt.contains("fun swapToOtherNow()"))
        // 서비스: TTS 종료 훅 · 강제 재생 반환값
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("force: Boolean = false"))
        assertTrue(svc.contains("): Boolean {"))
        assertTrue(svc.contains("if ((!rt.prefs.ttsOn && !force)"))
        assertTrue(svc.contains("rt.onTtsFinishedForHandoff()"))
        // 폰 카드: 내 말 순서 ① 한글 원문 → ② 외국어 원문 → ③ 한글 발음
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("tvMainResult.text = if (mine) {\n                r.translationKo.ifBlank { r.targetText }"))
        assertTrue(main.contains("btnReply1Speak") && main.contains("btnReply2Speak") && main.contains("btnReplyCustomSpeak"))
        assertTrue(main.contains("TranslatorRuntime.speakReplyOption(index)"))
        assertTrue(main.contains("TranslatorRuntime.replayLastSpeechForced()"))
        assertTrue("남은 초 표시", main.contains("· 남은 \${rt.replyCountdownSec}초"))
        // 안경: 스피커 버튼 히트 · 답장 대기 1탭 = 화자 전환
        val hud = glassesSrc("HudActivity.kt")
        assertTrue(hud.contains("hudView.hitTestSpeaker(tapX, tapY)"))
        assertTrue(hud.contains("btClient.sendTap(TapMessage.KIND_SPEAK, speakerIdx)"))
        val view = glassesSrc("HudView.kt")
        assertTrue(view.contains("countdownSec = state.countdownForHud()"))
        assertTrue(view.contains("fun hitTestSpeaker(viewX: Float, viewY: Float, margin: Float = 8f): Int"))
        assertTrue(view.contains("for (btn in frame.buttons)"))
    }
}
