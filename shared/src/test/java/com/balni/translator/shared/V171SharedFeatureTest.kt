package com.balni.translator.shared

import com.balni.translator.shared.engine.AutoLangDetect
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.StreamRetryPolicy
import com.balni.translator.shared.fallback.FallbackPolicy
import com.balni.translator.shared.hud.BubblePagePolicy
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.hud.HudRegion
import com.balni.translator.shared.offline.OfflinePhrase
import com.balni.translator.shared.offline.OfflinePhrasePack
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.SppOutboundQueue
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.session.SessionGeneration
import com.balni.translator.shared.turn.CallTranslationPolicy
import com.balni.translator.shared.turn.EchoGuard
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.7.1 (`versionCode 9`) 신규 계약 — 말풍선 페이지 실측 폭·줄 수 · 스트림 lean 폴백 · 전화 통역 자동 OFF ·
 * 분할 조각 턴 유지 · 세션 세대 · 자동감지 대상 언어 · SPP 유한 큐 · 오프라인 팩 미리보기/상태 문구.
 */
class V171SharedFeatureTest {

    private fun assertClean(frame: com.balni.translator.shared.hud.HudFrame, label: String) {
        val f = HudOverlapChecker.check(frame)
        assertTrue("$label 겹침 ${f.size}건: $f", f.isEmpty())
    }

    // ── ⑤ BUBBLE-PAGE-FIT-FIX-01 ───────────────────────────────────────
    private fun mineSubtitlePages(ko: String, foreign: String, pron: String, badge: String, langName: String): List<SubtitleMessage> {
        val iso = HudLayoutEngine.badgeIso(badge, "")
        val mp = BubblePagePolicy.paginateMine(ko, foreign, pron, iso)
        return (0 until mp.count).map { idx ->
            SubtitleMessage(
                id = "m-p${idx + 1}", mode = HudMode.MY_PRON,
                main = mp.pronText(idx), original = mp.origText(idx),
                pronunciation = if (idx == 0) pron else "",
                koSource = mp.koText(idx), badge = badge, fontSize = "auto", maxLines = 3,
                page = idx + 1, pages = mp.count,
                state = if (idx == 0) "읽는 중 · 마이크 꺼짐 — 1탭으로 계속" else "", turn = "me",
                langName = if (idx == 0) langName else ""
            )
        }
    }

    private fun renderedBubbleBody(frame: com.balni.translator.shared.hud.HudFrame): String {
        val body = frame.texts.filter { t ->
            t.region == HudRegion.MAIN && t.text != "--%" && t.text != "나 · 실시간" && t.text != "듣는 중" && !t.text.startsWith("[") &&
                // v1.8.7 ②: 한글 발음은 자동 축소로 가독 하한 20px 까지 내려간다(BUBBLE_FONT_PRON_MIN)
                ((t.bold && t.sizePx >= 19.5f) || (!t.bold && t.sizePx >= 17.5f))
        }
        return body.joinToString("") { it.text }.replace(" ", "")
    }

    @Test fun `v1_7_1 말풍선 정책 - 실제 폭 380px · 태그 폭 제외 · 상대 말 응답 유무별 줄 수`() {
        assertEquals(380f, BubblePagePolicy.BUBBLE_INNER_W, 0.01f)
        assertTrue("'내 말 · KO' 태그 폭을 뺀다", BubblePagePolicy.koWidth() < 380f && BubblePagePolicy.koWidth() > 280f)
        assertTrue("'한글 발음' 태그 폭을 뺀다", BubblePagePolicy.pronWidth() < 380f && BubblePagePolicy.pronWidth() > 280f)
        assertTrue(BubblePagePolicy.origWidth("EN") < 380f)
        assertTrue("긴 언어 코드 태그", BubblePagePolicy.origWidth("ZH-TW") < BubblePagePolicy.origWidth("JA"))
        assertEquals(5, BubblePagePolicy.otherLines(hasReplies = false))
        assertEquals(3, BubblePagePolicy.otherLines(hasReplies = true))
    }

