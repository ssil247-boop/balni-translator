import android.content.Context
import android.graphics.Canvas
import com.balni.translator.glasses.HudState
import com.balni.translator.glasses.HudView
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
 * v1.7.4 실제 `HudView.onDraw` 렌더 추출기 — 안경 앱 소스(HudView.kt·HudState.kt)와
 * shared HudLayoutEngine.kt 를 그대로 컴파일해 JVM 소프트웨어 Canvas 로 래스터화한다.
 * (실기기 adb 연결 0대 — 실제 안경이 아니라 HudView.onDraw 코드가 그린 픽셀을 PNG 로 추출)
 */
private const val VERSION_LABEL = "v1.7.4 · b12"

fun main() {
    val outDir = File("/workspace/downloads/balni_translator_v1_7_4")
    outDir.mkdirs()

    // ① 대기 화면 — 구석에 실제 설치 버전 v1.7.4 · b12
    render(
        outDir, "hud_v1_7_4_waiting_version.png",
        HudState(
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "other", tone = "자동"),
            btConnected = true,
            batteryPercent = 66,
            appVersionLabel = SubtitleWaitingPolicy.versionLabel("1.7.4", 12)
        ),
        expectVersionLabel = true
    )

    // ② 상대 말 번역 + 답장 2칸
    render(
        outDir, "hud_v1_7_4_other_reply.png",
        HudState(
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "other", tone = "자동"),
            btConnected = true,
            batteryPercent = 66,
            appVersionLabel = VERSION_LABEL
        ).withSubtitle(
            SubtitleMessage(
                id = "v174-other-1", mode = HudMode.OTHER_KO,
                main = "예약하셨나요? 창가 자리로 부탁드려요",
                original = "Do you have a reservation? Could we get a window seat?",
                badge = "[EN → KO] 상대 말",
                strip = "19:00 · 2명", turn = "other", mic = "폰",
                state = "답장을 고르거나 발음해 보세요", page = 1, pages = 1, langName = "영어"
            )
        ).withReply(
            ReplyMessage(
                "reply-v174-1",
                listOf(
                    ReplyOption("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
                    ReplyOption("No, I'll wait for a table.", "노, 아일 웨이트 포 어 테이블", "아니요, 자리를 기다릴게요")
                ),
                selected = 0, turn = "me", picked = -1
            )
        )
    )

    // ③ 내 말 발음 카드
    render(
        outDir, "hud_v1_7_4_mine_pron.png",
        HudState(
            status = StatusMessage(connected = true, batteryPercent = 72, turn = "me", tone = "격식"),
            btConnected = true,
            batteryPercent = 66,
            appVersionLabel = VERSION_LABEL
        ).withSubtitle(
            SubtitleMessage(
                id = "v174-mine-1", mode = HudMode.MY_PRON,
                main = "웨어 이즈 더 게이트 트웰브?",
                original = "Where is gate 12?",
                pronunciation = "웨어 이즈 더 게이트 트웰브?",
                koSource = "게이트 12는 어디예요?",
                badge = "[KO → EN] 내 말",
                strip = "Gate 12", turn = "me", mic = "폰",
                state = "읽는 중 · 마이크 꺼짐 — 1탭으로 계속", page = 1, pages = 1, langName = "영어"
            )
        )
    )

    // ④ 대기 화면 + 시끄러운 곳 안내(notice) + 버전 표기
    render(
        outDir, "hud_v1_7_4_waiting_notice.png",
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

fun render(outDir: File, name: String, state: HudState, expectVersionLabel: Boolean = false) {
    val view = HudView(Context())
    view.renderWidth = 480
    view.renderHeight = 640
    view.state = state
    val canvas = Canvas(480, 640)
    view.draw(canvas)
    val frame = view.buildFrame(480, 640)
    val findings = HudOverlapChecker.check(frame)

    var nonBlack = 0
    for (y in 0 until 640) for (x in 0 until 480) {
        if ((canvas.image.getRGB(x, y) and 0xFFFFFF) != 0) nonBlack++
    }
    val corners = listOf(0 to 0, 479 to 0, 0 to 639, 479 to 639).map { (x, y) -> canvas.image.getRGB(x, y) }
    val topLeftArgb = canvas.image.getRGB(0, 0)
    val out = File(outDir, name)
    ImageIO.write(canvas.image, "png", out)
    // PNG 재판독 — 배경 RGB #000000 자동 단언(모서리 + 테두리 + 배경 표본)
    val img = ImageIO.read(out)
    var badBackground = 0
    for (y in 0 until 640) for (x in 0 until 480) {
        val border = y < 2 || y >= 638 || x < 2 || x >= 478
        val sample = (x == 240 && y == 632) || (x == 240 && y == 600) || (x == 8 && y == 300)
        if (border || sample) {
            if ((img.getRGB(x, y) and 0xFFFFFF) != 0) badBackground++
        }
    }
    println(
        "$name: ${out.length()} bytes · frame=${frame.width}x${frame.height} · frame.background=0x" +
            Integer.toHexString(frame.background) +
            " · overlaps=${findings.size} · topLeftARGB=0x" + Integer.toHexString(topLeftArgb) +
            " · corners=" + corners.joinToString(",") { "0x" + Integer.toHexString(it) } +
            " · nonBlackPixels=$nonBlack (%.2f%%)".format(nonBlack * 100.0 / (480 * 640)) +
            " · badBackgroundPixels=$badBackground"
    )
    if (expectVersionLabel) {
        val has = frame.texts.any { it.text == VERSION_LABEL }
        println("  versionLabel '$VERSION_LABEL' in frame = $has")
        if (!has) error("대기 화면 버전 표기 없음: $name")
    }
    if (findings.isNotEmpty()) println("  findings: $findings")
    if (corners.any { it != -16777216 }) error("배경이 순수 #000000(0xFF000000)이 아님: $name")
    if (badBackground != 0) error("PNG 배경 RGB #000000 단언 실패($badBackground px): $name")
    if (frame.background != 0xFF000000.toInt()) error("frame.background 순검정 아님: $name")
    if (findings.isNotEmpty()) error("HUD 겹침 발견: $name")
}
