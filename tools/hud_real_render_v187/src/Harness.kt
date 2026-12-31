import android.content.Context
import android.graphics.Canvas
import com.balni.translator.glasses.HudState
import com.balni.translator.glasses.HudView
import com.balni.translator.shared.hud.HudFrame
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.hud.HudRegion
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.v174.SubtitleWaitingPolicy
import com.balni.translator.shared.v187.PronHangulV187
import java.io.File
import javax.imageio.ImageIO

/**
 * v1.8.7 실제 `HudView.onDraw` 렌더 추출기 — 안경 앱 소스(HudView.kt·HudState.kt)와
 * shared HudLayoutEngine.kt 를 그대로 컴파일해 JVM 소프트웨어 Canvas 로 래스터화한다.
 * (실기기 adb 연결 0대 — 실제 안경이 아니라 HudView.onDraw 코드가 그린 픽셀을 PNG 로 추출)
 *
 * v1.8.7 추가: `me` 턴 3줄(한국어 원문 / 해당 언어 번역 / 순수 한글 발음) — 스페인어 1줄·2줄,
 * 독일어 균형 2줄, 일본어(한자 원문) 순수 한글 발음의 한자·가나·라틴 잔여 0자를 자동 단언한다.
 */
private const val VERSION_LABEL = "v1.8.7 · b20"

fun main() {
    val outDir = File("/workspace/downloads/balni_translator_v1_8_7")
    outDir.mkdirs()

    // ① 대기 화면 — 구석에 실제 설치 버전 v1.8.7 · b20
    render(
        outDir, "hud_v1_8_7_waiting_version.png",
        HudState(
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "other", tone = "자동"),
            btConnected = true,
            batteryPercent = 66,
            appVersionLabel = SubtitleWaitingPolicy.versionLabel("1.8.7", 20)
        ),
        expectVersionLabel = true
    )

    // ② 내 말 스페인어 3줄 — 짧은 발음 1줄 자동 축소
    renderMine(
        outDir, "hud_v1_8_7_mine_es_3line.png",
        lang = "es", iso = "ES", langName = "스페인어",
        ko = "예약했습니다. 창가 자리로 부탁드려요",
        foreign = "He reservado una mesa junto a la ventana.",
        pron = "레세르바도 메사 훈토 아 벤타나",
        expectPronLines = 1
    )

    // ③ 내 말 스페인어 긴 발음 — 어절 기준 균형 2줄
    renderMine(
        outDir, "hud_v1_8_7_mine_es_long_2line.png",
        lang = "es", iso = "ES", langName = "스페인어",
        ko = "예약했습니다. 창가 자리로 부탁드려요",
        foreign = "He reservado una mesa junto a la ventana para dos personas.",
        pron = "에 레세르바도 우나 메사 훈토 아 라 벤타나 파라 도스 페르소나스",
        expectPronLines = 2
    )

    // ④ 내 말 독일어 3줄 — 순수 한글 발음 균형 2줄
    renderMine(
        outDir, "hud_v1_8_7_mine_de_3line.png",
        lang = "de", iso = "DE", langName = "독일어",
        ko = "예약했습니다. 창가 자리로 부탁드려요",
        foreign = "Ich habe einen Tisch am Fenster reserviert, bitte.",
        pron = "이히 하베 아인 티시 암 펜스터 레제르비르트 비테",
        expectPronLines = 2
    )

    // ⑤ 내 말 일본어 3줄 — 한자 원문이어도 발음 줄은 한자 0자 순수 한글
    renderMine(
        outDir, "hud_v1_8_7_mine_ja_3line.png",
        lang = "ja", iso = "JA", langName = "일본어",
        ko = "예약했습니다. 창가 자리로 부탁드려요",
        foreign = "予約しました。窓側の席でお願いします",
        pron = "요야쿠시마시타 마도기와노 세키데 오네가이시마스",
        expectPronLines = 2
    )
}

