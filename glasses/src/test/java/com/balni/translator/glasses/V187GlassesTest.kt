package com.balni.translator.glasses

import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.hud.HudShade
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.v174.SubtitleWaitingPolicy
import com.balni.translator.shared.v187.HudDiagV187
import com.balni.translator.shared.v187.PronHangulV187
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.8.7 (`versionCode 20`) 안경 계약 —
 *  · 전 언어 `me` 턴 3줄(한국어_해당 언어_순수 한글 발음) — 한자·가나·라틴 0자
 *  · 짧은 문장 1줄 자동 축소 / 긴 문장 균형 2줄 · HudOverlapChecker 겹침 0건
 *  · 대기 화면 `v1.8.7 · b20`
 *  · ④ 진단 모드(진단 줄/검정 비트맵/밝은 패턴) 소스·상태 계약
 */
class V187GlassesTest {

    private fun projectFile(module: String, path: String): File {
        val candidates = listOf(File("../$module/$path"), File("$module/$path"), File(path))
        return candidates.firstOrNull { it.exists() } ?: error("파일 없음: $module/$path")
    }

    private fun glassesSrc(name: String): String =
        projectFile("glasses", "src/main/java/com/balni/translator/glasses/$name").readText()

    private fun mineState(sub: SubtitleMessage): HudState = HudState(
        status = StatusMessage(connected = true, batteryPercent = 72, turn = "me", tone = "격식"),
        btConnected = true,
        batteryPercent = 66,
        appVersionLabel = SubtitleWaitingPolicy.versionLabel("1.8.7", 20)
    ).withSubtitle(sub)

    private fun mineFrame(sub: SubtitleMessage) = HudLayoutEngine.build(
        subtitle = sub,
        status = StatusMessage(connected = true, batteryPercent = 72, turn = "me"),
        connected = true,
        avatarBubble = true,
        versionLabel = SubtitleWaitingPolicy.versionLabel("1.8.7", 20)
    )

    @Test fun `v1_8_7 대기 화면 - v1_8_7 b20 버전 표기 · 순검정 · 겹침 0건`() {
        val label = SubtitleWaitingPolicy.versionLabel("1.8.7", 20)
        assertEquals("v1.8.7 · b20", label)
        val waiting = HudLayoutEngine.build(
            null,
            StatusMessage(connected = true, batteryPercent = 72, turn = "other", sessionActive = true),
            connected = true,
            versionLabel = label
        )
        assertEquals(0xFF000000.toInt(), waiting.background)
        assertNotNull(waiting.texts.firstOrNull { it.text == "v1.8.7 · b20" })
        assertTrue("대기 겹침 0건: ${HudOverlapChecker.check(waiting)}", HudOverlapChecker.check(waiting).isEmpty())
    }

    @Test fun `v1_8_7 ② 내 말 3줄 - 스페인어_독일어_일본어 순수 한글 발음 · 한자·가나·라틴 0자 · 겹침 0px`() {
        data class Case(val lang: String, val iso: String, val ko: String, val foreign: String, val pron: String)
        val cases = listOf(
            Case("es", "ES", "예약했습니다. 창가 자리로 부탁드려요", "He reservado. Una mesa junto a la ventana, por favor.", "에 레세르바도 우나 메사 훈토 아 라 벤타나 포르 파보르"),
            Case("de", "DE", "예약했습니다. 창가 자리로 부탁드려요", "Ich habe reserviert. Ein Tisch am Fenster, bitte.", "이히 하베 레제르비르트 아인 티시 암 펜스터 비테"),
            Case("ja", "JA", "예약했습니다. 창가 자리로 부탁드려요", "予約しました。窓側の席でお願いします", "요야쿠시마시타 마도기와노 세키데 오네가이시마스")
        )
        for (c in cases) {
            val sub = SubtitleMessage(
                id = "v187-mine-${c.lang}",
                mode = HudMode.MY_PRON,
                main = c.pron,
                original = c.foreign,
                pronunciation = c.pron,
                koSource = c.ko,
                badge = "[KO → ${c.iso}] 내 말 · 실시간",
                strip = "19:00 · 2명",
                turn = "me", mic = "폰", state = "실시간 번역",
                page = 1, pages = 1, langName = c.lang
            )
            val frame = mineFrame(sub)
            assertEquals(0xFF000000.toInt(), frame.background)
            assertTrue("${c.lang} 겹침 0건: ${HudOverlapChecker.check(frame)}", HudOverlapChecker.check(frame).isEmpty())
            val texts = frame.texts.map { it.text }
            val all = texts.joinToString(" | ")
            assertTrue("${c.lang} ① 한국어 원문: $all", texts.any { it.contains("예약했습니다") || it.contains("창가") })
            assertTrue("${c.lang} ② 번역문 표시", texts.any { it.trim().isNotEmpty() && (it.contains(c.foreign.take(4)) || it.contains(c.foreign.take(3))) } || all.contains("予約") || all.contains("Ich habe") || all.contains("He reservado"))
            assertTrue("${c.lang} ③ 한글 발음 태그", texts.contains("한글 발음"))
            // 발음 줄에 한자·가나·라틴 잔여 0자 — 발음 조각(굵은 20~24px)만 검사
            val pronTexts = frame.texts.filter { t -> t.bold && t.sizePx in 19.5f..24.5f && t.region == com.balni.translator.shared.hud.HudRegion.MAIN }
            assertTrue("${c.lang} 발음 줄 존재", pronTexts.isNotEmpty())
            val pronJoined = pronTexts.joinToString(" ") { it.text }
            assertEquals("${c.lang} 발음 줄 잔여 문자 0: $pronJoined", 0, PronHangulV187.foreignResidueCount(pronJoined))
            assertTrue("${c.lang} 순수 한글", PronHangulV187.pureHangul(pronJoined) == pronJoined.trim())
        }
    }

