#!/usr/bin/env python3
"""Balni 양방향 통역 v1.3 예상화면 2장.

1) /workspace/downloads/balni_translator_v1_3/preview_v1_3_phone.png   — 1920×1080
   (1) 폰 메인 v1.3: 결과 카드(추천 2 + [직접 말하기] 한국어→현지어→한글 발음, ★ 저장) ·
       세션 요약 카드 · 자주 쓰는 문장 원탭 칸
   (2) ⚙️ 통역 설정: 안경 글자 크기 자동/작게 24px·4줄/보통 30px·3줄/크게 36px·2줄 ·
       3초 자동 이어듣기 기본 OFF · 세션 요약 버튼
   (3) ⚙️ 5줄 드롭다운(⭐ 자주 쓰는 문장 추가) + ⭐ 자주 쓰는 문장 패널
2) /workspace/downloads/balni_translator_v1_3/preview_v1_3_glasses.png — 1920×1080
   로키드 안경 480×640 #00FF66 HUD 1:1 픽셀 3상태 —
   A 3칸(추천 2 + [직접 말하기]) · picked=2 `✓ 완료` 강조 · 탄력 축소(0.933×) · 하단 `발음을 말하면 완료`
   B 추천 2건 · picked=1 `✓ 선택 완료` · 상단 `[추천 답변] ✓ 선택 완료`
   C 글자 크기 크게 36px 2줄 + 읽기 잠금 · 하단 `1탭: 나↔상대 전환 · 두 번 탭: 종료`

HUD 좌표는 shared/HudLayoutEngine.kt(v1.3) 와 같은 숫자로 그린다.
"""
import os
from PIL import Image, ImageDraw, ImageFont

FONT_K = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"
FONT_M = "/usr/share/fonts/pickle-hwp/NotoSansMonoCJKkr-Regular.ttf"
OUT_DIR = "/workspace/downloads/balni_translator_v1_3"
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


def hud_bottom(d, strip, status_line, hint):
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


def reply_metrics(reply_count, has_custom):
    """HudLayoutEngine.replyMetrics(v1.3) 와 같은 계산."""
    base = dict(header=16.0, label=14.0, orig=18.0, pron=25.0, mean=16.0, gap=8.0, pad1=4.0, pad2=2.0)
    items = reply_count
    if items == 0 or (not has_custom and items <= 2):
        return dict(base, scale=1.0)
    rec = items - 1 if has_custom else items
    rec_h = base["orig"] * 1.06 + base["pad1"] + base["pron"] * 1.06 + base["pad2"] + base["mean"] * 1.06
    custom_h = base["label"] * 1.06 + 3 + rec_h
    full = base["header"] * 1.25 + rec * rec_h + (custom_h if has_custom else 0) + (items - 1) * base["gap"]
    budget = 242.0
    if full <= budget:
        return dict(base, scale=1.0)
    k = max(12.0 / base["label"], min(1.0, budget / full))
    r = lambda v: round(v * k * 10) / 10
    return dict(header=max(12, r(base["header"])), label=max(12, r(base["label"])), orig=max(12, r(base["orig"])),
                pron=max(12, r(base["pron"])), mean=max(12, r(base["mean"])), gap=max(4, r(base["gap"])),
                pad1=max(2, r(base["pad1"])), pad2=max(1, r(base["pad2"])), scale=k)


def reply_block_height(reply_count, has_custom):
    m = reply_metrics(reply_count, has_custom)
    rec = reply_count - 1 if has_custom else reply_count
    rec_h = m["orig"] * 1.06 + m["pad1"] + m["pron"] * 1.06 + m["pad2"] + m["mean"] * 1.06
    custom_h = m["label"] * 1.06 + 3 * m["scale"] + rec_h
    return m["header"] * 1.25 + rec * rec_h + (custom_h if has_custom else 0) + (reply_count - 1) * m["gap"]


