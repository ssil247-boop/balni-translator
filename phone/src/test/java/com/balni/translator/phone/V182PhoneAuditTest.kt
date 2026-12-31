package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.2 (`versionCode 15`) 소스 계약 감사 —
 *  ① `v1.8.2-GEMINI-LIVE-WSS-URL-FIX-01`: `java.net.URL` 제거 → URI 파싱 · 업그레이드 응답 코드 · 예외를 삼키지 않고 `onError(0, …)`
 *  ② `v1.8.2-LIVE-AUDIO-LOW-LATENCY-01`: Live 출력 버퍼 400ms→83ms · 오디오 전용 스레드 · 80ms 스로틀 · 즉시 표출 + 마지막 조각 flush
 *  ③ `v1.8.2-GLASSES-BG-HARD-BLACK-01`: 안경 쪽 계약은 V182GlassesTest
 */
class V182PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    @Test fun `v1_8_2 완결성 - 버전 1_8_2 code 15 · 폰 R8 유지 · 안경 비축소 · 같은 debug 서명`() {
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
    }

    @Test fun `v1_8_2 ① GeminiLiveClient - URL_ 호출 제거 · URI 파싱 · 업그레이드 코드 판정 · catch 에서 onError(0)`() {
        val client = phoneSrc("GeminiLiveClient.kt")
        // 원인 코드 제거: java.net.URL 은 wss:// 에서 MalformedURLException
        assertFalse("java.net.URL import 없음", client.contains("import java.net.URL"))
        assertFalse("URL( 호출 없음", Regex("\\bURL\\s*\\(").containsMatchIn(client))
        assertTrue("URI 기반 엔드포인트 파싱", client.contains("val endpoint = LiveEndpointPolicy.parseEndpoint()"))
        assertTrue("호스트·포트로 소켓 연결", client.contains("factory.createSocket(endpoint.host, endpoint.port) as SSLSocket"))
        assertTrue("SSLSocketFactory 사용", client.contains("SSLSocketFactory.getDefault() as SSLSocketFactory"))
        assertTrue("인증서 호스트 이름 검증", client.contains("params.endpointIdentificationAlgorithm = \"HTTPS\""))
        assertTrue("SNI 호스트", client.contains("params.serverNames = listOf(SNIHostName(endpoint.host))"))

        // 업그레이드 응답 코드
        assertTrue(client.contains("val code = LiveEndpointPolicy.httpStatusOf(firstLine)"))
        assertTrue(client.contains("if (!LiveEndpointPolicy.isUpgradeAccepted(firstLine)) {"))
        assertTrue("HTTP 코드를 리스너에 전달", client.contains("listener.onError(code,"))
        assertTrue("성공 로그에 코드", client.contains("Live 업그레이드 성공: HTTP \$code"))

        // catch — 조용한 삼킴 0건
        val catchBlock = client.substringAfter("} catch (e: Exception) {").substringBefore("} finally {")
        assertTrue("예외를 리스너에 반드시 전달", catchBlock.contains("listener.onError(0, LiveSessionPolicy.exceptionMessage(e))"))
        assertTrue("이유 로그", catchBlock.contains("Live 연결 오류: \$reason"))
        assertTrue("종료 사유는 onClosed 로도 전달", client.contains("listener.onClosed(reason)"))

        // 정책 쪽에도 파싱·상태 코드·예외 문구가 있다
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue(lp.contains("fun parseEndpoint(url: String = WS_ENDPOINT): Endpoint"))
        assertTrue(lp.contains("fun httpStatusOf(statusLine: String): Int"))
        assertTrue(lp.contains("fun isUpgradeAccepted(statusLine: String): Boolean"))
        assertTrue(lp.contains("fun exceptionMessage(e: Throwable): String"))
        assertTrue(lp.contains("fun isTransportError(code: Int): Boolean"))
        assertTrue("경로는 문자열 자르기가 아니라 URI 파싱 결과", lp.contains("val path = parseEndpoint().path"))
    }

    @Test fun `v1_8_2 ② 저지연 - 버퍼 축소 · 오디오 전용 스레드 · v1_8_1 폐기 가드 유지`() {
        val client = phoneSrc("GeminiLiveClient.kt")
        assertFalse("옛 400ms 버퍼 공식 제거", client.contains("rate * 2 / 5"))
        assertTrue("버퍼 정책 사용", client.contains(".setBufferSizeInBytes(LiveLowLatencyPolicy.outputBufferBytes(rate, minBuf))"))
        assertTrue("저지연 성능 모드", client.contains(".setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)"))
        assertTrue("오디오 전용 단일 스레드", client.contains("Executors.newSingleThreadExecutor"))
        assertTrue("수신 스레드에서 오디오 재생 분리", client.contains("audioPlayback.execute {"))
        assertTrue("종료 시 오디오 큐 정리", client.contains("audioPlayback.shutdownNow()"))

        // v1.8.1 정지·폐기 가드 유지
        assertTrue("released 가드", client.contains("@Volatile private var released = false"))
        assertTrue("flush()", client.contains("fun flush()"))
        assertTrue("release 에서 flush", client.contains("fun release()") && client.contains("released = true") && client.contains("releaseTrackLocked()"))
        assertTrue("play 시작의 released 가드", client.contains("if (released) return"))

        val low = sharedSrc("v182/V182Policy.kt")
        assertTrue(low.contains("object LiveLowLatencyPolicy"))
        assertTrue(low.contains("const val PARTIAL_THROTTLE_MS = 80L"))
        assertTrue(low.contains("fun outputBufferBytes(sampleRate: Int, minBuf: Int): Int"))
    }

    @Test fun `v1_8_2 ② TranslatorRuntime - 스로틀 80ms · 폰은 도착 즉시 · 마지막 조각 flush · 전송 예외 이유 표시`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertFalse("200ms 스로틀 제거", rt.contains("HudSendThrottle(200L)"))
        assertTrue("v1.8.6 35ms 스로틀 사용(80ms → 35ms)", rt.contains("LiveSubtitleThrottleV186.SUBTITLE_THROTTLE_MS"))

        // Live 자막: 폰 화면은 스로틀 검사보다 먼저 갱신, 걸린 조각은 창 끝에 보낸다
        val livePartial = rt.substringAfter("private fun showLivePartial(text: String)").substringBefore("private fun broadcastLivePartial")
        assertTrue(livePartial.indexOf("streamingPreview = clean") in 0 until livePartial.indexOf("streamingThrottle.shouldSend"))
        assertTrue(livePartial.contains("scheduleLivePartialFlush()"))
        assertTrue(rt.contains("private fun scheduleLivePartialFlush()"))
        assertTrue(rt.contains("private fun broadcastLivePartial(clean: String, now: Long)"))
        assertTrue("창 끝 재전송 예약", rt.contains("streamingThrottle.remainingMs(System.currentTimeMillis()).coerceAtLeast(1L)"))

        // 폴백 스트리밍 부분: 폰 즉시 갱신 + 마지막 조각 flush
        val streamPartial = rt.substringAfter("private fun showStreamingPartial(partial: TranslationResult").substringBefore("private fun streamPartialMain")
        assertTrue(streamPartial.indexOf("streamingPreview = mainRaw") in 0 until streamPartial.indexOf("streamingThrottle.shouldSend"))
        assertTrue(streamPartial.contains("scheduleStreamPartialFlush()"))
        assertTrue(rt.contains("private fun emitStreamingPartial("))
        assertTrue(rt.contains("private fun scheduleStreamPartialFlush()"))

        // Live 텍스트는 turnComplete 를 기다리지 않고 조각 도착 즉시 표시
        val onLiveText = rt.substringAfter("private fun onLiveText(text: String, turnComplete: Boolean)").substringBefore("private fun showLivePartial")
        assertTrue(onLiveText.indexOf("showLivePartial(acc.toString())") in 0 until onLiveText.indexOf("if (turnComplete)"))

        // 전송 계층 예외(code 0): 이유를 안내 줄에 남기고, 재연결 중에도 사유를 보여 준다
        val onError = rt.substringAfter("private fun onLiveError(code: Int, message: String)").substringBefore("private fun onLiveClosed")
        assertTrue(onError.contains("LiveSessionPolicy.isTransportError(code)"))
        assertTrue(onError.contains("LiveSessionPolicy.transportErrorReason(message)"))
        assertTrue("전송 예외는 onClosed 가 재연결 예약", onError.contains("return"))
        assertTrue(rt.contains("notice = LiveSessionPolicy.reconnectingNotice(liveLastCloseReason)"))

        // 폴백 시 스로틀·예약 정리
        val fb = rt.substringAfter("private fun fallbackFromLive(message: String, blockMs: Long)").take(1_200)
        assertTrue(fb.contains("streamingThrottle.reset()"))
        assertTrue(fb.contains("livePartialFlush?.let { main.removeCallbacks(it) }"))
        assertTrue(fb.contains("streamPartialFlush?.let { main.removeCallbacks(it) }"))
    }
}