    @Test fun `v1_7_1 긴 3단 말풍선 - 페이지 경계 글자 누락 0 · 한국어·외국어·발음 페이지 최대 수 동기화`() {
        val ko = "오늘 오후 세 시쯤에 호텔 근처 카페에서 만나는 게 어떨까요? 그때까지 여유가 있으시면 좋겠습니다. 아니면 조금 늦게 저녁에 봐도 괜찮아요. 편한 시간에 알려 주세요"
        val foreign = "Could you please tell me where the nearest subway station is and how long it takes to walk there from here? Thank you so much for your help."
        val pron = "쿠드 유 플리즈 텔 미 웨어 더 니어리스트 서브웨이 스테이션 이즈 앤드 하우 롱 잇 테익스 투 워크 데어 프롬 히어 쌩큐 쏘 머치 폴 유어 헬프"
        val badge = "[KO → EN] 내 말 · 한글 발음"
        val pages = mineSubtitlePages(ko, foreign, pron, badge, "영어")
        val iso = HudLayoutEngine.badgeIso(badge, "")
        val mp = BubblePagePolicy.paginateMine(ko, foreign, pron, iso)
        assertEquals("페이지 수 = 세 갈래 최대", mp.count, pages.size)
        assertTrue("한국어 원문이 여러 페이지", mp.ko.size >= 2)
        assertEquals(pages.size, pages.first().pages)
        for ((idx, sub) in pages.withIndex()) {
            val frame = HudLayoutEngine.build(
                subtitle = sub, status = StatusMessage(connected = true, turn = "me"),
                connected = true, avatarBubble = true
            )
            assertClean(frame, "mine page ${idx + 1}")
            assertFalse("페이지 ${idx + 1} 에서 잘림(…) 없음", frame.texts.any { it.region == HudRegion.MAIN && it.text.endsWith("…") })
            val expected = (mp.koText(idx) + mp.origText(idx) + mp.pronText(idx)).replace("\n", "").replace(" ", "")
            assertEquals("페이지 ${idx + 1} 렌더 글자가 페이지 조각과 정확히 같다", expected, renderedBubbleBody(frame))
        }
        // 페이지 수를 넘는 조각은 없다(최대 페이지 수와 동기화)
        assertTrue(mp.pron.size <= mp.count && mp.orig.size <= mp.count && mp.ko.size <= mp.count)
    }

    @Test fun `v1_7_1 긴 3단 말풍선 - 아랍어·태국어·영어 외국어 원문도 잘리지 않는다`() {
        val samples = listOf(
            "아랍어" to "هل يمكنك أن تخبرني أين تقع أقرب محطة مترو وكم من الوقت يستغرق المشي من هنا إلى هناك؟ شكرا جزيلا لك على المساعدة",
            "태국어" to "ช่วยบอกหน่อยได้ไหมว่าสถานีรถไฟใต้ดินที่ใกล้ที่สุดอยู่ที่ไหนและใช้เวลาเดินจากที่นี่ไปที่นั่นนานแค่ไหนขอบคุณมากเลยนะครับ",
            "영어" to "Could you please tell me where the nearest subway station is and how long it takes to walk there from here?"
        )
        val ko = "가장 가까운 지하철역이 어디인지 그리고 여기서 걸어서 얼마나 걸리는지 알려 주실 수 있나요? 도와주셔서 정말 감사합니다"
        val pron = "아나 어브하두 안 투크부르니 아이나 타까 아끄라부 마핫타 메트로 와 깜 민 알 왁트 야스타그리끄 알 마쉬 민 후나 일라 후나크"
        for ((label, foreign) in samples) {
            val badge = "[KO → XX] 내 말 · 한글 발음"
            val pages = mineSubtitlePages(ko, foreign, pron, badge, label)
            val iso = HudLayoutEngine.badgeIso(badge, "")
            val mp = BubblePagePolicy.paginateMine(ko, foreign, pron, iso)
            assertTrue("$label 외국어 원문 페이지 ${mp.orig.size}", mp.orig.size >= 1)
            for ((idx, sub) in pages.withIndex()) {
                val frame = HudLayoutEngine.build(
                    subtitle = sub, status = StatusMessage(connected = true, turn = "me"),
                    connected = true, avatarBubble = true
                )
                assertClean(frame, "$label mine page ${idx + 1}")
                assertFalse("$label 페이지 ${idx + 1} 잘림 없음: " + frame.texts.filter { it.region == HudRegion.MAIN && it.text.endsWith("…") }.map { it.text + "@" + it.sizePx }, frame.texts.any { it.region == HudRegion.MAIN && it.text.endsWith("…") })
                val expected = (mp.koText(idx) + mp.origText(idx) + mp.pronText(idx)).replace("\n", "").replace(" ", "")
                assertEquals("$label 페이지 ${idx + 1} 본문 전체 표시", expected, renderedBubbleBody(frame))
            }
        }
    }