def hud_reply_block(d, options, selected, picked):
    has_custom = any(o[3] == "custom" for o in options)
    m = reply_metrics(len(options), has_custom)
    reply_top = MAIN_BOTTOM - reply_block_height(len(options), has_custom)
    header = "[추천 답변] ✓ 선택 완료" if picked >= 0 else f"[추천 답변] {selected + 1}/{len(options)} ↑ 질문 보기"
    draw_text(d, (PAD, reply_top + m["header"] * 0.82), header, fm(round(m["header"])), HUD_NORMAL, anchor="ls", bold=True)
    y = reply_top + m["header"] * 1.25
    for i, (text, pron, meaning, kind) in enumerate(options):
        is_custom = kind == "custom"
        sel = (i == selected) and picked < 0
        is_picked = i == picked
        shade = HUD_BRIGHT if (sel or is_picked) else HUD_NORMAL
        if is_custom:
            label = "[직접 말하기] ✓ 완료" if is_picked else "[직접 말하기]"
            draw_text(d, (PAD, y + m["label"] * 0.82), label, fm(round(m["label"])), HUD_BRIGHT if is_picked else HUD_NORMAL, anchor="ls", bold=True)
            y += m["label"] * 1.06 + 3 * m["scale"]
        if is_picked and is_custom:
            prefix = f"✓ 완료 · {i + 1}. "
        elif is_picked:
            prefix = f"✓ 선택 완료 · {i + 1}. "
        elif sel:
            prefix = f"▶ {i + 1}. "
        else:
            prefix = f"{i + 1}. "
        if is_custom:
            draw_text(d, (PAD, y + m["orig"] * 0.82), prefix + meaning, fm(round(m["orig"])), shade, anchor="ls", bold=(sel or is_picked))
            y += m["orig"] * 1.06 + m["pad1"]
            draw_text(d, (PAD, y + m["pron"] * 0.82), text, fm(round(m["pron"])), shade, anchor="ls", bold=(sel or is_picked))
            y += m["pron"] * 1.06 + m["pad2"]
            draw_text(d, (PAD, y + m["mean"] * 0.82), pron, fm(round(m["mean"])), HUD_NORMAL if (sel or is_picked) else HUD_DIM, anchor="ls")
            y += m["mean"] * 1.06
        else:
            draw_text(d, (PAD, y + m["orig"] * 0.82), prefix + text, fm(round(m["orig"])), shade, anchor="ls", bold=(sel or is_picked))
            y += m["orig"] * 1.06 + m["pad1"]
            draw_text(d, (PAD, y + m["pron"] * 0.82), pron, fm(round(m["pron"])), shade, anchor="ls", bold=(sel or is_picked))
            y += m["pron"] * 1.06 + m["pad2"]
            draw_text(d, (PAD, y + m["mean"] * 0.82), f"→ {meaning}", fm(round(m["mean"])), HUD_NORMAL if (sel or is_picked) else HUD_DIM, anchor="ls")
            y += m["mean"] * 1.06
        if i < len(options) - 1:
            next_custom = options[i + 1][3] == "custom"
            if not next_custom:
                div = y + m["gap"] / 2
                d.line([PAD, div, PW - PAD, div], fill=HUD_DIM, width=1)
            y += m["gap"]
    return reply_top


OPTS2 = [
    ("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다", "reply"),
    ("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요", "reply"),
]
OPTS3 = OPTS2 + [
    ("Could I get a table by the window?", "쿠드 아이 겟 어 테이블 바이 더 윈도우", "창가 자리로 주실 수 있나요?", "custom"),
]


