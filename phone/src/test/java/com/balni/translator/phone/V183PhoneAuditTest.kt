package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.3 (`versionCode 16`) 소스 계약 감사 —
 *  ① `v1.8.3-LIVE-CLOSE-REASON-VISIBLE-01`: GeminiLiveClient `closeReasonOf` · `close:1007: 사유` · onError 상세 · REASON_MAX 160 · tvNotice 상단 고정
 *  ② `v1.8.3-LIVE-CHUNK-100MS-OFFICIAL-01`: 100ms(3,200B) 청크
 *  ③ `v1.8.3-LIVE-NO-TEXT-INPUT-GUARD-01`: Live 텍스트 전송 경로 제거 · 직접 입력은 기존 번역 경로
 */
class V183PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    @Test fun `v1_8_3 완결성 - 버전 1_8_3 code 16 · 폰 R8 유지 · 안경 비축소 · 같은 debug 서명`() {
        val p = projectFile("phone", "build.gradle.kts").readText()
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(p.contains("versionCode = 18"))
        assertTrue(p.contains("versionName = \"1.8.5\""))
        assertTrue(g.contains("versionCode = 18"))
        assertTrue(g.contains("versionName = \"1.8.5\""))
        assertTrue("폰은 R8 축소 유지", p.contains("isMinifyEnabled = true") && p.contains("isShrinkResources = true"))
        assertTrue("안경은 내비와 동일 비축소", g.contains("isMinifyEnabled = false") && g.contains("isShrinkResources = false"))
        assertTrue(p.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue(g.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue("안경 minSdk 28", g.contains("minSdk = 28"))
    }

    @Test fun `v1_8_3 ① GeminiLiveClient - closeReasonOf · close 코드_사유 · onError 에 상세 사유`() {
        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue("closeReasonOf 추가", client.contains("private fun closeReasonOf(payload: ByteArray): String = LiveCloseReasonPolicy.closeReasonOf(payload)"))
        assertTrue(client.contains("private fun closeCodeOf(payload: ByteArray): Int"))
        assertTrue(client.contains("val closeCode = closeCodeOf(frame.payload)"))
        assertTrue(client.contains("val detail = closeReasonOf(frame.payload)"))
        assertTrue("reason 은 close:코드: 사유", client.contains("reason = LiveCloseReasonPolicy.closeReasonString(closeCode, detail)"))
        assertTrue("onError 에 상세 사유", client.contains("listener.onError(closeCode, LiveCloseReasonPolicy.closeErrorMessage(closeCode, detail))"))
        assertFalse("옛 close:1007 고정 형식 제거", client.contains("reason = if (closeCode > 0) \"close:\$closeCode\" else \"server_close\""))
        assertTrue("LiveCloseReasonPolicy import", client.contains("import com.balni.translator.shared.v183.LiveCloseReasonPolicy"))

        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue(lp.contains("const val REASON_MAX = 160"))
        assertTrue(lp.contains("fun fallbackNoticeForReason(reason: String): String"))
        assertTrue(lp.contains("fun reconnectingNotice(reason: String = \"\"): String"))
        val v183 = sharedSrc("v183/V183Policy.kt")
        assertTrue(v183.contains("object LiveCloseReasonPolicy"))
        assertTrue(v183.contains("fun closeReasonOf(payload: ByteArray): String"))
        assertTrue(v183.contains("const val DETAIL_MAX = 160"))
    }

    @Test fun `v1_8_3 ① TranslatorRuntime - onLiveError 가 코드_사유를 남기고 안내 줄에 그대로 폴백 · tvNotice 상단 고정`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        val onError = rt.substringAfter("private fun onLiveError(code: Int, message: String)").substringBefore("private fun onLiveClosed")
        assertTrue(onError.contains("LiveCloseReasonPolicy.noticeTag(code, message)"))
        assertTrue(onError.contains("LiveSessionPolicy.fallbackNoticeForReason(liveLastCloseReason)"))
        assertTrue("429 전용 한도 문구 유지", onError.contains("LiveSessionPolicy.fallbackNotice(code)"))

        val ma = phoneSrc("MainActivity.kt")
        val buildRoot = ma.substringAfter("private fun buildRoot(): View").substringBefore("private fun sectionLabel")
        assertTrue("tvNotice 는 root 에 추가", buildRoot.contains("root.addView(tvNotice)"))
        assertFalse("결과 카드(card) 안에 숨지 않는다", buildRoot.contains("card.addView(tvNotice)"))
        val noticeIdx = buildRoot.indexOf("root.addView(tvNotice)")
        val scrollIdx = buildRoot.indexOf("val scroll = ScrollView(this)")
        assertTrue("tvNotice 는 스크롤 영역보다 위(상단 고정)", noticeIdx in 0 until scrollIdx)
        val meterIdx = buildRoot.indexOf("root.addView(tvMicMeter)")
        assertTrue("상태·음량 줄 바로 아래", meterIdx in 0 until noticeIdx)
        // refreshUi: 피드백 탭에서는 숨기고, 오류는 warn_text / 안내는 primary
        assertTrue(ma.contains("tvNotice.visibility = if (tvNotice.text.isNullOrBlank() || tabFeedbackSelected) View.GONE else View.VISIBLE"))
        assertTrue(ma.contains("if (rt.lastError.isNotBlank()) R.color.warn_text else R.color.primary"))
    }

