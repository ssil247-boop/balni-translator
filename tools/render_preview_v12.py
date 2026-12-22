#!/usr/bin/env python3
"""Balni 양방향 통역 v1.2 예상화면 2장.

1) /workspace/downloads/balni_translator_v1_2/preview_v1_2_phone.png   — 1920×1080
   폰 심플 메인 v1.2: 언어칩 4개(한↔영/한↔일/한↔중/🌐 더) · 상태줄 안경 배터리 78% ·
   추천 답변 2건(외국어 원문→한글 발음→해석) · 🌐 더 14개 2열 그리드 · ⚙ 설정 사용량(추정치)
2) /workspace/downloads/balni_translator_v1_2/preview_v1_2_glasses.png — 1920×1080
   로키드 안경 480×640 #00FF66 HUD 1:1 픽셀 3상태 —
   A 추천 답변 3단×2건(▶ 1. 선택·구분선·상단 우측 배터리 78%·3초 이어듣기 대기·이어폰 TTS)
   B 내 말 한글 발음 + 읽기 잠금
   C 긴급 24px 3줄 + 오프라인 안내(notice) + 저전력 12%

HUD 좌표는 shared/HudLayoutEngine.kt(v1.2) 와 같은 숫자로 그린다:
  상단 우측 배터리 (우측 464, baseline 14+18×0.82), 본문 시작 y=40, 메인 끝 420
  답장 블록 = header 20 + 2×(18×1.06+4+25×1.06+2+16×1.06=68.54) + gap 8 = 165.08 → replyTop 254.92
  상태줄: 연결 · 턴 · 마이크 · (저전력/잠금/3초 이어듣기 대기/이어폰 TTS) — 배터리는 상단 %
"""
import os
from PIL import Image, ImageDraw, ImageFont

FONT_K = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"
FONT_M = "/usr/share/fonts/pickle-hwp/NotoSansMonoCJKkr-Regular.ttf"
OUT_DIR = "/workspace/downloads/balni_translator_v1_2"
os.makedirs(OUT_DIR, exist_ok=True)

W, H = 1920, 1080
BG = (7, 12, 9)
SURFACE = (15, 24, 19)
SURFACE2 = (22, 35, 27)
PRIMARY = (0, 230, 118)
PRIMARY_D = (0, 137, 74)
TEXT = (232, 245, 238)
DIM = (169, 194, 182)
DIVIDER = (31, 51, 40)
INPUT_BG = (11, 19, 14)
WARN = (255, 213, 79)
HUD_BRIGHT = (0, 255, 102)
HUD_NORMAL = (0, 204, 82)
HUD_DIM = (0, 164, 68)

_cache = {}


def font(path, size):
    key = (path, size)
    if key not in _cache:
        _cache[key] = ImageFont.truetype(path, size)
    return _cache[key]


def fk(size):
    return font(FONT_K, size)


def fm(size):
    return font(FONT_M, size)


def draw_text(d, xy, text, f, color, anchor="la", bold=False):
    if bold:
        d.text(xy, text, font=f, fill=color, anchor=anchor, stroke_width=1, stroke_fill=color)
    else:
        d.text(xy, text, font=f, fill=color, anchor=anchor)


def round_rect(d, box, radius, fill=None, outline=None, width=1):
    d.rounded_rectangle(box, radius=radius, fill=fill, outline=outline, width=width)


# ══════════════════════════════════════════════════════════════════
# 1) 안경 HUD 3상태 (480×640, 1:1)
# ══════════════════════════════════════════════════════════════════
PW, PH = 480, 640
PAD = 16
MAIN_BOTTOM = 420
RULE_Y = 446
STRIP_TOP = 458
TOP_ROW_H = 26


def hud_base():
    im = Image.new("RGB", (PW, PH), (0, 0, 0))
    d = ImageDraw.Draw(im)
    return im, d


def hud_battery(d, pct):
    size = 18
    right = PW - PAD
    text = f"{pct}%" if pct is not None else "--%"
    shade = HUD_BRIGHT if (pct is not None and pct <= 20) else HUD_NORMAL
    baseline = 14 + size * 0.82
    draw_text(d, (right, baseline), text, fm(size), shade, anchor="rs", bold=(pct is not None and pct <= 20))
    if pct is not None:
        tw = len(text) * size * 0.62
        bw, bh = 24, 13
        bx = right - tw - 5 - bw
        by = 14 + (size * 0.82 - bh) / 2
        d.rectangle([bx, by, bx + bw, by + bh], outline=shade, width=2)
        d.rectangle([bx + bw, by + bh * 0.28, bx + bw + 2.5, by + bh * 0.72], fill=shade)
        fillw = max(1, (bw - 4) * pct / 100)
        d.rectangle([bx + 2, by + 2, bx + 2 + fillw, by + bh - 2], fill=HUD_BRIGHT if pct <= 20 else HUD_NORMAL)