def hud_state_a():
    """3칸(추천 2 + [직접 말하기]) · picked=2 `✓ 완료` · 탄력 축소 0.933× · 하단 `발음을 말하면 완료`"""
    im, d = hud_base()
    hud_battery(d, 78)
    y = 14 + TOP_ROW_H
    draw_text(d, (PAD, y + 18 * 0.82), "[EN → KO] 상대 말", fm(18), HUD_NORMAL, anchor="ls", bold=True)
    y += 18 * 1.06 + 8
    draw_text(d, (PAD, y + 30 * 0.82), "예약하셨나요?", fm(30), HUD_BRIGHT, anchor="ls", bold=True)
    y += 30 * 1.25
    draw_text(d, (PAD, y + 20 * 0.82 - 8), "Do you have a reservation?", fm(20), HUD_NORMAL, anchor="ls")
    hud_reply_block(d, OPTS3, selected=2, picked=2)
    hud_bottom(d, "19:00 · 2명", "● 연결 · 내 차례 · 폰 마이크 · 3초 이어듣기 대기", "✓ 선택 완료")
    return im


def hud_state_b():
    """추천 2건 · picked=1 `✓ 선택 완료` · 상단 [추천 답변] ✓ 선택 완료"""
    im, d = hud_base()
    hud_battery(d, 62)
    y = 14 + TOP_ROW_H
    draw_text(d, (PAD, y + 18 * 0.82), "[EN → KO] 상대 말", fm(18), HUD_NORMAL, anchor="ls", bold=True)
    y += 18 * 1.06 + 8
    draw_text(d, (PAD, y + 30 * 0.82), "예약하셨나요?", fm(30), HUD_BRIGHT, anchor="ls", bold=True)
    y += 30 * 1.25
    draw_text(d, (PAD, y + 20 * 0.82 - 8), "Do you have a reservation?", fm(20), HUD_NORMAL, anchor="ls")
    hud_reply_block(d, OPTS2, selected=1, picked=1)
    hud_bottom(d, "", "● 연결 · 내 차례 · 폰 마이크", "✓ 선택 완료")
    return im


def hud_state_c():
    """글자 크기 크게 36px 2줄 + 읽기 잠금 · 하단 1탭 나↔상대 전환"""
    im, d = hud_base()
    hud_battery(d, 45)
    y = 40
    draw_text(d, (PAD, y + 18 * 0.82), "[KO → EN] 내 말 · 한글 발음", fm(18), HUD_NORMAL, anchor="ls", bold=True)
    y += 18 * 1.06 + 8
    for line in ["웨어 이즈 더", "게이트 트웰브?"]:
        draw_text(d, (PAD, y + 36 * 0.82), line, fm(36), HUD_BRIGHT, anchor="ls", bold=True)
        y += 36 * 1.25
    draw_text(d, (PAD, y + 20 * 0.82 - 8), "Where is Gate 12?", fm(20), HUD_NORMAL, anchor="ls")
    y += 20 * 1.16 + 8
    draw_text(d, (PAD, y + 16 * 0.82), "읽는 중 · 마이크 꺼짐 — 1탭으로 계속", fm(16), HUD_DIM, anchor="ls")
    hud_bottom(d, "Gate 12", "● 연결 · 내 차례 · 마이크 꺼짐 · 잠금", "1탭: 나↔상대 전환 · 두 번 탭: 종료")
    return im