private fun mineSub(lang: String, iso: String, langName: String, ko: String, foreign: String, pron: String): SubtitleMessage =
    SubtitleMessage(
        id = "v187-mine-$lang-${pron.length}",
        mode = HudMode.MY_PRON,
        main = pron,
        original = foreign,
        pronunciation = pron,
        koSource = ko,
        badge = "[KO → $iso] 내 말 · 실시간",
        strip = "19:00 · 2명",
        turn = "me", mic = "폰", state = "실시간 번역",
        page = 1, pages = 1, langName = langName
    )

private fun renderMine(
    outDir: File,
    name: String,
    lang: String,
    iso: String,
    langName: String,
    ko: String,
    foreign: String,
    pron: String,
    expectPronLines: Int
) {
    val state = HudState(
        status = StatusMessage(connected = true, batteryPercent = 72, turn = "me", tone = "격식"),
        btConnected = true,
        batteryPercent = 66,
        appVersionLabel = VERSION_LABEL
    ).withSubtitle(mineSub(lang, iso, langName, ko, foreign, pron))
    val frame = render(outDir, name, state)
    val pronLines = frame.texts.filter { it.bold && it.region == HudRegion.MAIN && it.sizePx in 19.5f..24.5f && it.text.any { c -> c in '가'..'힣' } }
    val joined = pronLines.joinToString(" ") { it.text }
    println("  [$lang] pronLines=${pronLines.size} font=${pronLines.map { it.sizePx }} texts=$joined")
    val expectedPure = PronHangulV187.pureHangul(pron)
    if (pronLines.size != expectPronLines) error("$name: 발음 줄 수 ${pronLines.size} != $expectPronLines")
    if (PronHangulV187.foreignResidueCount(joined) != 0) error("$name: 발음 줄 잔여 문자 ${PronHangulV187.foreignResidueCount(joined)}")
    if (joined.replace(" ", "") != expectedPure.replace(" ", "")) error("$name: 발음 글자 누락/초과 ($joined vs $expectedPure)")
    if (pronLines.any { it.sizePx < 20f || it.sizePx > 24.5f }) error("$name: 발음 글자 크기 가독 하한 위반")
    if (expectPronLines == 2) {
        val w = pronLines.map { com.balni.translator.shared.hud.HudLayoutEngine.estimateWidth(it.text, it.sizePx) }
        println("  [$lang] 두 줄 폭 = $w (max 319)")
    }
}

/** 콘텐츠(글자·박스·선·말풍선·아바타·버튼) 영역 안인가 — 바깥에 비검정 픽셀이 1개라도 있으면 배경 오염 */
private fun insideContent(x: Int, y: Int, f: HudFrame, margin: Float): Boolean {
    val fx = x.toFloat()
    val fy = y.toFloat()
    for (t in f.texts) {
        // 글자는 estimatedWidth(추정 폭)보다 실제 글리프 잉크가 넘칠 수 있다(하네스 폰트 폭 추정 차이) — 20px 여유
        val tm = margin + 17f
        if (fx >= t.left - tm && fx <= t.right + tm && fy >= t.top - tm && fy <= t.bottom + tm) return true
    }
    for (b in f.boxes) {
        val pad = margin + b.strokeWidth
        if (fx >= b.x - pad && fx <= b.x + b.w + pad && fy >= b.y - pad && fy <= b.y + b.h + pad) return true
    }
    for (r in f.rules) {
        val pad = margin + r.strokeWidth
        val minX = minOf(r.x1, r.x2) - pad; val maxX = maxOf(r.x1, r.x2) + pad
        val minY = minOf(r.y1, r.y2) - pad; val maxY = maxOf(r.y1, r.y2) + pad
        if (fx >= minX && fx <= maxX && fy >= minY && fy <= maxY) return true
    }
    for (b in f.bubbles) {
        val pad = margin + b.strokeWidth + b.tailW
        if (fx >= b.x - pad && fx <= b.x + b.w + pad && fy >= b.y - pad && fy <= b.y + b.h + pad) return true
    }
    for (a in f.avatars) {
        val pad = margin + a.strokeWidth
        if (fx >= a.cx - a.r - pad && fx <= a.cx + a.r + pad && fy >= a.cy - a.r - pad && fy <= a.cy + a.r + pad) return true
    }
    for (btn in f.buttons) {
        val pad = margin + btn.strokeWidth
        if (fx >= btn.x - pad && fx <= btn.x + btn.w + pad && fy >= btn.y - pad && fy <= btn.y + btn.h + pad) return true
    }
    return false
}

