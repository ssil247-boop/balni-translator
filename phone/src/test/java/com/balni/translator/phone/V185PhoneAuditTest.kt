package com.balni.translator.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.5 (`versionCode 18`) 소스 계약 감사 —
 *  ① `v1.8.5-LIVE-TARGET-LANG-BY-TURN-01` (P0): Live 대상 언어를 턴에 맞게(`other`→ko · `me`→activeTargetLang) ·
 *     `echoTargetLanguage` 하드코딩 true 제거 · 세대 가드(`liveGeneration`/`liveListenerFor(gen)`) ·
 *     턴 전환 즉시 새 setup 재연결(`syncLiveTargetWithTurn` ← `sendStatus`) · 재개 핸들 규칙
 *  ② `v1.8.5-FOREIGN-REALTIME-VOICE-AND-KO-TEXT-01` (P1, B2~B7): `interrupted` flush · 오디오 백로그 상한 ·
 *     마이크 스레드 비블로킹 송신 큐 · `inputTranscription` 원문 · HUD 모드/배지 분기
 *  ③ `v1.8.5-TRANSLATION-DATA-REFINEMENT-01` (P2): 반복 오류 패턴(언어 혼선·정지 후 잔존·지연·안경 미표시) 회귀 방지
 */
class V185PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    @Test fun `v1_8_5 완결성 - 버전 1_8_5 code 18 · 폰 R8 유지 · 안경 비축소 · 같은 debug 서명 · User-Agent 1_8_5`() {
        val p = projectFile("phone", "build.gradle.kts").readText()
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(p.contains("versionCode = 19"))
        assertTrue(p.contains("versionName = \"1.8.6\""))
        assertTrue(g.contains("versionCode = 19"))
        assertTrue(g.contains("versionName = \"1.8.6\""))
        assertTrue("폰은 R8 축소 유지", p.contains("isMinifyEnabled = true") && p.contains("isShrinkResources = true"))
        assertTrue("안경은 내비와 동일 비축소", g.contains("isMinifyEnabled = false") && g.contains("isShrinkResources = false"))
        assertTrue(p.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue(g.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue("안경 minSdk 28", g.contains("minSdk = 28"))
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue(lp.contains("const val USER_AGENT = \"BalniTranslator/1.8.6\""))
        assertTrue("새 정책 파일 v185", projectFile("shared/src/main/java/com/balni/translator/shared/v185/V185Policy.kt").exists())
    }

    @Test fun `v1_8_5 ① 턴별 대상 언어 - startLiveTranslator · reconnectLiveNow 모두 targetForTurn · GeminiLiveClient 고정 호출 0건`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue("LiveTurnPolicy import", rt.contains("import com.balni.translator.shared.v185.LiveTurnPolicy"))
        val start = rt.substringAfter("fun startLiveTranslator()").substringBefore("fun stopLiveTranslator()")
        assertTrue("시작 시 턴별 대상", start.contains("val desired = LiveTurnPolicy.targetForTurn(turnMachine.turn, activeTargetLang())"))
        assertTrue("새 클라이언트로 연결", start.contains("newLiveClient(key, desired,"))
        assertFalse("v1.8.4 의 activeTargetLang() 고정 제거", rt.contains("GeminiLiveClient(key, activeTargetLang()"))
        val reconnect = rt.substringAfter("private fun reconnectLiveNow()").substringBefore("private fun renewLiveConnection()")
        assertTrue("재연결도 턴별 대상", reconnect.contains("val desired = LiveTurnPolicy.targetForTurn(turnMachine.turn, activeTargetLang())"))
        assertTrue("재개 핸들 규칙", reconnect.contains("LiveTurnPolicy.resumptionHandleFor(liveSetupTarget, desired, liveResumptionHandle)"))
        assertTrue("재연결도 새 클라이언트", reconnect.contains("newLiveClient(key, desired, handle)"))
        assertTrue("liveSetupTarget 상태", rt.contains("@Volatile private var liveSetupTarget: String = \"\""))
        val newClient = rt.substringAfter("private fun newLiveClient(key: String, target: String, handle: String)").substringBefore("private fun syncLiveTargetWithTurn")
        assertTrue("세대 증가", newClient.contains("val gen = ++liveGeneration"))
        assertTrue("세대별 리스너 · 세션 id(v1.8.6 프리웜)", newClient.contains("liveListenerFor(gen, cid)"))
        assertTrue("setup 대상 기록", newClient.contains("liveSetupTarget = target"))
        assertEquals("targetForTurn 호출 3곳(시작·재연결·턴 동기화)", 3, Regex("LiveTurnPolicy\\.targetForTurn\\(turnMachine\\.turn, activeTargetLang\\(\\)\\)").findAll(rt).count())
    }