def build_glasses_preview():
    canvas = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(canvas)
    draw_text(d, (60, 40), "Balni 양방향 통역 v1.3 — 로키드 안경 HUD (480×640 · #00FF66 단색 · 겹침 0px)", fk(30), TEXT, bold=True)
    draw_text(d, (60, 90), "③ 탄력 레이아웃(3칸 0.933× 축소) · ⑤ [직접 말하기] 한국어→현지어→한글 발음 · ✓ 완료 강조 · ⑧ 글자 크기 크게 36px·2줄 · ④ 1탭 나↔상대 전환", fk(18), DIM)

    states = [
        ("A. 3칸(추천 2 + [직접 말하기]) · picked=2 ✓ 완료 · 탄력 축소", hud_state_a()),
        ("B. 추천 2건 · picked=1 ✓ 선택 완료 · 상단 ✓ 선택 완료", hud_state_b()),
        ("C. 글자 크기 크게 36px 2줄 + 읽기 잠금 · 1탭: 나↔상대 전환", hud_state_c()),
    ]
    xs = [60, 720, 1380]
    for (label, im), x in zip(states, xs):
        yy = 150
        round_rect(d, [x - 1, yy - 1, x + PW + 1, yy + PH + 1], 2, outline=(40, 60, 50), width=1)
        canvas.paste(im, (x, yy))
        draw_text(d, (x, yy + PH + 14), label, fk(16), TEXT)
    draw_text(d, (60, 860), "HudLayoutEngine v1.3 검증: 답장 1·2·3건 × [직접 말하기] × 선택/picked × 한/영/일/중 장문 × 글자 크기 4단계 × 배터리 × 야간 200+ 조합 HudOverlapChecker 0건.", fk(18), PRIMARY)
    draw_text(d, (60, 900), "하단 힌트:  ✓ 선택 완료  /  발음을 말하면 완료 · 1탭: 선택 · 길게: 직접 말하기  /  1탭: 나↔상대 전환 · 두 번 탭: 종료", fk(18), DIM)
    draw_text(d, (60, 950), "미확인(실기기): 480×640 실시인성 · 안경 터치(1탭 전환/길게 직접 말하기) · 음성 발음 매칭 실인식률 · 실블루투스 SPP · 실Gemini API · 실음성.", fk(17), WARN)
    out = os.path.join(OUT_DIR, "preview_v1_3_glasses.png")
    canvas.save(out)
    return out


# ══════════════════════════════════════════════════════════════════
# 2) 폰 화면 — 메인(직접 말하기 카드·요약 카드·자주 쓰는 문장) · 설정(글자 크기 3단계) · ⭐ 패널 + ⚙️ 5줄
# ══════════════════════════════════════════════════════════════════
def switch_row(d, x, y, w, label, on):
    draw_text(d, (x, y), label, fk(18), TEXT)
    bx = x + w - 76
    round_rect(d, [bx, y - 4, bx + 68, y + 30], 17, fill=PRIMARY if on else SURFACE2, outline=PRIMARY_D)
    kx = bx + 50 if on else bx + 18
    d.ellipse([kx - 13, y + 0, kx + 13, y + 26], fill=(4, 19, 10) if on else DIM)
    return y + 46