fun render(outDir: File, name: String, state: HudState, expectVersionLabel: Boolean = false): HudFrame {
    val view = HudView(Context())
    view.renderWidth = 480
    view.renderHeight = 640
    view.state = state
    val canvas = Canvas(480, 640)
    view.draw(canvas)
    val frame = view.buildFrame(480, 640)
    val findings = HudOverlapChecker.check(frame)

    val out = File(outDir, name)
    ImageIO.write(canvas.image, "png", out)
    val img = ImageIO.read(out)

    val hist = HashMap<Int, Int>()
    var pureBlack = 0
    var lit = 0
    var translucent = 0
    var badBackground = 0
    var strayLit = 0
    var dimGreen = 0
    var minLitG = 255
    var maxLitG = 0
    for (y in 0 until 640) for (x in 0 until 480) {
        val argb = img.getRGB(x, y)
        val a = (argb ushr 24) and 0xFF
        val rgb = argb and 0xFFFFFF
        if (a != 255) translucent++
        if (rgb == 0) {
            pureBlack++
        } else {
            lit++
            val g = (rgb ushr 8) and 0xFF
            if (g < minLitG) minLitG = g
            if (g > maxLitG) maxLitG = g
            if (g < 0x60) dimGreen++
            if (!insideContent(x, y, frame, 3f)) strayLit++
            val key = rgb
            hist[key] = (hist[key] ?: 0) + 1
        }
        val border = y < 2 || y >= 638 || x < 2 || x >= 478
        val sample = (x == 240 && y == 632) || (x == 240 && y == 600) || (x == 8 && y == 300)
        if (border || sample) {
            if (rgb != 0) badBackground++
        }
    }
    val corners = listOf(0 to 0, 479 to 0, 0 to 639, 479 to 639).map { (x, y) -> img.getRGB(x, y) }
    val topColors = hist.entries.sortedByDescending { it.value }.take(8)
        .joinToString(", ") { "#%06X=%d".format(it.key, it.value) }
    println(
        "$name: ${out.length()} bytes · frame=${frame.width}x${frame.height} · frame.background=0x" +
            Integer.toHexString(frame.background) +
            " · overlaps=${findings.size} · corners=" + corners.joinToString(",") { "0x" + Integer.toHexString(it) } +
            " · total=307200 · pureBlack=$pureBlack (%.2f%%)".format(pureBlack * 100.0 / (480 * 640)) +
            " · lit=$lit (%.2f%%)".format(lit * 100.0 / (480 * 640)) +
            " · alphaLt255=$translucent · strayLitPixels=$strayLit · badBackgroundPixels=$badBackground" +
            " · distinctLitColors=${hist.size} · dimGreen(G<0x60)=$dimGreen · litG=$minLitG..$maxLitG"
    )
    println("  histogram(top): $topColors")
    if (expectVersionLabel) {
        val has = frame.texts.any { it.text == VERSION_LABEL }
        println("  versionLabel '$VERSION_LABEL' in frame = $has")
        if (!has) error("대기 화면 버전 표기 없음: $name")
    }
    if (findings.isNotEmpty()) println("  findings: $findings")
    if (corners.any { it != -16777216 }) error("배경이 순수 #000000(0xFF000000)이 아님: $name")
    if (translucent != 0) error("alpha<255 픽셀 발견($translucent px): $name")
    if (strayLit != 0) error("콘텐츠 바깥 비검정 픽셀 발견($strayLit px): $name")
    if (badBackground != 0) error("PNG 배경 RGB #000000 단언 실패($badBackground px): $name")
    if (frame.background != 0xFF000000.toInt()) error("frame.background 순검정 아님: $name")
    if (findings.isNotEmpty()) error("HUD 겹침 발견: $name")
    return frame
}