    @Test fun `v1_7_1 발음보다 긴 한국어 원문 - 숨겨지는 페이지 없이 끝까지 보인다`() {
        val ko = "여권을 잃어버려서 그러는데 근처 경찰서나 대사관이 어디에 있는지 알려 주실 수 있나요? 그리고 가장 가까운 지하철역도 함께 알려 주세요"
        val foreign = "I lost my passport. Could you tell me where the nearest police station or embassy is?"
        val pron = "아이 로스트 마이 패스포트"
        val badge = "[KO → EN] 내 말 · 한글 발음"
        val iso = HudLayoutEngine.badgeIso(badge, "")
        val mp = BubblePagePolicy.paginateMine(ko, foreign, pron, iso)
        assertTrue("발음은 1페이지", mp.pron.size == 1)
        assertTrue("한국어 원문은 발음보다 많은 페이지", mp.ko.size > mp.pron.size)
        val pages = mineSubtitlePages(ko, foreign, pron, badge, "영어")
        assertEquals("숨기지 않고 최대 페이지 수만큼 보낸다", mp.ko.size, pages.size)
        assertTrue("마지막 페이지에도 한국어 원문이 남아 있다", pages.last().koSource.isNotBlank())
        val lastFrame = HudLayoutEngine.build(
            subtitle = pages.last(), status = StatusMessage(connected = true, turn = "me"),
            connected = true, avatarBubble = true
        )
        assertClean(lastFrame, "ko-only last page")
        val expected = mp.koText(pages.size - 1).replace("\n", "").replace(" ", "")
        assertEquals(expected, renderedBubbleBody(lastFrame))
        // 모든 페이지의 koSource 를 이어 붙이면 원문 전체와 같다
        val joinedKo = pages.joinToString("") { it.koSource }.replace("\n", "").replace(" ", "")
        assertEquals("한국어 원문 전체가 페이지에 빠짐없이 나뉜다", ko.replace(" ", ""), joinedKo)
    }

    @Test fun `v1_7_1 상대 말 말풍선 - 실제 폭·줄 수 기준 분배로 긴 번역이 잘리지 않는다`() {
        val samples = listOf(
            "هل يمكنك أن تخبرني أين تقع أقرب محطة مترو وكم من الوقت يستغرق المشي من هنا إلى هناك؟ شكرا جزيلا لك على المساعدة",
            "ช่วยบอกหน่อยได้ไหมว่าสถานีรถไฟใต้ดินที่ใกล้ที่สุดอยู่ที่ไหนและใช้เวลาเดินจากที่นี่ไปที่นั่นนานแค่ไหนขอบคุณมากเลยนะครับ",
            "Could you please tell me where the nearest subway station is and how long it takes to walk there from here? Thank you so much for your help."
        )
        val replies = listOf(
            com.balni.translator.shared.protocol.ReplyOption("Where is the station?", "웨어 이즈 더 스테이션", "역이 어디예요?"),
            com.balni.translator.shared.protocol.ReplyOption("It's near here.", "잇츠 니어 히어", "여기 근처예요")
        )
        for ((si, text) in samples.withIndex()) {
            for (hasReplies in listOf(false, true)) {
                val pages = BubblePagePolicy.paginateOther(text, hasReplies)
                for ((idx, lines) in pages.withIndex()) {
                    val sub = SubtitleMessage(
                        id = "o${si}-p${idx + 1}", mode = HudMode.OTHER_KO, main = lines.joinToString("\n"),
                        original = if (idx == 0) com.balni.translator.shared.text.TextCut.safeTruncate(text, 120) else "",
                        badge = "[XX → KO] 상대 말", fontSize = "auto", maxLines = 3, page = idx + 1, pages = pages.size,
                        state = "답장을 고르거나 발음해 보세요", turn = "me"
                    )
                    val frame = HudLayoutEngine.build(
                        subtitle = sub, status = StatusMessage(connected = true, turn = "me"),
                        connected = true, replies = if (hasReplies) replies else emptyList(), avatarBubble = true
                    )
                    assertClean(frame, "other $si p${idx + 1} replies=$hasReplies")
                    // 원문 작은 줄(18px 일반)의 `…` 는 120자 상한·2줄 상한에 따른 기존 표시 — 큰 줄(번역)에 `…` 가 없어야 한다
                    val bigTrunc = frame.texts.filter { it.region == HudRegion.MAIN && it.bold && it.sizePx >= 22f && it.text.endsWith("…") }
                    assertFalse("other $si p${idx + 1} replies=$hasReplies 큰 줄 잘림 없음: $bigTrunc", bigTrunc.isNotEmpty())
                    val bubbleBottom = (frame.bubbles.firstOrNull()?.let { it.y + it.h } ?: 9999f) + 1f
                    val big = frame.texts.filter { it.region == HudRegion.MAIN && it.bold && it.sizePx >= 22f && !it.text.startsWith("[") && it.baseline <= bubbleBottom }
                        .joinToString("") { it.text }.replace(" ", "")
                    assertEquals("other $si p${idx + 1} replies=$hasReplies 큰 줄 전체", lines.joinToString(" ").replace(" ", ""), big)
                }
                val joined = pages.joinToString("") { it.joinToString(" ") }.replace(" ", "")
                assertEquals("other $si replies=$hasReplies 전체 글자 보존", text.replace(" ", ""), joined)
            }
        }
    }

