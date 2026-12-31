package com.balni.translator.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.4 (`versionCode 17`) 소스 계약 감사 —
 *  ① `v1.8.4-LIVE-SETUP-FIRST-GATE-01` (P0 · 실기기 100% 확정 1007 레이스):
 *     setup 프레임을 writeLock 안에서 소켓에 직접 쓴 뒤에야 `setupSent = true` · `out = o`,
 *     `sendAudio` 는 `LiveSetupOrderPolicy.canSendAudio(running, setupSent, setupComplete)` 로 엄격 가드,
 *     `setupComplete` 수신 시 `framer.clear()` 후 `setupComplete = true`
 *  ② `v1.8.4-GLASSES-PERIODIC-REDRAW-01` (안경 HudView 주기 갱신) — 안경 모듈 테스트(V184GlassesTest)에서 검증
 */
class V184PhoneAuditTest {

    private fun projectFile(vararg parts: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (!File(dir, "settings.gradle.kts").exists() && dir.parentFile != null) dir = dir.parentFile
        return File(dir, parts.joinToString("/"))
    }

    private fun phoneSrc(name: String): String = projectFile("phone", "src/main/java/com/balni/translator/phone", name).readText()
    private fun sharedSrc(rel: String): String = projectFile("shared", "src/main/java/com/balni/translator/shared", rel).readText()