def hud_bottom(d, strip, status_line, hint, battery_low=False):
    d.line([PAD, RULE_Y, PW - PAD, RULE_Y], fill=HUD_DIM, width=1)
    y = STRIP_TOP + 8
    if strip:
        draw_text(d, (PAD, y + 20 * 0.82), strip, fm(20), HUD_BRIGHT, anchor="ls", bold=True)
        y += 20 * 1.20 + 6
    else:
        y += 6
    size = 16
    draw_text(d, (PAD, y + size * 0.82), status_line, fm(size), HUD_NORMAL, anchor="ls")
    y += size * 1.24 + 4
    hs = 14
    draw_text(d, (PAD, y + hs * 0.82), hint, fm(hs), HUD_DIM, anchor="ls")


def hud_state_a():
    """추천 답변 3단×2건 — 선택 ▶ 1. · 구분선 · 상단 우측 배터리 78% · 3초 이어듣기 대기 · 이어폰 TTS"""
    im, d = hud_base()
    hud_battery(d, 78)
    y = 14 + TOP_ROW_H  # 40
    badge = "[EN → KO] 상대 말"
    draw_text(d, (PAD, y + 18 * 0.82), badge, fm(18), HUD_NORMAL, anchor="ls", bold=True)
    y += 18 * 1.06 + 8
    draw_text(d, (PAD, y + 30 * 0.82), "예약하셨나요?", fm(30), HUD_BRIGHT, anchor="ls", bold=True)
    y += 30 * 1.25
    draw_text(d, (PAD, y + 20 * 0.82 - 8), "Do you have a reservation?", fm(20), HUD_NORMAL, anchor="ls")
    # main content limit = replyTop - 4 = 250.92
    reply_top = MAIN_BOTTOM - (16 * 1.25 + 2 * (18 * 1.06 + 4 + 25 * 1.06 + 2 + 16 * 1.06) + 8)  # 254.92
    header = "[추천 답변] 1/2 ↑ 질문 보기"
    draw_text(d, (PAD, reply_top + 16 * 0.82), header, fm(16), HUD_NORMAL, anchor="ls", bold=True)
    yy = reply_top + 16 * 1.25
    opts = [
        ("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
        ("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요"),
    ]
    orig_size, pron_size, mean_size = 18, 25, 16
    for i, (orig, pron, mean) in enumerate(opts):
        sel = i == 0
        shade = HUD_BRIGHT if sel else HUD_NORMAL
        prefix = "▶ " if sel else ""
        draw_text(d, (PAD, yy + orig_size * 0.82), f"{prefix}{i + 1}. {orig}", fm(orig_size), shade, anchor="ls", bold=sel)
        yy += orig_size * 1.06 + 4
        draw_text(d, (PAD, yy + pron_size * 0.82), pron, fm(pron_size), shade, anchor="ls", bold=sel)
        yy += pron_size * 1.06 + 2
        draw_text(d, (PAD, yy + mean_size * 0.82), f"→ {mean}", fm(mean_size), HUD_NORMAL if sel else HUD_DIM, anchor="ls")
        yy += mean_size * 1.06
        if i < len(opts) - 1:
            div = yy + 4
            d.line([PAD, div, PW - PAD, div], fill=HUD_DIM, width=1)
            yy += 8
    hud_bottom(d, "19:00 · 2명", "● 연결 · 상대 차례 · 🎤 폰 · 3초 이어듣기 대기 · 이어폰 TTS", "1탭: 답장 선택 · 길게: 상대 말 · 두 번 탭: 종료")
    return im


def hud_state_b():
    """내 말 한글 발음 + 읽기 잠금 — 배터리 55% · 잠금"""
    im, d = hud_base()
    hud_battery(d, 55)
    y = 40
    draw_text(d, (PAD, y + 18 * 0.82), "[KO → EN] 내 말 · 한글 발음", fm(18), HUD_NORMAL, anchor="ls", bold=True)
    y += 18 * 1.06 + 8
    for line in ["웨어 이즈 더", "게이트 트웰브?"]:
        draw_text(d, (PAD, y + 30 * 0.82), line, fm(30), HUD_BRIGHT, anchor="ls", bold=True)
        y += 30 * 1.25
    draw_text(d, (PAD, y + 20 * 0.82 - 8), "Where is Gate 12?", fm(20), HUD_NORMAL, anchor="ls")
    y += 20 * 1.16
    draw_text(d, (PAD, y + 16 * 0.82), "읽는 중 · 마이크 꺼짐 — 안경 1탭 = 재개", fm(16), HUD_DIM, anchor="ls")
    hud_bottom(d, "Gate 12", "● 연결 · 내 차례 · 🔇 폰 · 🔒 잠금", "1탭: 재개·다음 · 길게: 상대 말 · 두 번 탭: 종료")
    return im


def hud_state_c():
    """긴급 24px 3줄 + 오프라인 안내(notice) + 저전력 12%"""
    im, d = hud_base()
    hud_battery(d, 12)
    y = 40
    draw_text(d, (PAD, y + 18 * 0.82), "[EN → KO] 상대 말 · 🚨 긴급 1/2", fm(18), HUD_NORMAL, anchor="ls", bold=True)
    y += 18 * 1.06 + 8
    lines = ["지금 당장 구급차를 불러", "주세요. 아버지가 가슴 통증을", "느끼고 숨을 쉬지 못하고 있어요."]
    for line in lines:
        draw_text(d, (PAD, y + 24 * 0.82), line, fm(24), HUD_BRIGHT, anchor="ls", bold=True)
        y += 24 * 1.25
    y += 8
    draw_text(d, (PAD, y + 20 * 0.82 - 8), "Call an ambulance right now.", fm(20), HUD_NORMAL, anchor="ls")
    # notice pinned at bottom of main region
    ns = 16
    draw_text(d, (PAD, MAIN_BOTTOM - ns * 0.24), "인터넷이 없어요 — 폰 안 번역으로 계속해요", fm(ns), HUD_NORMAL, anchor="ls", bold=True)
    hud_bottom(d, "119", "● 연결 · 상대 차례 · 🎤 폰 · ⚠ 저전력", "1탭: 재개·다음 · 길게: 상대 말 · 두 번 탭: 종료")
    return im


def build_glasses_preview():
    canvas = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(canvas)
    draw_text(d, (60, 40), "Balni 양방향 통역 v1.2 — 로키드 안경 HUD (480×640 · #00FF66 단색 · 겹침 0px)", fk(30), TEXT, bold=True)
    draw_text(d, (60, 90), "상단 우측 16px급 배터리 아이콘 + %(미수신 --%, 20% 이하 강조) · 추천 답변 3단×2건(외국어 원문→한글 발음→해석 · 구분선 1 · ▶ 선택) · 하단 상태줄 축약", fk(18), DIM)

    states = [("A. 추천 답변 3단×2건 + 배터리 78% + 3초 이어듣기 대기·이어폰 TTS", hud_state_a()),
              ("B. 내 말 한글 발음 + 읽기 잠금(배터리 55%)", hud_state_b()),
              ("C. 긴급 24px 3줄 + 오프라인 안내 + 저전력 12%", hud_state_c())]
    xs = [60, 720, 1380]
    for (label, im), x in zip(states, xs):
        yy = 150
        round_rect(d, [x - 1, yy - 1, x + PW + 1, yy + PH + 1], 2, outline=(40, 60, 50), width=1)
        canvas.paste(im, (x, yy))
        draw_text(d, (x, yy + PH + 14), label, fk(16), TEXT)
    draw_text(d, (60, 860), "HudLayoutEngine v1.2 검증: 상태별 HudOverlapChecker 0건(배터리 -1·0·5·20·21·100 / 야간 / 답장 선택 0·1 / notice 동시 표시).", fk(18), PRIMARY)
    draw_text(d, (60, 900), "하단 상태줄 예:  ● 연결 · 상대 차례 · 🎤 폰 · 3초 이어듣기 대기 · 이어폰 TTS   /   ● 연결 · 상대 차례 · 🎤 폰 · ⚠ 저전력", fk(18), DIM)
    draw_text(d, (60, 950), "미확인(실기기): 480×640 실시인성 · 모노스페이스 이모지 글리프 · 안경 터치(1탭/두 번 탭)·실블루투스 SPP · 배터리 실측 · 실Gemini API · 실음성.", fk(17), WARN)
    out = os.path.join(OUT_DIR, "preview_v1_2_glasses.png")
    canvas.save(out)
    return out


# ══════════════════════════════════════════════════════════════════
# 2) 폰 화면 + 🌐 더 그리드 + ⚙ 사용량(추정치)
# ══════════════════════════════════════════════════════════════════
def build_phone_preview():
    canvas = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(canvas)
    draw_text(d, (60, 34), "Balni 양방향 통역 v1.2 — 폰 메인(심플) · 더보기 2열 그리드 · 설정 사용량(추정치)", fk(30), TEXT, bold=True)

    # ── 폰 프레임 ─────────────────────────────────────────────
    px, py, pw, ph = 60, 96, 560, 956
    round_rect(d, [px, py, px + pw, py + ph], 36, fill=BG, outline=(40, 60, 50), width=2)
    cx = px + 24
    cw = pw - 48
    y = py + 22
    draw_text(d, (cx, y), "Balni 양방향 통역", fk(26), TEXT, bold=True)
    round_rect(d, [px + pw - 76, y - 4, px + pw - 26, y + 44], 22, fill=SURFACE2, outline=DIVIDER)
    draw_text(d, (px + pw - 51, y + 20), "설정", fk(19), PRIMARY, anchor="mm")
    y += 54
    draw_text(d, (cx, y), "● 대기 중 · 상대 차례 · 안경 연결됨 · 배터리 78%", fk(19), DIM)
    y += 36

    draw_text(d, (cx, y), "언어 쌍", fk(19), DIM, bold=True)
    y += 28
    chips = ["한↔영", "한↔일", "한↔중", "더 보기"]
    gap = 8
    bw = (cw - gap * 3) // 4
    for i, c in enumerate(chips):
        bx = cx + i * (bw + gap)
        sel = i == 0
        round_rect(d, [bx, y, bx + bw, y + 56], 16, fill=PRIMARY if sel else SURFACE, outline=None if sel else DIVIDER)
        draw_text(d, (bx + bw // 2, y + 28), c, fk(20), (4, 19, 10) if sel else TEXT, anchor="mm", bold=True)
    y += 62
    draw_text(d, (cx, y), "언어: 한국어 ↔ 영어 · 마이크: 폰 마이크 · 톤: 자동", fk(17), DIM)
    y += 34

    round_rect(d, [cx, y, cx + cw, y + 54], 16, fill=PRIMARY)
    draw_text(d, (cx + cw // 2, y + 27), "▶ 통역 시작", fk(22), (4, 19, 10), anchor="mm", bold=True)
    y += 62
    hw = (cw - 10) // 2
    for i, label in enumerate(["우리말 말하기", "외국어 듣기"]):
        bx = cx + i * (hw + 10)
        round_rect(d, [bx, y, bx + hw, y + 62], 18, fill=SURFACE, outline=DIVIDER)
        draw_text(d, (bx + hw // 2, y + 31), label, fk(20), TEXT, anchor="mm", bold=True)
    y += 70
    draw_text(d, (cx, y), "한 번 누르면 우리말 · 꾹 누르면 외국어", fk(16), DIM)
    y += 30

    # 결과 카드
    card_top = y
    card_h = 392
    round_rect(d, [cx - 6, y, cx + cw + 6, y + card_h], 22, fill=SURFACE, outline=DIVIDER)
    x2 = cx + 14
    y += 12
    draw_text(d, (x2, y), "상대 말 → 한국어 · 온라인 번역", fk(18), PRIMARY, bold=True)
    y += 26
    draw_text(d, (x2, y), "예약하셨나요?", fk(30), TEXT, bold=True)
    y += 40
    draw_text(d, (x2, y), "Do you have a reservation?", fk(21), DIM)
    y += 28
    draw_text(d, (x2, y), "답장 제안 2개 — 안경 또는 위 버튼으로 골라 바로 읽어 보세요", fk(18), PRIMARY, bold=True)
    y += 28
    for i, (orig, pron, meaning) in enumerate([
        ("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
        ("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요"),
    ]):
        round_rect(d, [x2, y, x2 + cw - 28, y + 80], 14, fill=SURFACE2, outline=PRIMARY_D)
        draw_text(d, (x2 + 12, y + 6), f"{i + 1}. {orig}", fk(17), TEXT, bold=True)
        draw_text(d, (x2 + 12, y + 30), f"발음 {pron}", fk(17), PRIMARY)
        draw_text(d, (x2 + 12, y + 54), f"({meaning})", fk(16), DIM)
        y += 86
    draw_text(d, (x2, y), "다가오는 주말 예약 가능 여부를 확인해 드릴게요", fk(17), WARN)
    y = card_top + card_h + 10

    draw_text(d, (cx, y), "오늘 42번 사용 (500번까지)", fk(21), TEXT, bold=True)
    y += 28
    draw_text(d, (cx, y), "무료 사용은 오후 4~5시에 다시 채워져요.", fk(18), DIM)
    y += 34
    round_rect(d, [cx, y, cx + cw, y + 58], 16, fill=SURFACE2, outline=PRIMARY_D)
    draw_text(d, (cx + cw // 2, y + 29), "상대에게 보여주기 카드", fk(20), PRIMARY, anchor="mm", bold=True)

    # ── 더보기 2열 그리드 ─────────────────────────────────────────
    gx, gy, gw, gh = 680, 96, 560, 430
    round_rect(d, [gx, gy, gx + gw, gy + gh], 24, fill=SURFACE, outline=DIVIDER)
    draw_text(d, (gx + 24, gy + 18), "더 보기 — 언어 선택 (2열 · 56dp)", fk(23), TEXT, bold=True)
    langs = ["한↔번체 중국어(번체·대만)", "한↔태 태국어", "한↔베 베트남어", "한↔인 인도네시아어",
             "한↔프 프랑스어", "한↔독 독일어", "한↔스 스페인어", "한↔이 이탈리아어",
             "한↔포 포르투갈어", "한↔러 러시아어", "한↔힌 힌디어", "한↔영 영어",
             "한↔일 일본어", "한↔중 중국어(간체)"]
    cw2 = (gw - 48 - 12) // 2
    for i, label in enumerate(langs):
        col = i % 2
        row = i // 2
        bx = gx + 24 + col * (cw2 + 12)
        by = gy + 64 + row * 50
        round_rect(d, [bx, by, bx + cw2, by + 44], 12, fill=SURFACE2, outline=PRIMARY_D)
        draw_text(d, (bx + 10, by + 22), label, fk(17), TEXT, anchor="lm")

    # ── 설정 — 사용량 (추정치) ─────────────────────────────────
    sx, sy, sw, sh = 680, 556, 560, 496
    round_rect(d, [sx, sy, sx + sw, sy + sh], 24, fill=SURFACE, outline=DIVIDER)
    draw_text(d, (sx + 24, sy + 18), "통역 설정 — 안경 화면 · 소리 / 사용량", fk(23), TEXT, bold=True)

    def switch_row(yy, label, on):
        draw_text(d, (sx + 24, yy), label, fk(19), TEXT)
        bx = sx + sw - 100
        round_rect(d, [bx, yy - 4, bx + 68, yy + 30], 17, fill=PRIMARY if on else SURFACE2, outline=PRIMARY_D)
        kx = bx + 50 if on else bx + 18
        d.ellipse([kx - 13, yy + 0, kx + 13, yy + 26], fill=(4, 19, 10) if on else DIM)
        return yy + 48

    yy = sy + 66
    yy = switch_row(yy, "번역 읽어 주기 (소리로 듣기)", True)
    yy = switch_row(yy, "3초 자동 이어듣기 (기본 ON)", True)
    yy = switch_row(yy, "이어폰 전용 (블루투스 이어폰)", False)
    yy += 10
    round_rect(d, [sx + 24, yy, sx + sw - 24, yy + 166], 16, fill=SURFACE2, outline=PRIMARY_D)
    draw_text(d, (sx + 40, yy + 14), "사용량 (추정치)", fk(21), TEXT, bold=True)
    lines = [
        ("이번 달 호출 128회 · 입력 174,080 토큰 · 출력 8,960 토큰", TEXT),
        ("예상 비용 약 103원 (추정치 — 실제 청구액과 다를 수 있음)", WARN),
        ("오늘 42번 / 무료 한도 500번 (8%) · 남은 458번", TEXT),
        ("호출 횟수·토큰은 이 휴대폰에만 합계로 남습니다", DIM),
    ]
    ly = yy + 48
    for ln, colr in lines:
        draw_text(d, (sx + 40, ly), ln, fk(17), colr)
        ly += 28

    draw_text(d, (60, 1060), "테스트 163건(debug) 0 fail · versionCode 3 / versionName 1.2 · 서명 e1044484…7a8462 · 실기기·실블루투스·실Gemini API·실음성 미확인", fk(15), DIM)

    out = os.path.join(OUT_DIR, "preview_v1_2_phone.png")
    canvas.save(out)
    return out


if __name__ == "__main__":
    print(build_phone_preview())
    print(build_glasses_preview())