    // ── ④ STREAM-LEAN-FALLBACK-01 (순수 정책) ────────────────────────────
    @Test fun `v1_7_1 스트림 재시도 정책 - 잘림은 바로 lean · SSE 아님만 비스트리밍 폴백`() {
        assertEquals(StreamRetryPolicy.Action.DONE, StreamRetryPolicy.afterStream(hasResult = true, truncated = false, blocked = false))
        assertEquals(StreamRetryPolicy.Action.RETRY_LEAN, StreamRetryPolicy.afterStream(hasResult = true, truncated = true, blocked = false))
        assertEquals("미완성 JSON 절단도 바로 lean", StreamRetryPolicy.Action.RETRY_LEAN, StreamRetryPolicy.afterStream(hasResult = false, truncated = true, blocked = false, events = 3))
        assertEquals(StreamRetryPolicy.Action.SAFETY, StreamRetryPolicy.afterStream(hasResult = false, truncated = false, blocked = true))
        assertEquals(StreamRetryPolicy.Action.FALLBACK_NON_STREAM, StreamRetryPolicy.afterStream(hasResult = false, truncated = false, blocked = false, events = 0))
    }

    // ── ⑦ CALL-MODE-AUTO-OFF-FIX-01 ─────────────────────────────────────
    @Test fun `v1_7_1 전화 통역 모드 - 통화 전 프레임은 끄지 않는다 · 통화 끝 전이에서만 자동 OFF`() {
        val g = EchoGuard()
        g.setCallTranslationMode(true, 0L)
        assertTrue(g.callTranslationMode)
        // HFP 경로가 매 프레임 onCallActive(false) 를 불러도 모드가 유지된다
        repeat(10) { g.onCallActive(false, 100L + it) }
        assertTrue("통화 전 프레임 리셋 없음", g.callTranslationMode)
        assertFalse(g.callActive)
        // 일반 경로의 onAudioMode(0) 도 모드를 끄지 않는다
        g.onAudioMode(0, 300L)
        assertTrue(g.callTranslationMode)
        // 통화 시작 → 마이크 허용
        g.onCallActive(true, 400L)
        assertTrue(g.callActive)
        assertTrue("전화 통역 모드에서 통화 중 마이크 허용", g.canOpenMic(500L))
        // 통화 종료 전이에서만 모드가 꺼진다
        g.onCallActive(false, 600L)
        assertFalse(g.callActive)
        assertFalse(g.callTranslationMode)

        // onAudioMode 전이도 같다
        val g2 = EchoGuard()
        g2.setCallTranslationMode(true, 0L)
        g2.onAudioMode(2, 100L)   // MODE_IN_CALL
        assertTrue(g2.callActive && g2.callTranslationMode)
        g2.onAudioMode(0, 200L)
        assertFalse(g2.callActive)
        assertFalse(g2.callTranslationMode)

        // 정책 함수
        assertTrue(CallTranslationPolicy.armOnCall(callActive = true, callModeOn = true, sawCall = false))
        assertFalse(CallTranslationPolicy.armOnCall(callActive = false, callModeOn = true, sawCall = false))
        assertFalse("통화 전에는 자동 OFF 아님", CallTranslationPolicy.shouldAutoOffNow(callActive = false, callModeOn = true, sawCall = false))
        assertTrue("통화를 본 뒤 비활성이면 자동 OFF", CallTranslationPolicy.shouldAutoOffNow(callActive = false, callModeOn = true, sawCall = true))
        assertFalse(CallTranslationPolicy.shouldAutoOffNow(callActive = true, callModeOn = true, sawCall = true))
    }

