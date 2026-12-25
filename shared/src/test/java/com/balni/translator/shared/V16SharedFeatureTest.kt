package com.balni.translator.shared

import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.TranslationRequest
import com.balni.translator.shared.feedback.VoiceFeedbackMeta
import com.balni.translator.shared.feedback.VoiceFeedbackPolicy
import com.balni.translator.shared.hud.HudButton
import com.balni.translator.shared.hud.HudFrame
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.protocol.TapMessage
import com.balni.translator.shared.protocol.TranslatorCodec
import com.balni.translator.shared.turn.EchoGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Balni 양방향 통역 v1.6 공통(shared) 테스트 —
 * 1. VOICE-FEEDBACK-TAB-01 / FEEDBACK-EXIT-UPLOAD-01 정책(이름·트리거 문구·JSON·업로드 경로·private 검증)
 * 2. KO-TO-TARGET-PRONUNCIATION-01 (① 한글 원문 → ② 외국어 원문 → ③ 한글 발음, 말풍선·겹침 0)
 * 3. REPLY-SPEAKER-TTS-01 (답장 항목 스피커 버튼)
 * 4. AUTO-TURN-HANDOFF-10S-01 (10→0 카운트 · 상태 count 왕복)
 * 5. TapMessage.KIND_SPEAK · 프롬프트(한글 원문 교정·발음 예시)
 */
class V16SharedFeatureTest {

    private fun assertClean(frame: HudFrame, label: String = "") {
        val findings = HudOverlapChecker.check(frame)
        assertTrue("겹침/이탈 ${findings.size}건 $label: $findings", findings.isEmpty())
    }

    // ── 1. 음성제보 정책 ─────────────────────────────────────────────

    @Test fun `VOICE-FEEDBACK - 파일 이름 규칙 · 대기 정렬 · 고아 m4a 제외 · 업로드 경로 translator-feedback`() {
        assertEquals("translator_feedback_1700000000000.json", VoiceFeedbackPolicy.fileNameOf(1700000000000L, "json"))
        assertEquals("translator_feedback_1700000000000.m4a", VoiceFeedbackPolicy.fileNameOf(1700000000000L, "m4a"))
        assertEquals(1700000000000L, VoiceFeedbackPolicy.epochOf("translator_feedback_1700000000000.json"))
        assertNull(VoiceFeedbackPolicy.epochOf("feedback_1700000000000.json"))
        val names = listOf(
            "translator_feedback_300.json", "translator_feedback_100.m4a", "translator_feedback_200.json",
            "translator_feedback_100.json", "notes.txt"
        )
        assertEquals(
            listOf("translator_feedback_100.json", "translator_feedback_200.json", "translator_feedback_300.json"),
            VoiceFeedbackPolicy.pendingJsonNames(names)
        )
        assertEquals("translator_feedback_100.m4a", VoiceFeedbackPolicy.audioNameFor("translator_feedback_100.json", true))
        assertNull("오디오 없음", VoiceFeedbackPolicy.audioNameFor("translator_feedback_100.json", false))
        // 업로드 경로는 비공개 저장소의 translator-feedback/ — 내비 feedback/ 폴더를 건드리지 않는다
        assertEquals("translator-feedback", VoiceFeedbackPolicy.REMOTE_FOLDER)
        assertEquals("translator-feedback/translator_feedback_100.json", VoiceFeedbackPolicy.remotePath("translator_feedback_100.json"))
        assertEquals("ssil247-boop/Balni-navi-feedback-", VoiceFeedbackPolicy.DEFAULT_REPO)
        assertEquals(VoiceFeedbackPolicy.DEFAULT_REPO, VoiceFeedbackPolicy.effectiveRepo(""))
        assertEquals("https://api.github.com/repos/ssil247-boop/Balni-navi-feedback-", VoiceFeedbackPolicy.repoApiUrl(VoiceFeedbackPolicy.DEFAULT_REPO))
        assertEquals(
            "https://api.github.com/repos/ssil247-boop/Balni-navi-feedback-/contents/translator-feedback/x.json",
            VoiceFeedbackPolicy.contentsApiUrl(VoiceFeedbackPolicy.DEFAULT_REPO, VoiceFeedbackPolicy.remotePath("x.json"))
        )
        assertTrue(VoiceFeedbackPolicy.isValidRepoSlug("ssil247-boop/Balni-navi-feedback-"))
        assertFalse(VoiceFeedbackPolicy.isValidRepoSlug("bad slug"))
        assertFalse(VoiceFeedbackPolicy.isValidRepoSlug("onlyowner"))
        assertTrue(VoiceFeedbackPolicy.isConfigured(VoiceFeedbackPolicy.DEFAULT_REPO, "tok"))
        assertFalse("토큰 없으면 업로드 안 함", VoiceFeedbackPolicy.isConfigured(VoiceFeedbackPolicy.DEFAULT_REPO, ""))
        assertTrue("private == true 만 허용", VoiceFeedbackPolicy.isPrivateRepoJson("{\"private\":true,\"name\":\"x\"}"))
        assertFalse(VoiceFeedbackPolicy.isPrivateRepoJson("{\"private\":false}"))
        assertFalse(VoiceFeedbackPolicy.isPrivateRepoJson("not json"))
    }