    @Test fun `v1_8_3 ② 100ms 청크 - FRAME_MS 100 · FRAME_BYTES 3,200 · 클라이언트는 정책 상수 사용`() {
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue(lp.contains("const val FRAME_MS = 100"))
        assertTrue(lp.contains("const val FRAME_BYTES = FRAME_MS * BYTES_PER_MS"))
        assertTrue("framer 기본값은 정책 상수", lp.contains("class LiveAudioFramer(private val frameBytes: Int = LiveAudioPolicy.FRAME_BYTES)"))
        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue(client.contains("private val framer = LiveAudioFramer()"))
        assertTrue("100ms 프레임 문서", client.contains("100ms(3,200바이트"))
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertTrue("런타임 문서 100ms", rt.contains("100ms 프레임 · 16kHz"))
    }

    @Test fun `v1_8_3 ③ 텍스트 입력 가드 - Live 로 텍스트를 보내지 않는다 · 직접 입력은 기존 번역 경로`() {
        val rt = phoneSrc("TranslatorRuntime.kt")
        assertFalse("Live sendText 호출 없음", rt.contains("liveClient?.sendText"))
        assertFalse("실시간 동시통역으로 보냈어요 경로 제거", rt.contains("실시간 동시통역으로 보냈어요"))
        val submit = rt.substringAfter("fun submitText(text: String)").substringBefore("val turn = turnMachine.turn")
        assertTrue("Live 텍스트 우회 제거 표시", submit.contains("LIVE-NO-TEXT-INPUT-GUARD-01"))
        assertTrue("텍스트 요청 중 Live 마이크 입력 쉼", rt.contains("if (!liveActive || !sessionActive || pendingRequest || feedbackMicActive) return"))
        assertTrue("텍스트 요청 중 Live 오디오 출력 쉼", rt.contains("if (!liveActive || !sessionActive || pendingRequest) return\n            liveAudioPlayer?.play(base64, mimeType)"))
        assertTrue("텍스트 요청 중 Live 자막 무시", rt.contains("if (!sessionActive || !liveActive || pendingRequest) return"))

        val client = phoneSrc("GeminiLiveClient.kt")
        assertFalse("sendText 메서드 제거", client.contains("fun sendText("))
        assertFalse("buildTextMessage 사용 없음", client.contains("buildTextMessage"))
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertFalse("buildTextMessage 빌더 제거", lp.contains("fun buildTextMessage"))
    }
}