    // ── ①③ 분할 조각 턴 유지 ────────────────────────────────────────────
    @Test fun `v1_7_1 턴 상태기계 - SHOW_OTHER·REPLY_WAIT 에 도착한 둘째 조각 RESULT_OTHER 도 SHOW_OTHER 유지`() {
        val m = TurnStateMachine()
        m.handle(TurnEvent.START)           // LISTEN_OTHER
        m.handle(TurnEvent.VAD_END)         // TRANSLATING (other)
        assertEquals(TurnState.SHOW_OTHER, m.handle(TurnEvent.RESULT_OTHER).state)
        assertEquals("me", m.turn)
        // 첫 조각 결과가 표시(SHOW_OTHER) 중일 때 둘째 조각 결과가 와도 턴이 'me' 로 남지 않고 SHOW_OTHER 로 맞춰진다
        val second = m.handle(TurnEvent.RESULT_OTHER)
        assertEquals(TurnState.SHOW_OTHER, second.state)
        assertEquals("me", second.turn)
        // REPLY_WAIT 중 둘째 조각 결과
        m.handle(TurnEvent.REPLY_WAIT_OPEN)
        assertEquals(TurnState.REPLY_WAIT, m.state)
        assertEquals(TurnState.SHOW_OTHER, m.handle(TurnEvent.RESULT_OTHER).state)
        // 내 말 둘째 조각 — SHOW_MINE 유지
        val m2 = TurnStateMachine()
        m2.handle(TurnEvent.START); m2.handle(TurnEvent.TAP_ME); m2.handle(TurnEvent.VAD_END)
        assertEquals(TurnState.SHOW_MINE, m2.handle(TurnEvent.RESULT_MINE).state)
        assertEquals(TurnState.SHOW_MINE, m2.handle(TurnEvent.RESULT_MINE).state)
    }

    // ── ⑥ SESSION-GEN-GUARD-01 ──────────────────────────────────────────
    @Test fun `v1_7_1 세션 세대 - bump 뒤 이전 세대는 current 가 아니다`() {
        val g = SessionGeneration()
        val first = g.current()
        assertTrue(g.isCurrent(first))
        val second = g.bump()
        assertFalse(g.isCurrent(first))
        assertTrue(g.isCurrent(second))
        g.bump()
        assertFalse(g.isCurrent(second))
        assertEquals(2, g.current())
    }

    // ── ⑨ AUTOLANG-OFFLINE-MLKIT-01 ─────────────────────────────────────
    @Test fun `v1_7_1 자동감지 대상 언어 - 감지어 우선 · 수동 언어 폴백`() {
        assertEquals("ja", AutoLangDetect.effectiveTargetLang(autoLangMode = true, detected = "ja", manualTargetLang = "en"))
        assertEquals("en", AutoLangDetect.effectiveTargetLang(autoLangMode = true, detected = "", manualTargetLang = "en"))
        assertEquals("en", AutoLangDetect.effectiveTargetLang(autoLangMode = false, detected = "ja", manualTargetLang = "en"))
        assertEquals("th", AutoLangDetect.effectiveTargetLang(autoLangMode = true, detected = "th", manualTargetLang = "en"))
    }

    // ── ⑪ SPP-ASYNC-QUEUE-FIX-01 ────────────────────────────────────────
    @Test fun `v1_7_1 SPP 유한 큐 - 상태·자막 최신값 덮어쓰기 · 우선 순서 · APK blocking · 유한 크기`() {
        val q = SppOutboundQueue(capacity = 3)
        assertTrue(q.offer(SppOutboundQueue.Item("status-old", SppOutboundQueue.Kind.STATUS)))
        assertTrue(q.offer(SppOutboundQueue.Item("status-new", SppOutboundQueue.Kind.STATUS)))
        assertEquals("상태는 덮어쓰기라 1건", 1, q.size())
        assertTrue(q.offer(SppOutboundQueue.Item("sub-1", SppOutboundQueue.Kind.SUBTITLE)))
        assertTrue(q.offer(SppOutboundQueue.Item("sub-2", SppOutboundQueue.Kind.SUBTITLE)))
        assertEquals(2, q.size())
        // APK 조각으로 큐를 가득 채운다
        assertTrue(q.offerBlocking(SppOutboundQueue.Item("apk-1", SppOutboundQueue.Kind.APK_CHUNK)))
        assertTrue(q.offerBlocking(SppOutboundQueue.Item("apk-2", SppOutboundQueue.Kind.APK_CHUNK)))
        assertTrue(q.offerBlocking(SppOutboundQueue.Item("apk-3", SppOutboundQueue.Kind.APK_CHUNK)))
        assertEquals(3, q.queueSize())
        // 비차단 offer 는 APK 로만 가득 차면 실패(버리지 않게 blocking 을 쓰라는 신호)
        assertFalse(q.offer(SppOutboundQueue.Item("reply", SppOutboundQueue.Kind.REPLY)))
        // take 순서: 최신 상태 → 최신 자막 → APK 조각(오래된 것부터)
        assertEquals("status-new", q.take()?.json)
        assertEquals("sub-2", q.take()?.json)
        assertEquals("apk-1", q.take()?.json)
        // 자리가 나면 blocking offer 성공
        assertTrue(q.offerBlocking(SppOutboundQueue.Item("apk-4", SppOutboundQueue.Kind.APK_CHUNK), maxWaitMs = 100))
        // clear & close
        q.clear()
        assertTrue(q.isEmpty())
        q.close()
        assertFalse(q.offer(SppOutboundQueue.Item("x", SppOutboundQueue.Kind.OTHER)))
        assertEquals(null, q.take())
    }