    @Test fun `VOICE-FEEDBACK - 음성제보·음성저장 트리거(띄어쓰기 포함) · 저장 글 정리 · JSON 라운드`() {
        assertTrue(VoiceFeedbackPolicy.SAVE_PHRASES.contains("음성제보"))
        assertTrue(VoiceFeedbackPolicy.SAVE_PHRASES.contains("음성저장"))
        assertTrue(VoiceFeedbackPolicy.containsSavePhrase("화면이 잘 안 보여요. 음성저장"))
        assertTrue(VoiceFeedbackPolicy.containsSavePhrase("음성 제보"))
        assertTrue(VoiceFeedbackPolicy.containsSavePhrase("그리고 음성 저장이라고 말했어요"))
        assertFalse(VoiceFeedbackPolicy.containsSavePhrase("화면이 작아요"))
        assertFalse(VoiceFeedbackPolicy.containsSavePhrase(""))
        assertEquals("화면이 잘 안 보여요", VoiceFeedbackPolicy.stripSavePhrase("화면이 잘 안 보여요. 음성저장"))
        assertEquals("음성 제보하는 방법이 헷갈려요", VoiceFeedbackPolicy.sttForSave("음성 제보하는 방법이 헷갈려요"))
        // 트리거 문구만 말한 경우 → 저장용 글은 빈 문자열이 아니라 원문 유지(빈 제보 방지)
        assertEquals("음성저장", VoiceFeedbackPolicy.sttForSave("음성저장"))

        val json = VoiceFeedbackPolicy.buildJson(
            VoiceFeedbackMeta(
                epochMs = 1700000000000L, appVersion = "1.6", sttText = "자막이 빨라요",
                hasAudio = true, audioMs = 4200L, sttEngine = VoiceFeedbackMeta.STT_ENGINE_PIPE,
                autoSaved = true, note = ""
            )
        )
        assertTrue(json.contains("\"sttText\":\"자막이 빨라요\""))
        assertTrue(json.contains("\"hasAudio\":true"))
        assertTrue(json.contains("\"autoSaved\":true"))
        assertTrue(json.contains("\"source\":\"translator_voice_feedback\""))
        assertTrue(VoiceFeedbackPolicy.parseHasAudio(json))
        assertFalse(VoiceFeedbackPolicy.parseHasAudio("{\"hasAudio\":false}"))
        // 토큰·비밀값은 JSON 에 절대 넣지 않는다
        assertFalse(json.contains("token"))
        assertFalse(json.contains("Authorization"))

        // 로컬 정리(오래된 것부터, 건수 상한)
        val dir = Files.createTempDirectory("v16fb").toFile()
        try {
            for (i in 1..5) File(dir, VoiceFeedbackPolicy.fileNameOf(1000L * i, "json")).writeText("{}")
            val kept = VoiceFeedbackPolicy.pruneLocal(dir, maxFiles = 3)
            assertEquals(3, kept.size)
            assertEquals(3, dir.listFiles()!!.count { it.name.endsWith(".json") })
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 2. 프로토콜: KIND_SPEAK · count 카운트다운 ─────────────────────

    @Test fun `프로토콜 v1_6 - tap speak 왕복 · 상태 count(10→0) 왕복 · 구버전 호환`() {
        assertEquals("speak", TapMessage.KIND_SPEAK)
        val enc = TranslatorCodec.encodeTap(TapMessage.KIND_SPEAK, 1)
        val dec = TranslatorCodec.decodeTap(enc)!!
        assertEquals(TapMessage.KIND_SPEAK, dec.kind)
        assertEquals(1, dec.index)
        // 기존 tap(pick/toggle) 왕복 유지
        assertEquals(TapMessage.KIND_TOGGLE, TranslatorCodec.decodeTap(TranslatorCodec.encodeTap(TapMessage.KIND_TOGGLE))!!.kind)
        assertEquals(0, TranslatorCodec.decodeTap(TranslatorCodec.encodeTap(TapMessage.KIND_PICK, 0))!!.index)

        val st = StatusMessage(text = "", connected = true, count = 7, turn = "me")
        val sdec = TranslatorCodec.decodeStatus(TranslatorCodec.encodeStatus(st))!!
        assertEquals(7, sdec.count)
        val old = TranslatorCodec.decodeStatus("{\"t\":\"status\",\"text\":\"\",\"conn\":true,\"turn\":\"other\"}")!!
        assertEquals(0, old.count)
    }

    // ── 3. KO-TO-TARGET-PRONUNCIATION-01 ─────────────────────────────

    @Test fun `KO-TO-TARGET-PRONUNCIATION - 내 말 말풍선 ①한글 원문 → ②외국어 원문 → ③한글 발음 순서 · 겹침 0`() {
        val sub = SubtitleMessage(
            mode = HudMode.MY_PRON,
            main = "아리가토 고자이마스",
            original = "ありがとうございます",
            pronunciation = "아리가토 고자이마스",
            koSource = "감사합니다",
            badge = "[KO → JA] 내 말 · 한글 발음",
            turn = "me",
            langName = "일본어",
            state = "읽는 중 · 마이크 꺼짐 — 1탭으로 계속"
        )
        val frame = HudLayoutEngine.build(
            subtitle = sub,
            status = StatusMessage(connected = true, batteryPercent = 80, turn = "me", bubble = true),
            connected = true, batteryPercent = 80, avatarBubble = true
        )
        assertClean(frame, "mine 3-step ja")
        val texts = frame.texts
        val koIdx = texts.indexOfFirst { it.text == "감사합니다" }
        val origIdx = texts.indexOfFirst { it.text == "ありがとうございます" }
        val pronIdx = texts.indexOfFirst { it.text == "아리가토 고자이마스" }
        assertTrue("① 한글 원문", koIdx >= 0)
        assertTrue("② 외국어 원문", origIdx > koIdx)
        assertTrue("③ 한글 발음", pronIdx > origIdx)
        assertTrue("① 태그", texts.any { it.text == "내 말 · KO" })
        assertTrue("② 태그", texts.any { it.text == "원문 · JA" })
        assertTrue("③ 태그", texts.any { it.text == "한글 발음" })
        // ① 한글 원문이 가장 위(굵게), ③ 한글 발음은 구분선 아래
        assertTrue(texts[koIdx].bold)
        assertTrue(texts[pronIdx].bold)
        assertClean(HudLayoutEngine.scaleFrame(frame, 320, 480), "mine 3-step 320x480")

        // 영어 Thank you → 땡큐 예시도 같은 순서
        val en = sub.copy(
            original = "Thank you", pronunciation = "땡큐", koSource = "고마워요",
            badge = "[KO → EN] 내 말 · 한글 발음", langName = "영어"
        )
        val f2 = HudLayoutEngine.build(subtitle = en, status = StatusMessage(connected = true, bubble = true), connected = true, avatarBubble = true)
        assertClean(f2, "mine 3-step en")
        val t2 = f2.texts
        assertTrue(t2.indexOfFirst { it.text == "고마워요" } < t2.indexOfFirst { it.text == "Thank you" })
        assertTrue(t2.indexOfFirst { it.text == "Thank you" } < t2.indexOfFirst { it.text == "땡큐" })

        // 긴 문장·아랍어(RTL)·발음 없음(ML Kit)·야간·절약 조합에서도 겹침 0
        val longKo = "여권을 잃어버려서 그러는데 근처 경찰서나 대사관이 어디에 있는지 알려 주실 수 있나요?"
        val variants = listOf(
            sub.copy(koSource = longKo, original = "I lost my passport. Could you tell me where the nearest police station or embassy is?", pronunciation = "아이 로스트 마이 패스포트. 쿠드 유 텔 미 웨어 더 니어리스트 폴리스 스테이션 오어 엠버시 이즈?", langName = "영어", badge = "[KO → EN] 내 말 · 한글 발음"),
            sub.copy(koSource = "저는 감기약이 필요해요. 10알 주세요.", original = "أحتاج إلى دواء للزكام وأريد 10 حبات", pronunciation = "아흐타주 일라 다와안 릿-주캄. 와 우리두 10 하바트", langName = "아랍어", badge = "[KO → AR] 내 말 · 한글 발음"),
            sub.copy(koSource = "계약서를 다시 보여 주세요", original = "Kunt u het contract nog eens laten zien?", pronunciation = "", langName = "네덜란드어", badge = "[KO → NL] 내 말 · 한글 발음")
        )
        for ((i, v) in variants.withIndex()) {
            for (eco in listOf(false, true)) for (night in listOf(false, true)) for (bat in listOf(-1, 12, 80)) {
                val f = HudLayoutEngine.build(
                    subtitle = v,
                    status = StatusMessage(connected = true, batteryPercent = bat, turn = "me", bubble = true),
                    connected = true, batteryPercent = bat, nightMode = night, ecoMode = eco, avatarBubble = true
                )
                assertClean(f, "mine variant $i eco=$eco night=$night bat=$bat")
                assertClean(HudLayoutEngine.scaleFrame(f, 320, 480), "mine variant $i 320 eco=$eco")
                val koCompact = v.koSource.replace(" ", "")
                assertTrue("① 한글 원문 표시", f.texts.any { t ->
                    val tc = t.text.replace(" ", "").trimEnd('…')
                    tc.length >= 2 && koCompact.contains(tc.take(4))
                })
            }
        }
    }

    @Test fun `KO-TO-TARGET-PRONUNCIATION - 프롬프트가 한글 원문 교정·발음 예시(아리가토 고자이마스·땡큐)·3단 순서를 지시한다`() {
        val p = GeminiProtocol.SYSTEM_PROMPT
        assertTrue(p.contains("fixing only spacing/typos"))
        assertTrue(p.contains("아리가토 고자이마스"))
        assertTrue(p.contains("땡큐"))
        assertTrue(p.contains("① translation_ko"))
        assertTrue(p.contains("② target_text"))
        assertTrue(p.contains("③ pronunciation_hangul"))
        val req = TranslationRequest("r16", Direction.KO_TO_TARGET, "ja", text = "감사합니다")
        val body = GeminiProtocol.buildBody(req)
        assertTrue(body.contains("fixing only spacing/typos"))
        // 기존 프롬프트 계약 유지
        assertTrue(p.contains("Sound like a person, not a dictionary"))
        assertTrue(p.contains("Never Latin letters or romanization"))
    }

    // ── 4. REPLY-SPEAKER-TTS-01 ──────────────────────────────────────

    @Test fun `REPLY-SPEAKER-TTS - 답장 항목마다 스피커 버튼(1·2·직접 말하기) · 글자와 겹침 0 · 320x480`() {
        val sub = SubtitleMessage(
            main = "예약하셨나요? 창가 자리로 부탁드려요",
            original = "Do you have a reservation? Please sit by the window.",
            badge = "[EN → KO] 상대 말", turn = "other", langName = "영어"
        )
        val replies = listOf(
            ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
            ReplyOption("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요"),
            ReplyOption("Could I get a table by the window?", "쿠드 아이 겟 어 테이블 바이 더 윈도우", "창가 자리로 주실 수 있나요?", ReplyOption.KIND_CUSTOM)
        )
        for (font in listOf("auto", "small", "medium", "large")) {
            for (picked in listOf(-1, 0, 2)) for (cd in listOf(0, 10, 3)) {
                val frame = HudLayoutEngine.build(
                    subtitle = sub.copy(fontSize = font),
                    status = StatusMessage(connected = true, batteryPercent = 77, turn = "me", count = cd),
                    connected = true, batteryPercent = 77,
                    replies = replies, replySelected = 1, replyPicked = picked,
                    countdownSec = cd
                )
                assertClean(frame, "speaker font=$font picked=$picked cd=$cd")
                assertEquals("스피커 버튼 3개", 3, frame.buttons.size)
                assertTrue(frame.buttons.all { it.icon == HudButton.ICON_SPEAKER })
                assertEquals(listOf(0, 1, 2), frame.buttons.map { it.index }.sorted())
                // 버튼은 오른쪽 열에 있고 화면 안
                assertTrue(frame.buttons.all { it.x + it.w <= frame.width - HudLayoutEngine.PADDING_BASE + 0.5f })
                assertClean(HudLayoutEngine.scaleFrame(frame, 320, 480), "speaker 320 font=$font cd=$cd")
                if (cd > 0) assertTrue("10→0 카운트", frame.texts.any { it.text == "남은 ${cd}초" })
            }
        }
        // 히트 테스트: 버튼 중심은 그 항목 index, 여백(margin) 포함
        val f = HudLayoutEngine.build(subtitle = sub, connected = true, replies = replies)
        val b1 = f.buttons.first { it.index == 1 }
        assertTrue(b1.contains(b1.x + b1.w / 2, b1.y + b1.h / 2))
        assertTrue(b1.contains(b1.x - 4f, b1.y, margin = 8f))
        assertFalse(b1.contains(f.buttons.first { it.index == 0 }.x + 2f, 10f))
        // 답장 없는 화면에는 버튼이 없다
        assertTrue(HudLayoutEngine.build(subtitle = sub, connected = true).buttons.isEmpty())
    }

    // ── 5. AUTO-TURN-HANDOFF-10S-01 (공통 부분) ───────────────────────

    @Test fun `AUTO-TURN-HANDOFF - 왼쪽 위 구석 10→0 카운트 · 자막과 대기 화면에 겹침 0 · 상태 count 로 전달`() {
        val other = SubtitleMessage(
            mode = HudMode.OTHER_KO, main = "여권을 보여 주시겠어요?", original = "Could you show me your passport?",
            badge = "[EN → KO] 상대 말", turn = "other", langName = "영어", state = "답장을 고르거나 발음해 보세요"
        )
        for (cd in 1..10) {
            val frame = HudLayoutEngine.build(
                subtitle = other,
                status = StatusMessage(connected = true, batteryPercent = 64, turn = "me", count = cd),
                connected = true, batteryPercent = 64,
                replies = listOf(ReplyOption("Yes, here it is.", "예스, 히어 잇 이즈", "네, 여기 있어요")),
                replySelected = 0, countdownSec = cd, avatarBubble = true
            )
            assertClean(frame, "countdown $cd")
            val cdText = frame.texts.firstOrNull { it.text == "남은 ${cd}초" }
            assertNotNull("남은 ${cd}초 표시", cdText)
            assertTrue("왼쪽 위 구석", cdText!!.left <= HudLayoutEngine.PADDING_BASE + 0.5f && cdText.top >= 0f)
            assertClean(HudLayoutEngine.scaleFrame(frame, 320, 480), "countdown 320 $cd")
        }
        // 0이면 표시하지 않는다
        val none = HudLayoutEngine.build(subtitle = other, connected = true, countdownSec = 0)
        assertFalse(none.texts.any { it.text.startsWith("남은 ") })
        // 화자별 말풍선 + 카운트 + 답장 스피커 버튼 조합
        val mine = SubtitleMessage(
            mode = HudMode.MY_PRON, main = "예스, 히어 잇 이즈", original = "Yes, here it is.",
            pronunciation = "예스, 히어 잇 이즈", koSource = "네, 여기 있어요",
            badge = "[KO → EN] 내 말 · 한글 발음", turn = "me", langName = "영어"
        )
        val combined = HudLayoutEngine.build(
            subtitle = mine,
            status = StatusMessage(connected = true, batteryPercent = 50, turn = "me", count = 5),
            connected = true, batteryPercent = 50, countdownSec = 5, avatarBubble = true
        )
        assertClean(combined, "mine + countdown")
        assertTrue(combined.texts.any { it.text == "남은 5초" })
    }

    @Test fun `AUTO-TURN-HANDOFF - TTS 에코 가드 상수(기존 300ms) 유지 · 수신 TTS 종료 후 가드는 런타임 소스에서 확인`() {
        assertEquals(300L, EchoGuard.COOLDOWN_AFTER_TTS_MS)
        val rt = listOf(
            File("src/main/java/com/balni/translator/phone/TranslatorRuntime.kt"),
            File("../phone/src/main/java/com/balni/translator/phone/TranslatorRuntime.kt")
        ).first { it.exists() }.readText()
        assertTrue("0.4초 에코 가드", rt.contains("REPLY_HANDOFF_ECHO_GUARD_MS = 400L"))
        assertTrue(rt.contains("fun onTtsFinishedForHandoff()"))
        assertTrue(rt.contains("fun swapToOtherNow()"))
        assertTrue(rt.contains("REPLY_WAIT_MS = 10_000L"))
    }
}