    @Test fun `v1_8_7 ② 짧은 발음 1줄 축소 · 긴 발음 균형 2줄 렌더 · 한자 섞여도 발음 줄에 원문 0자`() {
        // 짧은 문장: 1줄 · 기준 24px 그대로 또는 축소(20px 이상)
        val shortSub = SubtitleMessage(
            id = "v187-short", mode = HudMode.MY_PRON, main = "헬로",
            original = "Hello", pronunciation = "헬로", koSource = "안녕하세요",
            badge = "[KO → EN] 내 말 · 실시간", turn = "me", page = 1, pages = 1, langName = "영어"
        )
        val shortFrame = mineFrame(shortSub)
        assertTrue("짧은 발음 겹침 0건", HudOverlapChecker.check(shortFrame).isEmpty())
        val shortPron = shortFrame.texts.filter { it.bold && it.region == com.balni.translator.shared.hud.HudRegion.MAIN && it.text.contains("헬로") }
        assertTrue("짧은 발음 1줄", shortPron.size == 1)
        val shortTexts = shortFrame.texts.map { it.text }
        assertEquals("짧은 발음 1줄 유지", 1, shortTexts.count { it == "헬로" })

        // 긴 문장: 균형 2줄 — 같은 20~24px 굵은 발음 줄이 2개
        val longPron = "요야쿠시마시타 마도기와노 세키데 오네가이시마스"
        val longSub = SubtitleMessage(
            id = "v187-long", mode = HudMode.MY_PRON, main = longPron,
            original = "予約しました。窓側の席でお願いします",
            pronunciation = longPron, koSource = "예약했습니다. 창가 자리로 부탁드려요",
            badge = "[KO → JA] 내 말 · 실시간", turn = "me", page = 1, pages = 1, langName = "일본어"
        )
        val longFrame = mineFrame(longSub)
        assertTrue("긴 발음 겹침 0건: ${HudOverlapChecker.check(longFrame)}", HudOverlapChecker.check(longFrame).isEmpty())
        val pronLines = longFrame.texts.filter { it.bold && it.region == com.balni.translator.shared.hud.HudRegion.MAIN && it.sizePx in 19.5f..24.5f }
        assertEquals("긴 발음은 균형 2줄", 2, pronLines.size)
        assertEquals("글자 누락 0", longPron.replace(" ", ""), pronLines.joinToString("") { it.text }.replace(" ", ""))
        assertTrue("발음 2줄 잔여 0", PronHangulV187.foreignResidueCount(pronLines.joinToString(" ") { it.text }) == 0)

        // 한자가 섞인 발음(보강 전/실패) 이어도 발음 줄에 한자·원문이 새지 않는다 — 발음 필드가 원문이면 발음 줄 없음
        val dirtySub = SubtitleMessage(
            id = "v187-dirty", mode = HudMode.MY_PRON, main = "予約しました 窓側の席",
            original = "予約しました。窓側の席でお願いします", pronunciation = "予約しました 窓側の席",
            koSource = "예약했습니다. 창가 자리로 부탁드려요",
            badge = "[KO → JA] 내 말 · 실시간", turn = "me", page = 1, pages = 1, langName = "일본어"
        )
        val dirtyFrame = mineFrame(dirtySub)
        assertTrue("한자 섞인 발음 겹침 0건", HudOverlapChecker.check(dirtyFrame).isEmpty())
        assertFalse("발음 줄에 한자·가나가 남지 않는다", dirtyFrame.texts.any { it.text.contains("予約") && it.bold && it.sizePx in 19.5f..24.5f && it.region == com.balni.translator.shared.hud.HudRegion.MAIN })
    }

    @Test fun `v1_8_7 ④ 진단 모드 - 소스 계약 · 상태 접근자 · 진단 줄_비트맵_패턴 분기`() {
        val hv = glassesSrc("HudView.kt")
        assertTrue(hv.contains("HudDiagV187.useBlackBitmap(diag)"))
        assertTrue(hv.contains("HudDiagV187.useDensePattern(diag)"))
        assertTrue(hv.contains("HudDiagV187.showInfo(diag)"))
        assertTrue(hv.contains("canvas.drawBitmap(bmp, null, diagDst, null)"))
        assertTrue(hv.contains("var diagLine: String"))
        val ha = glassesSrc("HudActivity.kt")
        assertTrue(ha.contains("private fun updateDiagLine()"))
        assertTrue(ha.contains("windowFlags = lp.flags"))
        assertTrue(ha.contains("viewLayerType = hudView.layerType"))
        assertTrue(ha.contains("decorFormat = lp.format"))
        assertTrue(ha.contains("hardwareAccelerated = hudView.isHardwareAccelerated"))
        // HudState 접근자
        val st = HudState(status = StatusMessage(connected = true, diagMode = "info"))
        assertEquals("info", st.diagModeForHud())
        assertEquals("off", HudState().diagModeForHud())
        // 진단 모드여도 레이아웃 자체는 그대로(겹침 0) — 상태에 diagMode 를 실어도 안경 프레임 계산에 영향 없음
        val frame = HudLayoutEngine.build(
            null,
            StatusMessage(connected = true, batteryPercent = 72, turn = "other", diagMode = "dense"),
            connected = true,
            versionLabel = "v1.8.7 · b20"
        )
        assertTrue(HudOverlapChecker.check(frame).isEmpty())
        assertTrue(HudDiagV187.MODES.contains(st.diagModeForHud()))
    }
}
