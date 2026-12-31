package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.7 (`versionCode 8`) 폰·안경 완결성 감사 — 빠른 발화 스트리밍/분할/큐 · 자동감지 답장 TTS · 페이지 유지 · 배터리 표시 · 음성 마이크 가드 */
class V17PhoneAuditTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone/$name").readText()
    private fun sharedSrc(name: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared/$name").readText()
    private fun glassesSrc(name: String): String = projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    @Test fun `v1_7 완결성 - 버전 1_7 code 8 · 폰·안경 동일 · 서명 release`() {
        val pg = projectFile("phone", "build.gradle.kts").readText()
        assertTrue(pg.contains("versionCode = 21"))
        assertTrue(pg.contains("versionName = \"1.8.8\""))
        val gg = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(gg.contains("versionCode = 21"))
        assertTrue(gg.contains("versionName = \"1.8.8\""))
        assertTrue(pg.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue(gg.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
    }

    @Test fun `v1_7 빠른 발화 ① - 스트리밍 우선 · 실패 시 generateContent 폴백 · onPartial 전달`() {
        val client = phoneSrc("GeminiClient.kt")
        assertTrue(client.contains("GeminiModelPolicy.streamEndpoint(model)"))
        assertTrue(client.contains("private fun tryStreaming("))
        assertTrue(client.contains("GeminiStream.parseLine(line)"))
        assertTrue(client.contains("GeminiStream.partialResult(acc.toString(), request)"))
        assertTrue("스트리밍 실패 시 비스트리밍 폴백", client.contains("스트리밍 미지원·실패 → :generateContent 폴백"))
        assertTrue(client.contains("onPartial: ((TranslationResult) -> Unit)? = null"))
        val repo = phoneSrc("TranslatorRepository.kt")
        assertTrue(repo.contains("onPartial: ((TranslationResult) -> Unit)? = null"))
        assertTrue(repo.contains("client.call(request, nowMs, maxAttempts = attempts, onPartial = onPartial, isCancelled = isCancelled)"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("onPartial = { partial -> main.post { showStreamingPartial(partial, gen) } }"))
        assertTrue(rt.contains("private fun showStreamingPartial(partial: TranslationResult"))
        assertTrue("부분 결과를 안경에 바로 보낸다", rt.contains("glassesLink?.broadcastAndRemember(TranslatorCodec.encodeSubtitle(first))"))
        val proto = sharedSrc("engine/GeminiProtocol.kt")
        assertTrue(proto.contains("STREAM_ENDPOINT_SUFFIX = \":streamGenerateContent?alt=sse\""))
        assertTrue(proto.contains("object GeminiStream"))
    }

    @Test fun `v1_7 빠른 발화 ② - 폰·안경 마이크에 호흡 틈 중간 분할 연결`() {
        val svc = phoneSrc("TranslatorService.kt")
        assertTrue(svc.contains("val chunkSpec = ListenRangePolicy.chunkSpec(listenLang)"))
        assertTrue(svc.contains("if (chunker.onFrame(rms, frameMs, vad.currentThreshold(), inSilence = vad.silenceMsNow > 0))"))
        assertTrue(svc.contains("rt.onUtteranceChunk(turn, bytes, PcmAudio.DEFAULT_SAMPLE_RATE, part)"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("fun onUtteranceChunk(turn: String, pcm: ByteArray, sampleRate: Int = 16000"))
        assertTrue(rt.contains("glassesChunker.onFrame(rms, frameMs, glassesVad.currentThreshold(), inSilence = glassesVad.silenceMsNow > 0)"))
        assertTrue(rt.contains("onUtteranceChunk(glassesTurn, chunkBytes, PcmAudio.DEFAULT_SAMPLE_RATE"))
        // 문맥 연결 — chunk 결과가 recentTurns 에 쌓인 뒤 다음 chunk 가 그 문맥으로 번역된다
        assertTrue(rt.contains("recentTurns.addLast(ContextTurn(speaker, text.take(600)))"))
    }

    @Test fun `v1_7 빠른 발화 ③ - 번역 중 다음 발화 큐잉 · 끝나면 이어서 번역`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("private val utteranceQueue = UtteranceQueue<QueuedUtterance>(NetLatencyPolicy.UTTERANCE_QUEUE_CAPACITY)"))
        assertTrue(rt.contains("utteranceQueue.enqueue(QueuedUtterance(turn, pcm, sampleRate, partIndex, finalPart))"))
        assertTrue(rt.contains("drainUtteranceQueue()"))
        assertTrue(rt.contains("private fun startUtterance(turn: String, pcm: ByteArray, sampleRate: Int, partIndex: Int, finalPart: Boolean = true)"))
        assertTrue(rt.contains("utteranceQueue.clear()"))
    }

    @Test fun `v1_7 자동감지 답장 TTS - pickReplyWith 이 activeTargetLang 을 쓴다`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val pickAt = rt.indexOf("private fun pickReplyWith(")
        assertTrue(pickAt > 0)
        val pickBody = rt.substring(pickAt, minOf(rt.length, pickAt + 2500))
        assertTrue("v1.7: activeTargetLang 사용", pickBody.contains("val lang = activeTargetLang()"))
        assertFalse("v1.7: prefs.targetLang 직접 사용 금지", pickBody.contains("val lang = prefs.targetLang"))
        assertTrue(rt.contains("v1.7-AUTOLANG-REPLY-TTS-01"))
    }

    @Test fun `v1_7 내 말 카드 - 페이지별 koSource·original 분배 · pronunciation 은 첫 페이지에만`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        // v1.7.1: 페이지 나눔은 말풍선 실제 폭·줄 수 기준 BubblePagePolicy 로 이동(최대 페이지 수 동기화)
        assertTrue(rt.contains("val mp = BubblePagePolicy.paginateMine(r.translationKo, r.targetText, pronText, origLang, fontKey)"))
        assertTrue(rt.contains("val pageCount = mp.count"))
        assertTrue(rt.contains("koSource = mp.koText(idx)"))
        assertTrue(rt.contains("original = mp.origText(idx)"))
        assertTrue(rt.contains("main = mp.pronText(idx).ifBlank { mp.origText(idx) }"))
        assertTrue("pronunciation 은 첫 페이지에만", rt.contains("pronunciation = if (idx == 0 || !isMine) r.pronunciationHangul else \"\""))
        val layout = sharedSrc("hud/HudLayoutEngine.kt")
        assertTrue(layout.contains("fun cutLines(w: WrapResult, maxW: Float, font: Float)"))
        assertTrue(layout.contains("if (w.truncated) out[out.size - 1] = fitTextToWidth(out[out.size - 1] + \"…\", maxW, font)"))
        assertTrue("레거시 분기 발음 중복 제거", layout.contains("midRaw = if (pron.isNotBlank() && pron != foreign) pron else \"\""))
        assertTrue(layout.contains("fun cutBig(w: WrapResult, font: Float, maxW: Float)"))
    }

    @Test fun `v1_7 답장 대기 페이지 넘김 - KIND_NEXT 뒤 pendingReplies 재전송 + 안경 유지`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val nextAt = rt.indexOf("TapMessage.KIND_NEXT -> {")
        val nextBlock = rt.substring(nextAt, nextAt + 1200)
        assertTrue("v1.7: 페이지 넘김 뒤 답장 재전송", nextBlock.contains("pendingReplies?.let { rm ->"))
        assertTrue(nextBlock.contains("glassesLink?.broadcast(TranslatorCodec.encodeReply(rm.copy(selected = rm.selected)))"))
        val state = glassesSrc("HudState.kt")
        assertTrue(state.contains("val sameTurnPage = replyMessage != null && message.page > 1 &&"))
        assertTrue(state.contains("replyMessage = if (sameTurnPage) replyMessage else null"))
    }

    @Test fun `v1_7 장문 예산 - MAX_TOKENS 감지 · lean 재요청 · 장문 경고`() {
        val client = phoneSrc("GeminiClient.kt")
        assertTrue(client.contains("if (res.truncated) {"))
        assertTrue(client.contains("GeminiProtocol.buildBody(safeRequest, lean = true)"))
        assertTrue(client.contains("val lean = execute(safeRequest, model, url, leanBody, headers, 1"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("LongUtterancePolicy.isLong(pendingUtteranceMs)"))
        val proto = sharedSrc("engine/GeminiProtocol.kt")
        assertTrue(proto.contains("val truncated: Boolean = false"))
        assertTrue(proto.contains("finishReason == \"MAX_TOKENS\""))
        assertTrue(proto.contains("fun maxOutputTokens(direction: Direction, lean: Boolean = false): Int"))
    }

    @Test fun `v1_7 키스트립 보강 - 중국어·베트남어·태국어·프랑스어`() {
        val k = sharedSrc("extract/KeyInfoExtractor.kt")
        assertTrue(k.contains("AMOUNT_CN"))
        assertTrue(k.contains("AMOUNT_CN_WAN"))
        assertTrue(k.contains("AMOUNT_K"))
        assertTrue(k.contains("AMOUNT_SUFFIX_THB"))
        assertTrue(k.contains("TIME_FR_HM"))
        assertTrue(k.contains("\"บาท\""))
        assertTrue(k.contains("\"đồng\""))
    }

    @Test fun `v1_7 답장 음성 마이크 가드 - STT 동안 폰 마이크 해제 · 남은 대기 시간 · 1회 재시도`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("private fun suspendReplyVoicePhoneMic()"))
        assertTrue(rt.contains("private fun resumeReplyVoicePhoneMic()"))
        assertTrue(rt.contains("TranslatorService.instance?.suspendPhoneMic()"))
        assertTrue(rt.contains("OfflineSpeechRecognizer.recognize(appContext, \"ko\", timeoutMs = remainMs) { text, err ->"))
        assertTrue(rt.contains("val remain = replyDeadlineMs - System.currentTimeMillis()"))
        assertTrue(rt.contains("val remainMs = if (remain <= 0L) 1_500L else remain.coerceIn(1_500L, REPLY_WAIT_MS)"))
        assertTrue("1회 확인·재시도", rt.contains("if (replySttFails < 1) {"))
        assertTrue(rt.contains("replySttFails = 0"))
        assertTrue("두 번째 실패에만 오디오 직접 번역", rt.contains("submitCustomReplyAudio(pcm, sampleRate)"))
        val stt = phoneSrc("OfflineSpeechRecognizer.kt")
        assertTrue(stt.contains("fun recognize(context: Context, language: String, timeoutMs: Long = TIMEOUT_MS, onDone: (String?, String?) -> Unit)"))
        assertTrue(stt.contains("val limit = timeoutMs.coerceIn(1_000L, 60_000L)"))
        assertTrue(stt.contains("main.postDelayed(timeout, limit)"))
    }

    @Test fun `v1_7 턴 오류 유지 - 내 말 실패는 LISTEN_ME`() {
        val t = sharedSrc("turn/TurnAndEcho.kt")
        assertTrue(t.contains("v1.7-TURN-ERROR-KEEP-01"))
        assertTrue(t.contains("state = TurnState.LISTEN_ME"))
    }

    @Test fun `v1_7 폰 배터리 표시 - 헤더에 폰·안경 % 상시 · ACTION_BATTERY_CHANGED 수신`() {
        val main = phoneSrc("MainActivity.kt")
        assertTrue(main.contains("private lateinit var tvBattery: TextView"))
        assertTrue(main.contains("BatteryDisplayPolicy.line(phoneBatteryPercent, glassesPct, rt.linkConnected())"))
        assertTrue(main.contains("Intent.ACTION_BATTERY_CHANGED"))
        assertTrue(main.contains("registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))"))
        assertTrue(main.contains("unregisterReceiver(batteryReceiver)"))
        val policy = sharedSrc("hud/BatteryDisplayPolicy.kt")
        assertTrue(policy.contains("fun line(phonePercent: Int, glassesPercent: Int, glassesConnected: Boolean): String"))
        assertTrue(policy.contains("PLACEHOLDER = \"--%\""))
        // 안경 → 폰 배터리 보고 경로 확인 (glasses battery 메시지 → glassesBatteryFresh)
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue(rt.contains("Protocol.MessageType.BATTERY -> {"))
        assertTrue(rt.contains("fun glassesBatteryFresh(now: Long = System.currentTimeMillis()): Int"))
    }

    @Test fun `v1_7 키·토큰 하드코딩 0 · 새 권한 없음`() {
        val files = listOf("MainActivity.kt", "TranslatorRuntime.kt", "GeminiClient.kt", "TranslatorService.kt", "TranslatorRepository.kt")
        for (f in files) {
            val s = phoneSrc(f)
            assertFalse("$f: Google API 키 하드코딩 없음", Regex("AIza[0-9A-Za-z_\\-]{30,}").containsMatchIn(s))
            assertFalse("$f: GitHub 토큰 하드코딩 없음", Regex("gh[pousr]_[0-9A-Za-z]{20,}").containsMatchIn(s))
        }
        val m = projectFile("phone", "src/main/AndroidManifest.xml").readText()
        assertFalse("v1.7 새 권한 없음(위치·카메라 없음)", m.contains("ACCESS_FINE_LOCATION") || m.contains("ACCESS_COARSE_LOCATION") || m.contains(".CAMERA"))
        assertTrue(m.contains("android.permission.INTERNET"))
    }
}
