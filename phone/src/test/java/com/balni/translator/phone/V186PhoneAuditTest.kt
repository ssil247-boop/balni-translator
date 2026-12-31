package com.balni.translator.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.6 (`versionCode 19`) 소스 계약 감사 —
 *  ① 이중 Live 세션 프리웜(기본 OFF · 단일 폴백) ② 부분 자막 스로틀 35ms ③ 백로그 300ms · 50ms 청크 토글
 *  ④ 폰 상태 줄 지연 계측(첫 글자·첫 음성·백로그) ⑤ 음성 배속(PlaybackParams · TTS 연동 · 간결 지시문)
 *  ⑦ 크래시 가드(poll 인터럽트 · AudioTrack 락 · flush pause+flush · 재기동 크래시 안내)
 *  ⑧ 내 말 턴 안경 스피커 차단(3택) ⑨ 내 말 Live 결과 한글 발음(가나 변환 + 한자 보강)
 */
class V186PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    @Test fun `v1_8_6 완결성 - 버전 1_8_6 code 19 · 폰 R8 · 안경 비축소 · 같은 debug 서명 · User-Agent 1_8_6 · v186 정책 파일`() {
        val p = projectFile("phone", "build.gradle.kts").readText()
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(p.contains("versionCode = 20"))
        assertTrue(p.contains("versionName = \"1.8.7\""))
        assertTrue(g.contains("versionCode = 20"))
        assertTrue(g.contains("versionName = \"1.8.7\""))
        assertTrue("폰은 R8 축소 유지", p.contains("isMinifyEnabled = true") && p.contains("isShrinkResources = true"))
        assertTrue("안경은 내비와 동일 비축소", g.contains("isMinifyEnabled = false") && g.contains("isShrinkResources = false"))
        assertTrue(p.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue(g.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue("안경 minSdk 28", g.contains("minSdk = 28"))
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue(lp.contains("const val USER_AGENT = \"BalniTranslator/1.8.7\""))
        assertTrue("새 정책 파일 v186", projectFile("shared/src/main/java/com/balni/translator/shared/v186/V186Policy.kt").exists())
        // D8 A/B debug 변형 — debug 빌드타입은 debuggable 기본 true(축소 없음), release 와 같은 debug 서명 키
        assertFalse("안경 debug 를 debuggable=false 로 막지 않는다", g.contains("isDebuggable = false"))
    }

    @Test fun `v1_8_6 ② 스로틀 35ms → v1_8_7 16ms - streamingThrottle 이 LiveSubtitleThrottleV187 를 쓴다`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("import com.balni.translator.shared.v187.LiveSubtitleThrottleV187"))
        val block = rt.substringAfter("private val streamingThrottle = com.balni.translator.shared.turn.HudSendThrottle(")
            .substringBefore(")")
        assertTrue("16ms 정책 사용: $block", block.contains("LiveSubtitleThrottleV187.SUBTITLE_THROTTLE_MS"))
        // 최신값 병합·세대 가드 유지
        assertTrue(rt.contains("scheduleLivePartialFlush()"))
        assertTrue(rt.contains("scheduleStreamPartialFlush()"))
        assertTrue("직접 입력 스트리밍 경로 유지", rt.contains("onPartial = { partial -> main.post { showStreamingPartial(partial, gen) } }"))
    }

    @Test fun `v1_8_6 ① 프리웜 - 웜 세션 생성 · 준비된 세션 승격 · 단일 세션 폴백 · 오디오는 활성 세션만`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("private var liveWarmClient: GeminiLiveClient? = null"))
        assertTrue(rt.contains("@Volatile private var liveWarmReady: Boolean = false"))
        assertTrue(rt.contains("@Volatile private var liveActiveCid: Int = 0"))
        assertTrue(rt.contains("private fun startWarmSession(key: String)"))
        assertTrue(rt.contains("private fun stopWarmClientOnly()"))
        val listener = rt.substringAfter("private fun liveListenerFor(gen: Int, cid: Int): GeminiLiveClient.Listener").substringBefore("private fun newLiveClient(")
        assertTrue("세션 id 로 활성 판정", listener.contains("private fun isActive(): Boolean = cid == liveActiveCid"))
        assertTrue("웜 세션 setupComplete 는 준비 표시만", listener.contains("liveWarmReady = true"))
        assertTrue("웜 오류 → 단일 폴백", listener.contains("LiveDualPrewarmPolicy.shouldFallbackToSingle(code)") && listener.contains("livePrewarmDegraded = true"))
        val re = rt.substringAfter("private fun reconnectLiveForTurn(desired: String)").substringBefore("private fun liveListenerFor")
        assertTrue("준비된 웜 세션 승격", re.contains("LiveDualPrewarmPolicy.canPromote(liveWarmReady, liveWarmTarget, desired)"))
        assertTrue("승격 시 재연결 없음", re.contains("liveClient = liveWarmClient") && re.contains("liveActiveCid = liveWarmCid"))
        assertTrue("승격 안내", re.contains("LiveDualPrewarmPolicy.PROMOTE_NOTICE"))
        val start = rt.substringAfter("fun startLiveTranslator()").substringBefore("fun stopLiveTranslator()")
        assertTrue("시작 시 웜 준비", start.contains("startWarmSession(key)"))
        val feed = rt.substringAfter("internal fun feedLiveAudio(").substringBefore("private fun onLiveText(")
        assertTrue("오디오는 활성(liveClient) 세션에만", feed.contains("val c = liveClient") && !feed.contains("liveWarmClient"))
        val stop = rt.substringAfter("fun stopLiveTranslator()").substringBefore("private fun stopLiveClientOnly()")
        assertTrue("정지 시 웜 닫기", stop.contains("stopWarmClientOnly()"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("dualLivePrewarmOn"))
        assertTrue("기본 OFF", prefs.contains("LiveDualPrewarmPolicy.ENABLED_BY_DEFAULT"))
    }

    @Test fun `v1_8_6 ③ 오디오 튜닝 - 백로그 300ms(토글) · 50ms 청크(토글) · 기본 100ms 유지`() {
        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue(client.contains("import com.balni.translator.shared.v186.LiveAudioTuningV186"))
        assertTrue(client.contains("private val frameMs: Int = LiveAudioTuningV186.NORMAL_CHUNK_MS"))
        assertTrue(client.contains("private val maxBacklogMs: Long = LiveAudioTuningV186.MAX_BACKLOG_MS"))
        assertTrue("프레임 크기 = frameMs × 32B", client.contains("private val framer = LiveAudioFramer(frameMs * LiveAudioPolicy.BYTES_PER_MS)"))
        assertTrue("백로그 상한 주입", client.contains("LiveAudioBacklogPolicy.shouldDropBacklog(aheadMs, maxMs = maxBacklogMs, hasNewer = newer > 0)"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("LiveAudioTuningV186.frameMsFor(prefs.liveFastChunk50On)"))
        assertTrue(rt.contains("LiveAudioTuningV186.maxBacklogMsFor(prefs.liveLowBacklogOn)"))
        val prefs = phoneSrc("Prefs.kt")
        assertTrue(prefs.contains("liveLowBacklogOn"))
        assertTrue(prefs.contains("liveFastChunk50On"))
        assertTrue("v1.8.7 부터 50ms 청크 기본 ON", prefs.contains("LiveFastChunkV187.DEFAULT_ON"))
        assertTrue("백로그 토글 기본 ON", prefs.contains("\"live_low_backlog_on\", true"))
    }

    @Test fun `v1_8_6 ④ 지연 계측 - 발화 시작·첫 글자·첫 음성·백로그 실측 · 폰 상태 줄 표시`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("private val liveLatency = LiveLatencyTracker()"))
        assertTrue(rt.contains("liveLatency.onSpeechAudio(now)"))
        assertTrue(rt.contains("liveLatency.onBacklog(c.backlogMs())"))
        assertTrue(rt.contains("liveLatency.onFirstText(System.currentTimeMillis())"))
        assertTrue(rt.contains("liveLatency.onFirstAudio(System.currentTimeMillis())"))
        assertTrue(rt.contains("liveLatency.onTurnComplete()"))
        assertTrue(rt.contains("fun liveLatencyLine(): String"))
        assertTrue(phoneSrc("GeminiLiveClient.kt").contains("fun backlogMs(): Long"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue("폰 상태 줄에 지연 표시", main.contains("rt.liveLatencyLine()") && main.contains("⏱"))
    }

    @Test fun `v1_8_6 ⑤ 음성 배속 - AudioTrack PlaybackParams · 미지원 1_0 폴백 · TTS setSpeechRate 연동`() {
        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue(client.contains("import com.balni.translator.shared.v186.LiveSpeechRatePolicy"))
        assertTrue(client.contains("PlaybackParams().setSpeed(req).setPitch(1.0f)"))
        assertTrue("미지원/예외 1.0× 폴백", client.contains("speedSupported = false") && client.contains("LiveSpeechRatePolicy.FALLBACK_RATE"))
        assertTrue(client.contains("var speechRate: Float"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("liveAudioPlayer?.speechRate = LiveSpeechRatePolicy.rate(prefs.liveSpeechRate)"))
        assertTrue(rt.contains("fun onSpeechRateChanged()"))
        assertTrue("비-Live TTS 배속 연동", rt.contains("private fun ttsRate(): Float = LiveSpeechRatePolicy.combinedTtsRate(TtsVoice.speedRate(prefs.ttsSpeed), prefs.liveSpeechRate)"))
        assertTrue("TTS 호출부가 ttsRate() 를 쓴다", rt.contains("rate = ttsRate(),"))
        assertFalse("옛 TtsVoice.speedRate 직접 호출 제거", rt.contains("rate = TtsVoice.speedRate(prefs.ttsSpeed),"))
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue("TextToSpeech.setSpeechRate 로 전달", svc.contains("engine.setSpeechRate(rate.coerceIn(0.5f, 2.0f))"))
        assertTrue(phoneSrc("Prefs.kt").contains("liveSpeechRate"))
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue("setup 지시문에 간결 구어체", lp.contains("LiveInterpreterToneV187.instruction("))
    }

    @Test fun `v1_8_6 ⑦ 크래시 가드 - poll 인터럽트 · sendLoop 보호 · AudioTrack 락 · flush pause+flush · 재기동 안내`() {
        val queue = sharedSrc("v185/V185Policy.kt")
        val poll = queue.substringAfter("fun poll(timeoutMs: Long)").substringBefore("fun size()")
        assertTrue("poll 이 InterruptedException 을 잡는다", poll.contains("catch (_: InterruptedException)") && poll.contains("return null"))
        val client = phoneSrc("GeminiLiveClient.kt")
        val sendLoop = client.substringAfter("private fun sendLoop()").substringBefore("private fun sendFrame(")
        assertTrue("sendLoop 전체 Throwable 보호", sendLoop.contains("catch (_: Throwable)"))
        assertTrue("실행 거부된 오디오 조각은 버린다(수신 스레드 재생 없음)", !client.substringAfter("} catch (_: Exception) {\n                // v1.8.6 ⑦").substringBefore("}").contains("listener.onAudio"))
        val player = client.substringAfter("class LiveAudioPlayer(")
        assertTrue("AudioTrack 락", player.contains("private val lock = Any()") && player.contains("synchronized(lock)"))
        val flush = player.substringAfter("fun flush()").substringBefore("fun release()")
        assertTrue("flush 는 pause+flush 만(stop 없음)", flush.contains("t.pause()") && flush.contains("t.flush()") && !flush.contains("t.stop()"))
        assertTrue("해제된 트랙 재사용 예외 가드", player.contains("if (e is IllegalStateException) releaseTrackLocked()"))
        assertTrue("play 진입 전 released 확인", player.contains("if (released || routingFailedMuted) return"))
        val crash = phoneSrc("CrashRecorder.kt")
        assertTrue("기록 건수", crash.contains("fun entryCount(context: Context): Int"))
        assertTrue("재기동 안내", crash.contains("fun restartNotice(context: Context, lastShownCount: Int): String"))
        val main = phoneSrc("MainActivity.kt")
        assertTrue("메인 상단 안내", main.contains("CrashRecorder.restartNotice(this, TranslatorRuntime.prefs.lastCrashNoticeCount)"))
        assertTrue(main.contains("TranslatorRuntime.prefs.lastCrashNoticeCount = CrashRecorder.entryCount(this)"))
        assertTrue(phoneSrc("Prefs.kt").contains("lastCrashNoticeCount"))
        // 설정 화면의 자가 크래시 기록 요약 유지
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("CrashRecorder.summary(this)"))
    }

    @Test fun `v1_8_6 ⑧ 내 말 턴 안경 스피커 차단 - onAudio 가 정책을 보고 라우팅 · 설정 3택`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val audio = rt.substringAfter("override fun onAudio(base64: String, mimeType: String)").substringBefore("override fun onGoAway")
        assertTrue(audio.contains("val mineNow = LiveTurnPolicy.isMineSession(liveSetupTarget)"))
        assertTrue(audio.contains("MineTurnAudioPolicy.shouldSilence(mineNow, prefs.mineTurnAudioMode)"))
        assertTrue(audio.contains("liveAudioPlayer?.configureOutput(MineTurnAudioPolicy.preferBuiltinSpeaker(mineNow, prefs.mineTurnAudioMode))"))
        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue("폰 내장 스피커 선호", client.contains("AudioDeviceInfo.TYPE_BUILTIN_SPEAKER"))
        assertTrue(client.contains("t.setPreferredDevice(dev)"))
        assertTrue("라우팅 실패 시 음소거 폴백", client.contains("routingFailedMuted = !ok"))
        val settings = phoneSrc("SettingsActivity.kt")
        assertTrue(settings.contains("mineTurnAudioButtons"))
        assertTrue(settings.contains("TranslatorRuntime.prefs.mineTurnAudioMode = m"))
        assertTrue(phoneSrc("Prefs.kt").contains("mineTurnAudioMode"))
    }

    @Test fun `v1_8_6 ⑨ 내 말 한글 발음 - Live 결과 pronunciationHangul 생성 · 부분 자막 · 안경 3줄 · 한자 보강`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("import com.balni.translator.shared.v186.KanaHangulV186"))
        val fin = rt.substringAfter("private fun finalizeLiveResult(text: String)").substringBefore("private fun onLiveGoAway")
        assertTrue("한글 발음 생성", fin.contains("val pronHangul = if (mine) liveHangulReading(text) else \"\""))
        assertTrue("결과에 pronunciationHangul", fin.contains("pronunciationHangul = pronHangul"))
        assertTrue("mainRaw = 한글 발음", fin.contains("val mainRaw = if (mine) HangulPronunciation.forHud(text, pronHangul) else text"))
        assertTrue("한자 보강 호출", fin.contains("if (mine) requestKanjiReadingIfNeeded(text, lang)"))
        val partial = rt.substringAfter("private fun broadcastLivePartial(clean: String, now: Long)").substringBefore("private fun scheduleLivePartialFlush()")
        assertTrue("부분 자막에도 발음", partial.contains("val pronLive = if (mine) liveHangulReading(clean) else \"\""))
        assertTrue(partial.contains("pronunciation = pronLive"))
        assertTrue(rt.contains("private fun liveHangulReading(text: String): String"))
        assertTrue(rt.contains("private fun requestKanjiReadingIfNeeded(japaneseText: String, lang: String)"))
        assertTrue(rt.contains("private fun applyLiveReadingHint(japaneseText: String, reading: String)"))
        assertTrue(rt.contains("PronHangulV187.needsHint(japaneseText, lang)"))
        assertTrue(rt.contains("PronHangulV187.buildPronRequestJson(japaneseText, lang)"))
        assertTrue(rt.contains("PronHangulV187.parsePronResponse(res.text)"))
        // 늦은 보강 응답이 새 자막을 덮지 않는다(세대 가드)
        assertTrue(rt.contains("seq == liveReadingSeq && gen == liveGeneration"))
        // 안경 3줄은 HudLayoutEngine mineSteps(koSource·original·pronunciation) 가 이미 그린다
        val engine = sharedSrc("hud/HudLayoutEngine.kt")
        assertTrue(engine.contains("val mineSteps = isMine && subtitle.koSource.isNotBlank()"))
    }
}
