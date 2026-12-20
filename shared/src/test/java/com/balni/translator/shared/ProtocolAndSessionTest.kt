package com.balni.translator.shared

import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.TranslationResult
import com.balni.translator.shared.protocol.ApkResult
import com.balni.translator.shared.protocol.ApkStartInfo
import com.balni.translator.shared.protocol.GlassesVersion
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.MicChunk
import com.balni.translator.shared.protocol.Protocol
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TapMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.session.SessionCodec
import com.balni.translator.shared.session.SessionState
import com.balni.translator.shared.update.ApkTransfer
import com.balni.translator.shared.update.ReleaseInfo
import com.balni.translator.shared.update.ReleaseManifest
import com.balni.translator.shared.update.UpdatePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ProtocolAndSessionTest {

    @Test fun `자막 메시지 왕복 - 모든 필드 보존`() {
        val m = SubtitleMessage(
            id = "s1", mode = HudMode.MY_PRON, main = "웨어 이즈 더 게이트?", original = "Where is the gate?",
            pronunciation = "웨어 이즈 더 게이트?", badge = "[KO → EN] 내 말", fontSize = "medium", maxLines = 3,
            durationMs = 9000L, strip = "Gate 12 · 14:30", turn = "me", mic = "안경",
            state = "읽는 중 · 마이크 꺼짐", urgent = true, page = 1, pages = 2, sentAtMillis = 123456L
        )
        val line = TranslatorCodec.encodeSubtitle(m)
        assertEquals(Protocol.MessageType.SUBTITLE, TranslatorCodec.typeOf(line))
        assertFalse(line.contains("\n"))
        val d = TranslatorCodec.decodeSubtitle(line)!!
        assertEquals(m, d)
    }

    @Test fun `상태 메시지 왕복과 배터리 미보고`() {
        val s = StatusMessage(text = "오프라인 번역", count = 2, message = "m", connected = false, batteryPercent = 43, micOn = true, turn = "me", locked = true)
        val d = TranslatorCodec.decodeStatus(TranslatorCodec.encodeStatus(s))!!
        assertEquals(s, d)
        val noBat = TranslatorCodec.decodeStatus("{\"t\":\"status\",\"text\":\"x\"}")!!
        assertEquals(-1, noBat.batteryPercent)
        assertNull(TranslatorCodec.decodeStatus("{\"t\":\"subtitle\"}"))
    }

    @Test fun `안경 터치와 마이크 요청`() {
        val tap = TranslatorCodec.decodeTap(TranslatorCodec.encodeTap(TapMessage.KIND_NEXT))!!
        assertEquals("next", tap.kind)
        assertEquals("resume", TranslatorCodec.decodeTap(TranslatorCodec.encodeTap())!!.kind)
        assertNull(TranslatorCodec.decodeTap("{\"t\":\"status\"}"))
        assertEquals(Protocol.MessageType.LONG_PRESS, TranslatorCodec.typeOf(TranslatorCodec.encodeLongPress()))
        assertEquals(Protocol.MessageType.TOGGLE, TranslatorCodec.typeOf(TranslatorCodec.encodeToggle()))
        assertTrue(TranslatorCodec.decodeMicRequest(TranslatorCodec.encodeMicRequest(true)) == true)
        assertTrue(TranslatorCodec.decodeMicRequest(TranslatorCodec.encodeMicRequest(false)) == false)
    }

    @Test fun `안경 직접 녹음 - 100ms PCM 조각 왕복과 줄 길이`() {
        val pcm = ByteArray(3200) { (it % 251).toByte() } // 100ms · 16kHz · 16bit 모노
        val b64 = Base64.getEncoder().encodeToString(pcm)
        val line = TranslatorCodec.encodeMicChunk(MicChunk(seq = 7, sampleRate = 16000, data = b64, final = true))
        assertTrue("한 줄 ${line.length}자", line.length < 6000)
        assertEquals(Protocol.MessageType.MIC_CHUNK, TranslatorCodec.typeOf(line))
        val d = TranslatorCodec.decodeMicChunk(line)!!
        assertEquals(7, d.seq)
        assertEquals(16000, d.sampleRate)
        assertTrue(d.final)
        assertTrue(pcm.contentEquals(Base64.getDecoder().decode(d.data)))
        assertEquals(16000, TranslatorCodec.decodeMicStart(TranslatorCodec.encodeMicStart()))
        assertEquals(Protocol.MessageType.MIC_STOP, TranslatorCodec.typeOf(TranslatorCodec.encodeMicStop()))
    }

    @Test fun `안경 펌업 메시지와 버전`() {
        val start = ApkStartInfo(totalSize = 4096, totalChunks = 2, sha256 = "ab".repeat(32), versionCode = 2, versionName = "1.1")
        assertEquals(start, TranslatorCodec.decodeApkStart(TranslatorCodec.encodeApkStart(start)))
        val chunk = TranslatorCodec.decodeApkChunk(TranslatorCodec.encodeApkChunk(0, "AAAA"))!!
        assertEquals("AAAA", chunk.data)
        assertEquals(Protocol.MessageType.APK_END, TranslatorCodec.typeOf(TranslatorCodec.encodeApkEnd()))
        val res = TranslatorCodec.decodeApkResult(TranslatorCodec.encodeApkResult(ApkResult(true, "ok")))!!
        assertTrue(res.ok)
        assertEquals("1.0", TranslatorCodec.decodeVersionInfo(TranslatorCodec.encodeVersionInfo(GlassesVersion(1, "1.0")))!!.versionName)
        assertEquals(Protocol.MessageType.HELLO, TranslatorCodec.typeOf(TranslatorCodec.encodeHello()))
        assertEquals(Protocol.MessageType.CLEAR, TranslatorCodec.typeOf(TranslatorCodec.encodeClear()))
    }

    @Test fun `세션 코덱 - 재연결 복원용 라운드트립`() {
        val s = SessionState(
            active = true, direction = Direction.KO_TO_TARGET, targetLang = "ja", micPath = "glasses",
            turn = "me", keyStrip = "¥1,200 · Gate 7", lastGoText = "どこですか", lastKoText = "어디예요?",
            lastPron = "도코데스카", updatedAtMs = 999L
        )
        val decoded = SessionCodec.decode(SessionCodec.encode(s))
        assertEquals(s, decoded)
        assertEquals(SessionState.EMPTY, SessionCodec.decode(null))
        assertEquals(SessionState.EMPTY, SessionCodec.decode("garbage"))
        val r = TranslationResult(requestId = "x", direction = Direction.TARGET_TO_KO, translationKo = "안녕하세요", targetText = "Hello", pronunciationHangul = "")
        val applied = SessionCodec.applyResult(s.copy(direction = Direction.KO_TO_TARGET), r, 1000L)
        assertEquals(Direction.KO_TO_TARGET, applied.direction) // 상대 말 다음은 내 차례(반대 방향)
        assertEquals("안녕하세요", applied.lastKoText)
        assertEquals(1000L, applied.updatedAtMs)
    }

    @Test fun `릴리스 매니페스트 - 저장소 이름과 자산 접두사`() {
        assertEquals("balni-translator", ReleaseInfo.REPO_NAME)
        assertEquals("ssil247-boop", ReleaseInfo.REPO_OWNER)
        assertEquals("BalniTranslator-Phone-v1.0.apk", ReleaseInfo.PHONE_ASSET_V1_0)
        assertEquals("BalniTranslator-Glasses-v1.0.apk", ReleaseInfo.GLASSES_ASSET_V1_0)
        val json = """
            {"tag_name":"apk-latest","name":"Balni 양방향 통역 v1.0","published_at":"2026-12-21T00:00:00Z",
             "body":"VERSION_CODE=1\nVERSION_NAME=1.0",
             "assets":[
               {"name":"BalniTranslator-Phone-v1.0.apk","size":7000000,"browser_download_url":"https://x/phone.apk"},
               {"name":"BalniTranslator-Glasses-v1.0.apk","size":6500000,"browser_download_url":"https://x/glasses.apk"},
               {"name":"sha256.txt","size":200,"browser_download_url":"https://x/sha256.txt"}]}
        """.trimIndent()
        val info = ReleaseManifest.parseReleaseJson(json)!!
        assertEquals(1, info.versionCode)
        assertEquals("1.0", info.versionName)
        assertEquals("https://x/phone.apk", info.phoneApk!!.downloadUrl)
        assertEquals("https://x/glasses.apk", info.glassesApk!!.downloadUrl)
        assertEquals("https://x/sha256.txt", info.sha256Asset!!.downloadUrl)
        val sha = "a".repeat(64)
        assertTrue(ReleaseManifest.sha256Matches(sha, sha.uppercase()))
        assertFalse(ReleaseManifest.sha256Matches("a".repeat(63), sha))
        assertEquals(sha, ReleaseManifest.sha256For("$sha  BalniTranslator-Phone-v1.0.apk\n", "BalniTranslator-Phone-v1.0.apk"))
    }

    @Test fun `업데이트 정책 - 자동 펌업은 받아 둔 APK 만 · 버전 비교`() {
        assertTrue(UpdatePolicy.isNewer(2, 1))
        assertFalse(UpdatePolicy.isNewer(1, 1))
        assertFalse(UpdatePolicy.isNewer(null, 1))
        assertTrue(UpdatePolicy.shouldPushGlasses(glassesVersionCode = 1, remoteVersionCode = 2, autoPushEnabled = true, glassesConnected = true, alreadyPushedVersionCode = 0, alreadyDownloaded = true))
        assertFalse(UpdatePolicy.shouldPushGlasses(1, 2, true, true, 0, alreadyDownloaded = false))
        assertFalse(UpdatePolicy.shouldPushGlasses(1, 2, autoPushEnabled = false, glassesConnected = true))
        assertFalse(UpdatePolicy.shouldPushGlasses(1, 2, true, glassesConnected = false))
        assertFalse(UpdatePolicy.shouldPushGlasses(2, 2, true, true))
        assertTrue(UpdatePolicy.PASSWORD_REQUIRED_MESSAGE.contains("비밀번호"))
        assertEquals("안경 v1.0", UpdatePolicy.glassesVersionText(1, "1.0"))
        assertEquals(50, ApkTransfer.progressPercent(1, 2))
    }
}