    @Test fun `v1_7_1 SPP 유한 큐 - 가득 찬 일반 큐는 오래된 비-APK 를 버리고 넣는다`() {
        val q = SppOutboundQueue(capacity = 2)
        q.offer(SppOutboundQueue.Item("a", SppOutboundQueue.Kind.OTHER))
        q.offer(SppOutboundQueue.Item("b", SppOutboundQueue.Kind.OTHER))
        assertTrue(q.offer(SppOutboundQueue.Item("c", SppOutboundQueue.Kind.OTHER)))
        assertEquals(2, q.queueSize())
        assertEquals("b", q.take()?.json)
        assertEquals("c", q.take()?.json)
    }

    // ── ⑫ OFFLINE-PACK-SETTING-BTN-FIX-01 ───────────────────────────────
    @Test fun `v1_7_1 오프라인 팩 - 미리보기 문구 · 상태 줄 · 응답 파싱 10문장 · 토큰 한도`() {
        assertEquals(600, OfflinePhrasePack.MAX_OUTPUT_TOKENS)
        val json = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":" +
            com.balni.translator.shared.MiniJson.quote(
                "{\"phrases\":[" + (1..10).joinToString(",") { i ->
                    "{\"text\":\"Phrase $i\",\"pronunciation_hangul\":\"프레이즈 $i\"}"
                } + "]}"
            ) + "}]}}]}"
        val pack = OfflinePhrasePack.parseResponse(json, "en", 123L)
        assertTrue(pack != null && pack.isComplete)
        val text = OfflinePhrasePack.previewText("영어", pack!!.phrases)
        assertTrue("10문장 미리보기", text.contains("1. 인사 · 안녕하세요") && text.contains("10. 응급"))
        assertTrue(text.contains("영어 · 10문장"))
        assertTrue("빈 팩 안내", OfflinePhrasePack.previewText("영어", emptyList()).contains("없어요"))
        assertEquals("받는 중… (영어 · 10문장) — 잠시만 기다려 주세요", OfflinePhrasePack.settingStatusLine("영어", busy = true, hasPack = false))
        assertTrue(OfflinePhrasePack.settingStatusLine("영어", busy = false, hasPack = true, phraseCount = 10).contains("미리보기 / 다시 받기"))
        assertTrue(OfflinePhrasePack.settingStatusLine("영어", busy = false, hasPack = false).contains("아직 받지 않음"))
        // 10개 미만이면 null
        val shortJson = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":" +
            com.balni.translator.shared.MiniJson.quote("{\"phrases\":[{\"text\":\"Hi\"}]}") + "}]}}]}"
        assertEquals(null, OfflinePhrasePack.parseResponse(shortJson, "en", 1L))
    }

    @Test fun `v1_7_1 취소된 요청 - 폴백 결정은 GEMINI·CANCELLED 로 조용히 끝`() {
        val d = FallbackPolicy.decide(errorKind = FallbackPolicy.KIND_CANCELLED, targetLang = "en")
        assertEquals(FallbackPolicy.KIND_CANCELLED, d.reason)
        assertFalse("취소는 SAFETY 아님", d.safetyBlock)
        // GeminiProtocol/스트림 정책과 무관하게 스키마는 그대로 유지
        assertTrue(GeminiProtocol.buildBody(com.balni.translator.shared.engine.TranslationRequest("r", Direction.TARGET_TO_KO, "en", text = "hi")).contains("\"maxOutputTokens\":800"))
    }
}