def build_phone_preview():
    canvas = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(canvas)
    draw_text(d, (60, 34), "Balni 양방향 통역 v1.3 — 폰 메인 · 통역 설정(글자 크기 3단계) · 자주 쓰는 문장 · 설정 5줄 메뉴", fk(30), TEXT, bold=True)

    # ── (1) 폰 메인 ───────────────────────────────────────────
    px, py, pw, ph = 60, 96, 560, 956
    round_rect(d, [px, py, px + pw, py + ph], 36, fill=BG, outline=(40, 60, 50), width=2)
    cx = px + 24
    cw = pw - 48
    y = py + 20
    draw_text(d, (cx, y), "Balni 양방향 통역", fk(26), TEXT, bold=True)
    round_rect(d, [px + pw - 76, y - 4, px + pw - 26, y + 44], 22, fill=SURFACE2, outline=DIVIDER)
    draw_text(d, (px + pw - 51, y + 20), "설정", fk(17), PRIMARY, anchor="mm")
    y += 48
    draw_text(d, (cx, y), "● 통역 중 (녹음 중) · 내 차례 · 안경 연결됨 · 배터리 78%", fk(17), PRIMARY)
    y += 28
    chips = ["한↔영", "한↔일", "한↔중", "더 보기"]
    gap = 8
    bw = (cw - gap * 3) // 4
    for i, c in enumerate(chips):
        bx = cx + i * (bw + gap)
        sel = i == 0
        round_rect(d, [bx, y, bx + bw, y + 44], 14, fill=PRIMARY if sel else SURFACE, outline=None if sel else DIVIDER)
        draw_text(d, (bx + bw // 2, y + 22), c, fk(18), (4, 19, 10) if sel else TEXT, anchor="mm", bold=True)
    y += 52
    round_rect(d, [cx, y, cx + cw, y + 48], 14, fill=(220, 70, 70))
    draw_text(d, (cx + cw // 2, y + 24), "■ 통역 종료", fk(20), (255, 255, 255), anchor="mm", bold=True)
    y += 56
    hw = (cw - 10) // 2
    for i, (label, act) in enumerate([("● 우리말 말하기 (듣는 중)", True), ("외국어 듣기", False)]):
        bx = cx + i * (hw + 10)
        round_rect(d, [bx, y, bx + hw, y + 52], 16, fill=PRIMARY if act else SURFACE, outline=None if act else DIVIDER)
        draw_text(d, (bx + hw // 2, y + 26), label, fk(17), (4, 19, 10) if act else TEXT, anchor="mm", bold=True)
    y += 60

    # 결과 카드 — 추천 2 + [직접 말하기] 3단 + ★ 저장
    card_top = y
    round_rect(d, [cx - 6, y, cx + cw + 6, y + 402], 22, fill=SURFACE, outline=DIVIDER)
    x2 = cx + 12
    y += 10
    draw_text(d, (x2, y), "내 말 → 영어 · 온라인 번역 · 직접 말하기", fk(16), PRIMARY, bold=True)
    y += 24
    draw_text(d, (x2, y), "쿠드 아이 겟 어 테이블 바이 더 윈도우", fk(20), TEXT, bold=True)
    y += 28
    draw_text(d, (x2, y), "Could I get a table by the window?", fk(15), DIM)
    y += 20
    draw_text(d, (x2, y), "(내 말: 창가 자리로 주실 수 있나요?)", fk(15), DIM)
    y += 24
    draw_text(d, (x2, y), "직접 말한 답변 — 한글 발음을 읽거나 이 줄을 탭해 완료", fk(15), PRIMARY, bold=True)
    y += 22
    for i, (orig, pron, meaning) in enumerate([
        ("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
        ("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요"),
    ]):
        round_rect(d, [x2, y, x2 + cw - 24, y + 60], 12, fill=SURFACE2, outline=PRIMARY_D)
        draw_text(d, (x2 + 12, y + 4), f"{i + 1}. {orig}", fk(15), TEXT, bold=True)
        draw_text(d, (x2 + 12, y + 23), f"발음  {pron}", fk(14), PRIMARY)
        draw_text(d, (x2 + 12, y + 41), f"({meaning})", fk(14), DIM)
        y += 64
    round_rect(d, [x2, y, x2 + cw - 24, y + 46], 12, fill=SURFACE2, outline=PRIMARY)
    draw_text(d, (x2 + 12, y + 6), "자주 쓰는 문장에 저장 (별)", fk(15), PRIMARY, bold=True)
    draw_text(d, (x2 + 12, y + 25), "★ 버튼 · 로컬 저장 · 0원 · 결과 카드에서 원탭", fk(13), DIM)
    y = card_top + 408

    # 세션 요약 카드
    round_rect(d, [cx - 6, y, cx + cw + 6, y + 130], 22, fill=SURFACE, outline=DIVIDER)
    draw_text(d, (x2, y + 10), "세션 요약", fk(17), PRIMARY, bold=True)
    sy = y + 36
    for ln, c in [("핵심  · 7시 예약 확정 · 창가 자리 가능", TEXT),
                  ("정한 것  · 2명, 창가 테이블", TEXT),
                  ("할 일  · 여권 챙기기", TEXT),
                  ("숫자·약속  · 19:00 · Gate 12", WARN)]:
        draw_text(d, (x2, sy), ln, fk(14), c)
        sy += 21
    y += 136

    # 자주 쓰는 문장 원탭 칸
    draw_text(d, (cx, y), "자주 쓰는 문장 — 탭 한 번으로 꺼내 쓰기", fk(15), DIM, bold=True)
    y += 22
    for i, label in enumerate(["화장실이 어디예요?", "덜 맵게 해 주세요", "계산서 주세요"]):
        bx = cx + i * ((cw - 12) // 3 + 6)
        bw2 = (cw - 12) // 3
        round_rect(d, [bx, y, bx + bw2, y + 44], 12, fill=SURFACE2, outline=PRIMARY_D)
        draw_text(d, (bx + bw2 // 2, y + 22), (label[:6] + "…"), fk(13), PRIMARY, anchor="mm", bold=True)
    y += 52
    draw_text(d, (cx, y), "오늘 42번 사용 (500번까지)", fk(17), TEXT, bold=True)

    # ── (2) ⚙️ 통역 설정 ────────────────────────────────────
    gx, gy, gw, gh = 660, 96, 580, 470
    round_rect(d, [gx, gy, gx + gw, gy + gh], 24, fill=SURFACE, outline=DIVIDER)
    draw_text(d, (gx + 24, gy + 16), "통역 설정 — 안경 화면 · 소리", fk(22), TEXT, bold=True)
    yy = gy + 60
    draw_text(d, (gx + 24, yy), "안경 글자 크기 · 줄 수 (수동 선택이 우선 · 자동은 탄력)", fk(16), DIM, bold=True)
    yy += 30
    font_chips = ["자동", "작게 24px·4줄", "보통 30px·3줄", "크게 36px·2줄"]
    bw3 = (gw - 48 - 12) // 2
    for i, label in enumerate(font_chips):
        bx = gx + 24 + (i % 2) * (bw3 + 12)
        by = yy + (i // 2) * 52
        sel = i == 3
        round_rect(d, [bx, by, bx + bw3, by + 44], 12, fill=PRIMARY if sel else SURFACE2, outline=None if sel else PRIMARY_D)
        draw_text(d, (bx + bw3 // 2, by + 22), label, fk(17), (4, 19, 10) if sel else TEXT, anchor="mm", bold=True)
    yy += 116
    yy = switch_row(d, gx + 24, yy, gw - 48, "번역 읽어 주기 (소리로 듣기)", False)
    yy = switch_row(d, gx + 24, yy, gw - 48, "3초 자동 이어듣기 · 자동 턴 전환 (기본 OFF)", False)
    yy = switch_row(d, gx + 24, yy, gw - 48, "이어폰 전용 (블루투스 이어폰)", False)
    yy += 8
    round_rect(d, [gx + 24, yy, gx + gw - 24, yy + 116], 16, fill=SURFACE2, outline=PRIMARY_D)
    draw_text(d, (gx + 40, yy + 12), "프라이버시 · 세션 기록", fk(18), TEXT, bold=True)
    round_rect(d, [gx + 40, yy + 44, gx + gw - 40, yy + 84], 12, fill=PRIMARY)
    draw_text(d, (gx + gw // 2, yy + 64), "세션 대화 요약 만들기", fk(17), (4, 19, 10), anchor="mm", bold=True)
    draw_text(d, (gx + 40, yy + 92), "옵트인 기록 ON일 때만 · Gemini 텍스트 1콜 · 핵심 3줄/정한 것/할 일/숫자·약속", fk(14), DIM)

    # ── (3) ⚙️ 5줄 메뉴 + ⭐ 자주 쓰는 문장 패널 ───────────────
    sx, sy, sw, sh = 1300, 96, 560, 300
    round_rect(d, [sx, sy, sx + sw, sy + sh], 24, fill=(250, 250, 250), outline=(220, 220, 220))
    draw_text(d, (sx + 24, sy + 14), "설정 드롭다운 (5줄)", fk(20), (30, 30, 30), bold=True)
    rows = ["통역 설정", "자주 쓰는 문장", "API 입력", "펌업 (업데이트)", "후원하기"]
    for i, label in enumerate(rows):
        ry = sy + 54 + i * 46
        if i == 1:
            round_rect(d, [sx + 16, ry, sx + sw - 16, ry + 40], 10, fill=(225, 250, 235), outline=PRIMARY)
        draw_text(d, (sx + 34, ry + 20), label, fk(19), (20, 20, 20) if i != 1 else (0, 110, 60), anchor="lm", bold=(i == 1))

    qx, qy, qw, qh = 1300, 420, 560, 632
    round_rect(d, [qx, qy, qx + qw, qy + qh], 24, fill=SURFACE, outline=DIVIDER)
    draw_text(d, (qx + 24, qy + 16), "자주 쓰는 문장", fk(22), TEXT, bold=True)
    draw_text(d, (qx + 24, qy + 50), "결과 카드의 저장 버튼으로 모은 문장 · 이 휴대폰에만 저장 · 0원", fk(15), DIM)
    round_rect(d, [qx + 24, qy + 80, qx + qw - 24, qy + 124], 12, fill=INPUT_BG, outline=DIVIDER)
    draw_text(d, (qx + 38, qy + 102), "검색 — 한국어 · 외국어 · 발음", fk(16), DIM, anchor="lm")
    draw_text(d, (qx + 24, qy + 138), "전체 12건 · 지금 언어(영어) 문장 9건", fk(15), DIM)
    fy = qy + 168
    fav_items = [
        ("화장실이 어디예요?", "Where is the restroom?", "웨어 이즈 더 레스트룸", "한↔영 · 영어 · 4번 사용"),
        ("덜 맵게 해 주세요", "Less spicy, please.", "레스 스파이시 플리즈", "한↔영 · 영어 · 2번 사용"),
        ("창가 자리로 주실 수 있나요?", "Could I get a table by the window?", "쿠드 아이 겟 어 테이블 바이 더 윈도우", "한↔영 · 영어"),
    ]
    for ko, fo, pr, meta in fav_items:
        round_rect(d, [qx + 24, fy, qx + qw - 24, fy + 120], 14, fill=SURFACE2, outline=DIVIDER)
        draw_text(d, (qx + 38, fy + 10), ko, fk(17), TEXT, bold=True)
        draw_text(d, (qx + 38, fy + 34), f"→ {fo}", fk(15), DIM)
        draw_text(d, (qx + 38, fy + 56), f"발음  {pr}", fk(14), PRIMARY)
        draw_text(d, (qx + 38, fy + 78), meta, fk(13), DIM)
        bw4 = (qw - 60)
        for j, (lab, fill) in enumerate([("이 문장 보내기", PRIMARY), ("▲", SURFACE), ("▼", SURFACE), ("삭제", (140, 40, 40))]):
            bx = qx + 38 + [0, bw4 * 0.52, bw4 * 0.66, bw4 * 0.80][j]
            bwj = [bw4 * 0.48, bw4 * 0.12, bw4 * 0.12, bw4 * 0.17][j]
            round_rect(d, [bx, fy + 96, bx + bwj, fy + 122], 8, fill=fill if fill != SURFACE else SURFACE, outline=None if fill != SURFACE else DIVIDER)
            draw_text(d, (bx + bwj / 2, fy + 109), lab, fk(13), (4, 19, 10) if fill != SURFACE else TEXT, anchor="mm", bold=True)
        fy += 130

    draw_text(d, (60, 1060), "테스트 193건(debug) / 386건(debug+release) 0 fail · versionCode 4 / versionName 1.3 · 서명 e1044484…7a8462 · 실기기·실블루투스·실Gemini API·실음성 미확인", fk(15), DIM)

    out = os.path.join(OUT_DIR, "preview_v1_3_phone.png")
    canvas.save(out)
    return out


if __name__ == "__main__":
    print(build_phone_preview())
    print(build_glasses_preview())