    @Test fun `v1_8_4 완결성 - 버전 1_8_4 code 17 · 폰 R8 유지 · 안경 비축소 · 같은 debug 서명 · User-Agent 1_8_4`() {
        val p = projectFile("phone", "build.gradle.kts").readText()
        val g = projectFile("glasses", "build.gradle.kts").readText()
        assertTrue(p.contains("versionCode = 21"))
        assertTrue(p.contains("versionName = \"1.8.8\""))
        assertTrue(g.contains("versionCode = 21"))
        assertTrue(g.contains("versionName = \"1.8.8\""))
        assertTrue("폰은 R8 축소 유지", p.contains("isMinifyEnabled = true") && p.contains("isShrinkResources = true"))
        assertTrue("안경은 내비와 동일 비축소", g.contains("isMinifyEnabled = false") && g.contains("isShrinkResources = false"))
        assertTrue(p.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue(g.contains("signingConfig = signingConfigs.getByName(\"debug\")"))
        assertTrue("안경 minSdk 28", g.contains("minSdk = 28"))
        val lp = sharedSrc("v18/LiveTranslateProtocol.kt")
        assertTrue(lp.contains("const val USER_AGENT = \"BalniTranslator/1.8.8\""))
    }

    @Test fun `v1_8_4 ① GeminiLiveClient - setupSent 초기화 · writeLock 안 setup 직접 기록 후 setupSent_out 순서`() {
        val client = phoneSrc("GeminiLiveClient.kt")
        assertTrue("setupSent 상태 추가", client.contains("@Volatile private var setupSent = false"))
        assertTrue("LiveSetupOrderPolicy import", client.contains("import com.balni.translator.shared.v184.LiveSetupOrderPolicy"))
        assertTrue("stateLock 추가", client.contains("private val stateLock = Any()"))

        // connect() 시작 시 setup 게이트 닫힘
        val connect = client.substringAfter("fun connect(handle: String = \"\")").substringBefore("private fun runLoop")
        assertTrue("connect 에서 setupSent=false", connect.contains("setupSent = false"))
        assertTrue("connect 에서 setupComplete=false", connect.contains("setupComplete = false"))
        assertTrue("connect 에서 framer.clear()", connect.contains("framer.clear()"))
        assertTrue("setupSent 초기화가 스레드 시작보다 먼저", connect.indexOf("setupSent = false") < connect.indexOf("Thread({ runLoop(handle) }"))

        // runLoop() 시작 시에도 반드시 false 로 초기화
        val runLoop = client.substringAfter("private fun runLoop(handle: String)").substringBefore("val endpoint = LiveEndpointPolicy.parseEndpoint()")
        assertTrue("runLoop 시작 시 setupSent=false", runLoop.contains("setupSent = false"))
        assertTrue("runLoop 시작 시 setupComplete=false", runLoop.contains("setupComplete = false"))

        // setup 프레임은 writeLock 안에서 o 에 직접 기록 → setupSent=true → out=o 순서
        val writeIdx = client.indexOf("o.write(setupFrame)")
        val sentIdx = client.indexOf("setupSent = true")
        val outIdx = client.indexOf("out = o", sentIdx)
        assertTrue("setup 프레임 직접 기록 존재", writeIdx >= 0)
        assertTrue("setupSent = true 존재", sentIdx > writeIdx)
        assertTrue("setupSent 뒤에 out = o", outIdx > sentIdx)
        val setupBlock = client.substringAfter("val setupMask = ByteArray(4)").substringBefore("val assembler = WebSocketFrameCodec.MessageAssembler()")
        assertTrue("setupFrame 은 OP_TEXT 로 인코딩", setupBlock.contains("WebSocketFrameCodec.encodeClientFrame(") && setupBlock.contains("WebSocketFrameCodec.OP_TEXT"))
        assertTrue("writeLock 안에서 기록", setupBlock.contains("synchronized(writeLock)"))
        assertTrue("기존 sendTextFrame(setup) 호출 제거", !client.contains("sendTextFrame(setup)"))
        val lockIdx = setupBlock.indexOf("synchronized(writeLock)")
        val blockWrite = setupBlock.indexOf("o.write(setupFrame)")
        val blockSent = setupBlock.indexOf("setupSent = true")
        val blockOut = setupBlock.indexOf("out = o")
        assertTrue("writeLock < o.write < setupSent < out=o 순서", lockIdx in 0 until blockWrite && blockWrite < blockSent && blockSent < blockOut)

        // out = o 가 핸드셰이크 응답 읽기 전에 먼저 열리지 않는다 (이전 버그 라인 제거 확인)
        val beforeUpgrade = client.substringAfter("val o = raw.outputStream").substringBefore("val input = BufferedInputStream(raw.inputStream")
        assertFalse("핸드셰이크 직후 out = o 로 먼저 열지 않는다", beforeUpgrade.contains("out = o"))
    }

    @Test fun `v1_8_4 ① sendAudio - setupSent_setupComplete 전에는 오디오 프레임 0건 (엄격 가드)`() {
        val client = phoneSrc("GeminiLiveClient.kt")
        val send = client.substringAfter("fun sendAudio(pcm: ByteArray, offset: Int = 0, length: Int = pcm.size - offset)").substringBefore("// v1.8.3 `LIVE-NO-TEXT-INPUT-GUARD-01`")
        assertTrue("LiveSetupOrderPolicy.canSendAudio 가드", send.contains("if (!LiveSetupOrderPolicy.canSendAudio(running, setupSent, setupComplete)) return"))
        assertTrue("guarded push", send.contains("framer.push(pcm, offset, length)"))
        assertTrue("가드가 framer.push 보다 먼저", send.indexOf("LiveSetupOrderPolicy.canSendAudio") in 0 until send.indexOf("framer.push"))
        assertTrue("가드가 sendTextFrame 보다 먼저", send.indexOf("LiveSetupOrderPolicy.canSendAudio") in 0 until send.indexOf("sendTextFrame("))
        assertFalse("옛 out != null 만 보던 가드 제거", send.contains("if (!running || out == null) return"))
    }

    @Test fun `v1_8_4 ① setupComplete 수신 - framer_clear 후 setupComplete=true 로 열고 onSetupComplete·종료 시 게이트 닫힘`() {
        val client = phoneSrc("GeminiLiveClient.kt")
        val setupCompleteBlock = client.substringAfter("if (ev.setupComplete) {").substringBefore("listener.onSetupComplete()")
        assertTrue("framer.clear()", setupCompleteBlock.contains("framer.clear()"))
        assertTrue("setupComplete = true", setupCompleteBlock.contains("setupComplete = true"))
        assertTrue("clear 가 setupComplete=true 보다 먼저", setupCompleteBlock.indexOf("framer.clear()") < setupCompleteBlock.indexOf("setupComplete = true"))
        assertTrue("onSetupComplete 호출 유지", client.contains("listener.onSetupComplete()"))

        val finallyBlock = client.substringAfter("} finally {").substringBefore("listener.onClosed(reason)")
        assertTrue("finally 에서 running=false", finallyBlock.contains("running = false"))
        assertTrue("finally 에서 setupSent=false", finallyBlock.contains("setupSent = false"))
        assertTrue("finally 에서 setupComplete=false", finallyBlock.contains("setupComplete = false"))
        assertTrue("finally 에서 framer.clear()", finallyBlock.contains("framer.clear()"))

        val policy = sharedSrc("v184/V184Policy.kt")
        assertTrue(policy.contains("object LiveSetupOrderPolicy"))
        assertTrue(policy.contains("fun canSendAudio(running: Boolean, setupSent: Boolean, setupComplete: Boolean): Boolean"))
        assertTrue(policy.contains("const val FIRST_BYTE_FIN_TEXT = 0x81"))
        assertTrue(policy.contains("const val MASK_BIT = 0x80"))
        assertTrue(policy.contains("fun isValidSetupFirstFrame(frame: ByteArray): Boolean"))
    }
}