    @Test fun `v1_8_5 ① B2 세대 가드 - liveListenerFor(gen) 가 onSetupComplete_onText_onAudio_onInput_onInterrupted_onError_onClosed 를 막는다`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val listener = rt.substringAfter("private fun liveListenerFor(gen: Int, cid: Int): GeminiLiveClient.Listener").substringBefore("private fun newLiveClient(")
        for (cb in listOf("onSetupComplete", "onText", "onAudio", "onInput", "onInterrupted", "onGoAway", "onResumption", "onError", "onClosed")) {
            val body = listener.substringAfter("override fun $cb(")
            assertTrue("$cb 세대 가드", body.contains("if (gen != liveGeneration) return"))
        }
        assertTrue("이전 세대 자막은 main.post 안에서도 버린다", listener.contains("main.post { if (gen == liveGeneration && cid == liveActiveCid) onLiveText(text, turnComplete) }"))
        assertTrue("이전 세대 오디오는 재생 전에 버린다", listener.contains("if (gen != liveGeneration) return\n            if (!isActive()) return\n            if (!liveActive || !sessionActive || pendingRequest) return"))
        assertFalse("v1.8.4 의 단일 liveListener 싱글턴 제거", rt.contains("private val liveListener = object : GeminiLiveClient.Listener"))
    }

    @Test fun `v1_8_5 ① 턴 전환 재연결 - syncLiveTargetWithTurn 이 sendStatus 와 liveWatch 에서 불리고, 다르면 새 setup 으로 재연결`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val send = rt.substringAfter("fun sendStatus(text: String = \"\")").substringBefore("/** 안경 직접 녹음 경로일 때만")
        assertTrue("sendStatus 에서 sync 호출", send.contains("syncLiveTargetWithTurn()"))
        val watch = rt.substringAfter("private val liveWatch = object : Runnable {").substringBefore("private fun feedLiveAudio")
        assertTrue("liveWatch 안전망", watch.contains("syncLiveTargetWithTurn()"))

        val sync = rt.substringAfter("private fun syncLiveTargetWithTurn()").substringBefore("private fun reconnectLiveForTurn")
        assertTrue("대상 계산", sync.contains("val desired = LiveTurnPolicy.targetForTurn(turnMachine.turn, activeTargetLang())"))
        assertTrue("같으면 0회", sync.contains("if (!LiveTurnPolicy.needsNewSession(liveSetupTarget, desired)) return"))
        assertTrue("다르면 재연결", sync.contains("reconnectLiveForTurn(desired)"))

        val re = rt.substringAfter("private fun reconnectLiveForTurn(desired: String)").substringBefore("private fun liveListenerFor")
        assertTrue("세대 올림", re.contains("liveGeneration++"))
        assertTrue("재개 핸들 버림", re.contains("liveResumptionHandle = \"\""))
        assertTrue("누적 자막 버림", re.contains("liveTextAcc = null"))
        assertTrue("입력 원문 누적 버림", re.contains("liveInputAcc = null"))
        assertTrue("이전 오디오 flush", re.contains("liveAudioPlayer?.flush()"))
        assertTrue("안경 자막 clear", re.contains("glassesLink?.broadcast(TranslatorCodec.encodeClear())"))
        assertTrue("새 setup 으로 재연결", re.contains("reconnectLiveNow()"))
        assertTrue("전환 안내", re.contains("LiveTurnPolicy.turnSwitchNotice"))
    }

    @Test fun `v1_8_5 ① B7 Live 결과 방향_모드_배지 - liveSetupTarget 으로 상대 말_내 말 분기`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val partial = rt.substringAfter("private fun broadcastLivePartial(clean: String, now: Long)").substringBefore("private fun scheduleLivePartialFlush()")
        assertTrue("부분 자막도 세션 대상으로 분기", partial.contains("val mine = LiveTurnPolicy.isMineSession(liveSetupTarget)"))
        assertTrue("내 말이면 MY_PRON", partial.contains("mode = if (mine) HudMode.MY_PRON else HudMode.OTHER_KO"))
        assertTrue("내 말 배지", partial.contains("UiPolicy.myBadge(lang)"))
        assertTrue("상대 말 배지", partial.contains("UiPolicy.otherBadge(lang)"))
        assertTrue("턴 값 분기", partial.contains("turn = if (mine) LiveTurnPolicy.TURN_ME else LiveTurnPolicy.TURN_OTHER"))
        assertFalse("v1.8.4 의 OTHER_KO 하드코딩 제거", partial.contains("mode = HudMode.OTHER_KO,"))

        val fin = rt.substringAfter("private fun finalizeLiveResult(text: String)").substringBefore("private fun onLiveGoAway")
        assertTrue("세션 대상 분기", fin.contains("val mine = LiveTurnPolicy.isMineSession(liveSetupTarget)"))
        assertTrue("내 말 방향", fin.contains("direction = Direction.KO_TO_TARGET"))
        assertTrue("상대 말 방향", fin.contains("direction = Direction.TARGET_TO_KO"))
        assertTrue("내 말: translationKo = 입력 한국어", fin.contains("translationKo = inputText") && fin.contains("targetText = text"))
        assertTrue("상대 말: translationKo = 번역문", fin.contains("translationKo = text") && fin.contains("targetText = inputText"))
        assertTrue("기록 방향 isMine = mine", fin.contains("appendSessionLog(r, isMine = mine, lang = lang, now = now)"))
        assertTrue("liveBadgeSuffix", fin.contains("LiveTurnPolicy.liveBadgeSuffix()"))
        assertFalse("v1.8.4 의 방향 하드코딩 없음", fin.contains("appendSessionLog(r, isMine = false,"))
    }

    @Test fun `v1_8_5 ② B4 interrupted - onLiveInterrupted 가 오디오 flush · 누적 폐기 · 안경 자막 clear`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val intr = rt.substringAfter("private fun onLiveInterrupted()").substringBefore("private fun showLivePartial")
        assertTrue("재생 버퍼 flush", intr.contains("try { liveAudioPlayer?.flush() } catch (_: Exception) {}"))
        assertTrue("자막 누적 폐기", intr.contains("liveTextAcc = null"))
        assertTrue("입력 누적 폐기", intr.contains("liveInputAcc = null"))
        assertTrue("미리보기 비움", intr.contains("streamingPreview = \"\""))
        assertTrue("스로틀 초기화", intr.contains("streamingThrottle.reset()"))
        assertTrue("안경 clear", intr.contains("glassesLink?.broadcast(TranslatorCodec.encodeClear())"))
        assertTrue("콜백 배선", rt.contains("main.post { if (gen == liveGeneration && cid == liveActiveCid) onLiveInterrupted() }"))
    }

    @Test fun `v1_8_5 ② B3_B6 GeminiLiveClient - 오디오 백로그 600ms 상한 · 마이크 스레드 비블로킹 송신 큐`() {
        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue("백로그 정책 import", client.contains("import com.balni.translator.shared.v185.LiveAudioBacklogPolicy"))
        assertTrue("백로그 바이트 추적", client.contains("private val audioBacklogBytes = AtomicLong(0L)"))
        assertTrue("대기 조각 수", client.contains("private val audioPendingChunks = AtomicInteger(0)"))
        assertTrue("끼어들기 세대", client.contains("@Volatile private var audioEpoch = 0"))
        assertTrue("백로그 판정", client.contains("LiveAudioBacklogPolicy.shouldDropBacklog(aheadMs, maxMs = maxBacklogMs, hasNewer = newer > 0)"))
        assertTrue("건너뛴 조각 계수", client.contains("droppedAudioChunks++"))
        assertTrue("건너뛰면 재생 안 함", client.contains("} else {\n                            listener.onAudio(audio, mime)"))

        assertTrue("송신 큐 정책 import", client.contains("import com.balni.translator.shared.v185.BoundedSendQueue"))
        assertTrue("유한 송신 큐", client.contains("private val sendQueue = BoundedSendQueue<String>(LiveSendQueuePolicy.CAPACITY_FRAMES)"))
        assertTrue("전용 송신 스레드", client.contains("Thread({ sendLoop() }, \"gemini-live-send\")"))
        val sendText = client.substringAfter("private fun sendTextFrame(json: String)").substringBefore("private fun sendLoop()")
        assertTrue("sendTextFrame 은 큐에 넣기만", sendText.contains("sendQueue.offer(json)"))
        assertFalse("sendTextFrame 이 직접 소켓에 쓰지 않는다", sendText.contains("sendFrame(") || sendText.contains("o.write("))
        assertTrue("종료 시 송신 중지", client.contains("senderRunning = false"))
        assertTrue("B4 끼어들기 배선", client.contains("listener.onInterrupted()"))
        assertTrue("B5 입력 원문 배선", client.contains("listener.onInput(ev.inputText)"))
        assertTrue("Listener 에 onInput·onInterrupted", client.contains("fun onInput(text: String) {}") && client.contains("fun onInterrupted() {}"))
    }

    @Test fun `v1_8_5 ② B5 inputTranscription - onLiveInputText 가 liveInputAcc 에 모으고 원문으로 쓴다`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue("입력 누적 상태", rt.contains("private var liveInputAcc: StringBuilder? = null"))
        val inp = rt.substringAfter("private fun onLiveInputText(text: String)").substringBefore("private fun onLiveInterrupted")
        assertTrue("누적", inp.contains("liveInputAcc = it"))
        val fin = rt.substringAfter("private fun finalizeLiveResult(text: String)").substringBefore("private fun onLiveGoAway")
        assertTrue("입력 원문 읽고 비움", fin.contains("val inputText = liveInputAcc?.toString()?.trim().orEmpty()") && fin.contains("liveInputAcc = null"))
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue("LiveServerEvent.inputText", lp.contains("val inputText: String = \"\""))
        assertTrue("inputTranscription 파싱 유지", lp.contains("val inText = sc[\"inputTranscription\"].asMap()?.str(\"text\").orEmpty()"))
        assertTrue("이벤트에 싣는다", lp.contains("inputText = inText"))
    }

    @Test fun `v1_8_5 ③ 회귀 방지 - Live 순서(정지 후 잔존·안경 미표시·언어 혼선) 기존 가드 유지`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        // 언어 혼선: echo=false + 턴별 대상 + 세대 가드가 모두 있어야 한다
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertFalse("echo true 하드코딩 없음", lp.contains("\"echoTargetLanguage\":true"))
        assertTrue("echo 기본값은 LiveTurnPolicy.ECHO_TARGET_LANGUAGE", lp.contains("echoTargetLanguage: Boolean = LiveTurnPolicy.ECHO_TARGET_LANGUAGE"))
        // 정지 후 잔존: 정지·폴백 시 세대·대상·재생기 정리
        val stop = rt.substringAfter("fun stopLiveTranslator()").substringBefore("private fun stopLiveClientOnly()")
        assertTrue("정지 시 세대 올림", stop.contains("liveGeneration++"))
        assertTrue("정지 시 재생기 release", stop.contains("liveAudioPlayer?.release()"))
        val fb = rt.substringAfter("private fun fallbackFromLive(message: String, blockMs: Long)").take(1_400)
        assertTrue("폴백 시 세대·대상 초기화", fb.contains("liveGeneration++") && fb.contains("liveSetupTarget = \"\""))
        // 안경 미표시: 부분 자막·최종 자막 모두 broadcastAndRemember 로 재전송 캐시에 남는다
        assertTrue("부분 자막 기억", rt.contains("glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(sub))"))
        assertTrue("최종 자막 기억", rt.contains("glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(it))"))
        // 지연: 오디오 전용 스레드·저지연 버퍼 유지
        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue(client.contains("Executors.newSingleThreadExecutor"))
        assertTrue(client.contains("PERFORMANCE_MODE_LOW_LATENCY"))
        assertTrue(client.contains("audioPlayback.shutdownNow()"))
    }
}
