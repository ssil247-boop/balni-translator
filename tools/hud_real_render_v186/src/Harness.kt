import android.content.Context
import android.graphics.Canvas
import com.balni.translator.glasses.HudState
import com.balni.translator.glasses.HudView
import com.balni.translator.shared.hud.HudFrame
import com.balni.translator.shared.hud.HudOverlapChecker
import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.ReplyMessage
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.v174.SubtitleWaitingPolicy
import java.io.File
import javax.imageio.ImageIO

/**
 * v1.8.6 실제 `HudView.onDraw` 렌더 추출기 — 안경 앱 소스(HudView.kt·HudState.kt)와
 * shared HudLayoutEngine.kt 를 그대로 컴파일해 JVM 소프트웨어 Canvas 로 래스터화한다.
 * (실기기 adb 연결 0대 — 실제 안경이 아니라 HudView.onDraw 코드가 그린 픽셀을 PNG 로 추출)
 *
 * v1.8.6 추가: PNG 전체 픽셀의 **RGB 히스토그램**(가장 많은 색 상위 8개) · alpha<255 픽셀 수 ·
 *  콘텐츠(글자·박스·선·말풍선) 바깥의 비검정 픽셀(strayLitPixels) · 저휘도 녹색 픽셀 수를 숫자로 출력한다.
 */
private const val VERSION_LABEL = "v1.8.6 · b19"

fun main() {
    val outDir = File("/workspace/downloads/balni_translator_v1_8_6")
    outDir.mkdirs()

    // ① 대기 화면 — 구석에 실제 설치 버전 v1.8.6 · b19
    render(
        outDir, "hud_v1_8_6_waiting_version.png",
        HudState(
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "other", tone = "자동"),
            btConnected = true,
            batteryPercent = 66,
            appVersionLabel = SubtitleWaitingPolicy.versionLabel("1.8.6", 19)
        ),
        expectVersionLabel = true
    )

    // ② 상대 말 번역 + 답장 2칸
    render(
        outDir, "hud_v1_8_6_other_reply.png",
        HudState(
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "other", tone = "자동"),
            btConnected = true,
            batteryPercent = 66,
            appVersionLabel = VERSION_LABEL
        ).withSubtitle(
            SubtitleMessage(
                id = "v185-other-1", mode = HudMode.OTHER_KO,
                main = "예약하셨나요? 창가 자리로 부탁드려요",
                original = "Do you have a reservation? Could we get a window seat?",
                badge = "[EN → KO] 상대 말",
                strip = "19:00 · 2명", turn = "other", mic = "폰",
                state = "답장을 고르거나 발음해 보세요", page = 1, pages = 1, langName = "영어"
            )
        ).withReply(
            ReplyMessage(
                "reply-v186-1",
                listOf(
                    ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
                    ReplyOption("No, I'll wait for a table.", "노, 아일 웨이트 포 어 테이블", "아니요, 자리를 기다릴게요")
                ),
                selected = 0, turn = "me", picked = -1
            )
        )
    )

    // ③ 내 말 Live 3줄 카드 — 한국어 원문 / 일본어 원문 / 한글 발음 (v1.8.6 ⑨)
    render(
        outDir, "hud_v1_8_6_mine_3line.png",
        HudState(
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "me", tone = "격식"),
            btConnected = true,
            batteryPercent = 66,
            appVersionLabel = VERSION_LABEL
        ).withSubtitle(
            SubtitleMessage(
                id = "v186-mine-1", mode = HudMode.MY_PRON,
                main = "요야쿠시마시타 마도기와노 세키데 오네가이시마스",
                original = "予約しました。窓側の席でお願いします",
                pronunciation = "요야쿠시마시타 마도기와노 세키데 오네가이시마스",
                koSource = "예약했습니다. 창가 자리로 부탁드려요",
                badge = "[KO → JA] 내 말 · 실시간",
                strip = "窓側の席", turn = "me", mic = "폰",
                state = "실시간 번역", page = 1, pages = 1, langName = "일본어"
            )
        )
    )

    // ④ 대기 화면 + 시끄러운 곳 안내(notice) + 버전 표기
    render(
        outDir, "hud_v1_8_6_waiting_notice.png",
        HudState(
            status = StatusMessage(text = "주변이 너무 시끄러워요 — 폰을 말하는 사람 가까이 두거나 1:1 모드로", connected = true, batteryPercent = 48, turn = "other", tone = "자동"),
            btConnected = true,
            batteryPercent = 48,
            notice = "주변이 너무 시끄러워요 — 폰을 말하는 사람 가까이 두거나 1:1 모드로",
            appVersionLabel = VERSION_LABEL
        ),
        expectVersionLabel = true
    )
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

fun render(outDir: File, name: String, state: HudState, expectVersionLabel: Boolean = false) {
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
}
