#!/usr/bin/env python3
"""Balni 양방향 통역 v1.4 예상화면 2장.

1) /workspace/downloads/balni_translator_v1_4/preview_v1_4_phone.png   — 1920×1080
   (1) 폰 메인 v1.4: 상대 안내 카드(1회) · 결과 카드(한글 발음 억양 카드 · 못 알아들었어요 4종 ·
       되묻기 질문 2개) · 최근 요점 카드(저장 안 함) · 대화 기록 말풍선
   (2) 통역 설정 v1.4: 배터리 절약 + 눈 피로 방지(기본 ON) · 한글 발음 억양 표시 ·
       현지어 TTS 속도/목소리 · 듣기 범위(앞사람 1:1 / 주변 전체) · 무음 자동 일시정지(3분)
   (3) 통역 설정 v1.4: 준비 메모(상황 프리셋 5개 · 300자 · 저장) · 상대 안내 카드 토글
2) /workspace/downloads/balni_translator_v1_4/preview_v1_4_glasses.png — 1920×1080
   로키드 안경 480×640 #00FF66 HUD 1:1 픽셀 3상태 —
   A ⑬ 일본어 발음 억양 큰 카드: 음절 위 화살표(▲→↘↗) · 강약 막대(▮▬▯) · 범례 · 한 줄 요약
   B ⑬ 중국어 4성 성조 높이선(5/3/1) + 화살표 큰 카드
   C ㉒ 배터리 절약 + 눈 피로 방지: 채움 박스 없는 1px 배터리 테두리 · 여백 20px · `|| 20분 사용 · 눈 쉬기` 배지

HUD 좌표는 shared/HudLayoutEngine.kt(v1.4) 와 같은 숫자로 그린다.
"""
import os
from PIL import Image, ImageDraw, ImageFont

FONT_K = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"
FONT_M = "/usr/share/fonts/pickle-hwp/NotoSansMonoCJKkr-Regular.ttf"
OUT_DIR = "/workspace/downloads/balni_translator_v1_4"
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
        # 작은 한글·일문 고딕은 stroke 1 이면 획이 메워져 뭉개진다 — 15px 이상만 굵게
        sw = 1 if getattr(f, "size", 14) >= 15 else 0
        d.text(xy, text, font=f, fill=color, anchor=anchor, stroke_width=sw, stroke_fill=color)
    else:
        d.text(xy, text, font=f, fill=color, anchor=anchor)


def fit_text(d, text, f, max_w):
    """HudLayoutEngine.fitTextToWidth 와 같은 '…' 말줄임(미리보기용)."""
    if d.textlength(text, font=f) <= max_w:
        return text
    t = text
    while len(t) > 1 and d.textlength(t + "…", font=f) > max_w:
        t = t[:-1]
    return t.rstrip() + "…"


def round_rect(d, box, radius, fill=None, outline=None, width=1):
    d.rounded_rectangle(box, radius=radius, fill=fill, outline=outline, width=width)


# ══════════════════════════════════════════════════════════════════
# 1) 안경 HUD (480×640, 1:1)
# ══════════════════════════════════════════════════════════════════
PW, PH = 480, 640
MAIN_BOTTOM = 420
RULE_Y = 446
STRIP_TOP = 458
TOP_ROW_H = 26


def hud_base():
    im = Image.new("RGB", (PW, PH), (0, 0, 0))
    return im, ImageDraw.Draw(im)


def hud_battery(d, pct, pad=16, eco=False):
    size = 18
    right = PW - pad
    text = f"{pct}%" if pct is not None else "--%"
    shade = HUD_BRIGHT if (pct is not None and pct <= 20) else HUD_NORMAL
    baseline = 14 + size * 0.82
    draw_text(d, (right, baseline), text, fm(size), shade, anchor="rs", bold=(pct is not None and pct <= 20))
    if pct is not None:
        tw = len(text) * size * 0.62
        bw, bh = 24, 13
        bx = right - tw - 5 - bw
        by = 14 + (size * 0.82 - bh) / 2
        if eco:
            # v1.4 #22: 채움 박스 제거 — 얇은 1px 테두리만
            d.rectangle([bx, by, bx + bw, by + bh], outline=shade, width=1)
        else:
            d.rectangle([bx, by, bx + bw, by + bh], outline=shade, width=2)
            d.rectangle([bx + bw, by + bh * 0.28, bx + bw + 2.5, by + bh * 0.72], fill=shade)
            fillw = max(1, (bw - 4) * pct / 100)
            d.rectangle([bx + 2, by + 2, bx + 2 + fillw, by + bh - 2], fill=HUD_BRIGHT if pct <= 20 else HUD_NORMAL)


def hud_bottom(d, strip, status_line, hint, pad=16):
    d.line([pad, RULE_Y, PW - pad, RULE_Y], fill=HUD_DIM, width=1)
    y = STRIP_TOP + 8
    if strip:
        draw_text(d, (pad, y + 20 * 0.82), strip, fm(20), HUD_BRIGHT, anchor="ls", bold=True)
        y += 20 * 1.20 + 6
    else:
        y += 6
    size = 16
    while size > 12 and d.textlength(status_line, font=fm(size)) > PW - 2 * pad:
        size -= 1
    draw_text(d, (pad, y + size * 0.82), status_line, fm(size), HUD_NORMAL, anchor="ls")
    y += size * 1.24 + 4
    hs = 14
    draw_text(d, (pad, y + hs * 0.82), fit_text(d, hint, fm(hs), PW - 2 * pad), fm(hs), HUD_DIM, anchor="ls")


def hud_pron_guide(d, syllables, lang, pad=16, cursor_y=40, state="읽는 중 · 마이크 꺼짐 — 1탭으로 계속"):
    """PronunciationGuide 카드 — HudLayoutEngine v1.4 와 같은 계산(ann 17 · syl 30 · rowH 62.76)."""
    max_w = PW - 2 * pad
    ann_size = 17.0
    syl_size = 30.0
    hdr = 15.0
    header = {"ja": "한글 발음 · 고저/강약 억양", "zh": "한글 발음 · 4성 성조/강약 화살표"}.get(lang, "한글 발음 · 강약/억양 화살표")
    legend = {
        "ja": "▲ 강하게(높음) → 평탄 ↘ 내려감 ↗ 끝 올려 묻기",
        "zh": "1성 → 높게 평탄 · 2성 ↗ 올림 · 3성 ↘↗ 내렸다 올림 · 4성 ↘ 떨어짐 · 경성 ·",
    }.get(lang, "▲ 강하게 · ↗ 올라감 · ↘ 내려감 · → 평탄")
    draw_text(d, (pad, cursor_y + hdr * 0.82), header, fm(int(hdr)), HUD_NORMAL, anchor="ls", bold=True)
    cursor_y += hdr * 1.06 + 4
    row_top = cursor_y
    x = pad
    pts = []
    for text, arrow, strength, tone in syllables:
        if text == " ":
            x += syl_size * 0.42
            continue
        is_hangul = any('가' <= ch <= '힣' for ch in text)
        ann = ""
        if is_hangul:
            ann = f"{arrow}{tone}" if (lang == "zh" and tone in range(1, 6)) else arrow
        ann_w = d.textlength(ann, font=fm(int(ann_size))) if ann else 0
        syl_w = d.textlength(text, font=fm(int(syl_size)))
        col_w = max(syl_w, ann_w + 2) + 4
        if ann:
            draw_text(d, (x + col_w / 2, row_top + ann_size * 0.82), ann, fm(int(ann_size)), HUD_NORMAL, anchor="ms")
        syl_base = row_top + ann_size * 1.08 + syl_size * 0.82
        draw_text(d, (x, syl_base), text, fm(int(syl_size)), HUD_BRIGHT, anchor="ls", bold=True)
        bar_top = row_top + ann_size * 1.08 + syl_size * 1.08 + 2
        if lang == "ja" and strength > 0:
            shade = HUD_BRIGHT if strength == 3 else (HUD_NORMAL if strength == 2 else HUD_DIM)
            d.rectangle([x + 2, bar_top, x + 2 + max(4, col_w - 4), bar_top + 5], fill=shade)
        if lang == "zh" and tone in range(1, 6):
            cx = x + col_w / 2
            cy = bar_top + 1 + (5 - tone) / 4 * 10
            pts.append((cx, cy))
        x += col_w
    for i in range(1, len(pts)):
        d.line([pts[i - 1][0], pts[i - 1][1], pts[i][0], pts[i][1]], fill=HUD_NORMAL, width=2)
    row_top += ann_size * 1.08 + syl_size * 1.08 + 12
    legend_base = row_top + 13 * 1.10
    draw_text(d, (pad, legend_base), fit_text(d, legend, fm(13), max_w), fm(13), HUD_DIM, anchor="ls")
    row_top = legend_base + 13 * 0.24 + 8
    summary = "한 줄 요약: " + "".join(
        t + ("" if (a in ("·", "") or not any('가' <= ch <= '힣' for ch in t)) else a) for t, a, st, to in syllables
    ).replace("  ", " ")
    draw_text(d, (pad, row_top + 14 * 0.82 + 2), fit_text(d, summary, fm(14), max_w), fm(14), HUD_BRIGHT, anchor="ls", bold=True)
    row_top = row_top + 14 * 0.82 + 2 + 14 * 0.24
    draw_text(d, (pad, row_top + 6 + 16 * 0.82), fit_text(d, state, fm(16), max_w), fm(16), HUD_DIM, anchor="ls")


JA_SYL = [
    ("토", "▲", 3, 0), ("이", "→", 2, 0), ("레", "→", 2, 0), ("와", "→", 2, 0), (" ", "", 0, 0),
    ("도", "▲", 3, 0), ("코", "↘", 1, 0), ("데", "→", 2, 0), ("스", "→", 2, 0), ("카", "↗", 3, 0), ("?", "", 0, 0),
]
ZH_SYL = [
    ("저", "↘", 0, 5), ("거", "·", 0, 0), (" ", "", 0, 0), ("뚜", "→", 0, 5), ("오", "→", 0, 5), (" ", "", 0, 0),
    ("싸", "↗", 0, 3), ("오", "↗", 0, 3), (" ", "", 0, 0), ("치", "↗", 0, 3), ("엔", "↗", 0, 3), ("?", "", 0, 0),
]


def hud_state_a():
    """⑬ 일본어 발음 억양 큰 카드."""
    im, d = hud_base()
    hud_battery(d, 84)
    draw_text(d, (16, 40 + 18 * 0.82), "[KO → JA] 내 말 · 한글 발음", fm(18), HUD_NORMAL, anchor="ls", bold=True)
    hud_pron_guide(d, JA_SYL, "ja", cursor_y=40 + 18 * 1.06 + 8)
    hud_bottom(d, "", "● 연결 · 내 차례 · 마이크 꺼짐 · 잠금", "1탭: 나↔상대 전환 · 두 번 탭: 종료")
    return im


def hud_state_b():
    """⑬ 중국어 4성 성조 높이선(5/3/1)."""
    im, d = hud_base()
    hud_battery(d, 67)
    draw_text(d, (16, 40 + 18 * 0.82), "[KO → ZH] 내 말 · 한글 발음", fm(18), HUD_NORMAL, anchor="ls", bold=True)
    hud_pron_guide(d, ZH_SYL, "zh", cursor_y=40 + 18 * 1.06 + 8)
    hud_bottom(d, "", "● 연결 · 내 차례 · 마이크 꺼짐 · 잠금", "1탭: 나↔상대 전환 · 두 번 탭: 종료")
    return im


def hud_state_c():
    """㉒ 배터리 절약 + 눈 피로 방지: 여백 20px · 1px 배터리 테두리 · 20분 휴식 배지."""
    pad = 20
    im, d = hud_base()
    hud_battery(d, 58, pad=pad, eco=True)
    y = 14 + TOP_ROW_H
    draw_text(d, (pad, y + 18 * 0.82), "[EN → KO] 상대 말", fm(18), HUD_NORMAL, anchor="ls", bold=True)
    y += 18 * 1.06 + 8
    draw_text(d, (pad, y + 30 * 0.82), "예약하셨나요?", fm(30), HUD_BRIGHT, anchor="ls", bold=True)
    y += 30 * 1.25
    draw_text(d, (pad, y + 20 * 0.82 - 8), "Do you have a reservation?", fm(20), HUD_NORMAL, anchor="ls")
    m = dict(header=16.0, orig=18.0, pron=25.0, mean=16.0, gap=8.0, pad1=4.0, pad2=2.0)
    rec_h = m["orig"] * 1.06 + m["pad1"] + m["pron"] * 1.06 + m["pad2"] + m["mean"] * 1.06
    block_h = m["header"] * 1.25 + 2 * rec_h + m["gap"]
    reply_top = MAIN_BOTTOM - block_h
    # ㉒ 20분 휴식 배지 — 답장 블록 바로 위 안내 줄 (HUD 모노 폰트에서 안전한 ASCII 기호)
    draw_text(d, (pad, reply_top - 6), "|| 20분 사용 · 눈 쉬기", fm(16), HUD_BRIGHT, anchor="ls", bold=True)
    draw_text(d, (pad, reply_top + m["header"] * 0.82), "[추천 답변] 1/2 ↑ 질문 보기", fm(16), HUD_NORMAL, anchor="ls", bold=True)
    yy = reply_top + m["header"] * 1.25
    opts = [("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
            ("No, I'll wait.", "노, 아일 웨이트", "아니요, 기다릴게요")]
    for i, (t, p, mn) in enumerate(opts):
        shade = HUD_BRIGHT if i == 0 else HUD_NORMAL
        draw_text(d, (pad, yy + m["orig"] * 0.82), (f"▶ {i + 1}. " if i == 0 else f"{i + 1}. ") + t, fm(18), shade, anchor="ls", bold=(i == 0))
        yy += m["orig"] * 1.06 + m["pad1"]
        draw_text(d, (pad, yy + m["pron"] * 0.82), p, fm(25), shade, anchor="ls", bold=(i == 0))
        yy += m["pron"] * 1.06 + m["pad2"]
        draw_text(d, (pad, yy + m["mean"] * 0.82), f"→ {mn}", fm(16), HUD_NORMAL if i == 0 else HUD_DIM, anchor="ls")
        yy += m["mean"] * 1.06
        if i == 0:
            div = yy + m["gap"] / 2
            d.line([pad, div, PW - pad, div], fill=HUD_DIM, width=1)
            yy += m["gap"]
    hud_bottom(d, "", "● 연결 · 내 차례 · 폰 마이크 · 배터리 절약", "발음을 말하면 선택 · 1탭: 선택 · 길게: 직접 말하기", pad=pad)
    return im


def build_glasses_preview():
    canvas = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(canvas)
    draw_text(d, (60, 36), "Balni 양방향 통역 v1.4 — 로키드 안경 HUD (480×640 · #00FF66 단색 · 겹침 0px)", fk(30), TEXT, bold=True)
    draw_text(d, (60, 86), "⑬ 발음 강약·억양 큰 카드(음절 위 화살표 ▲↗↘→ · 일본어 강약 막대 · 중국어 4성 성조 높이선 5/3/1 · 한 줄 요약) · ㉒ 배터리 절약 + 눈 피로 방지(채움 박스 제거 · 여백 · 20분 휴식 배지)", fk(16), DIM)

    states = [
        ("A. ⑬ 일본어 — 화살표 ▲→↘↗ + 강약 막대(강·중·약) · 한 줄 요약", hud_state_a()),
        ("B. ⑬ 중국어 — 4성 성조 높이선(5/3/1) + 화살표 · 한 줄 요약", hud_state_b()),
        ("C. ㉒ 배터리 절약 + 눈 피로 방지 — 1px 테두리 · 여백 20px · 20분 배지", hud_state_c()),
    ]
    xs = [60, 720, 1380]
    for (label, im), x in zip(states, xs):
        yy = 150
        round_rect(d, [x - 1, yy - 1, x + PW + 1, yy + PH + 1], 2, outline=(40, 60, 50), width=1)
        canvas.paste(im, (x, yy))
        draw_text(d, (x, yy + PH + 14), fit_text(d, label, fk(15), PW + 10), fk(15), TEXT)
    draw_text(d, (60, 860), "HudLayoutEngine v1.4 검증: 발음 카드(일·중·영 × 장단문 × 생태모드 × 야간 × 배터리) + ㉒ 채움 박스 0·1px 테두리·여백 20px·글자 크기 유지 — HudOverlapChecker 0건.", fk(18), PRIMARY)
    draw_text(d, (60, 900), "⑬ 안내는 기존 Gemini 번역 1콜 응답(pronunciation_guide)에 함께 받아 추가 호출 0회 · ML Kit 오프라인 폴백은 기존 한글 발음 그대로.", fk(18), DIM)
    draw_text(d, (60, 950), "미확인(실기기): 480×640 실시인성 · 안경 터치 · 실블루투스 SPP · 실Gemini API · 실음성 · 배터리 % 절감폭(실측 필요) · 0DoF 고정 화면 흔들림은 하드웨어 한계.", fk(17), WARN)
    out = os.path.join(OUT_DIR, "preview_v1_4_glasses.png")
    canvas.save(out)
    return out


# ══════════════════════════════════════════════════════════════════
# 2) 폰 화면
# ══════════════════════════════════════════════════════════════════
def switch_row(d, x, y, w, label, on, size=17):
    draw_text(d, (x, y), label, fk(size), TEXT)
    bx = x + w - 64
    round_rect(d, [bx, y - 4, bx + 60, y + 26], 15, fill=PRIMARY if on else SURFACE2, outline=PRIMARY_D)
    kx = bx + 44 if on else bx + 16
    d.ellipse([kx - 11, y + 0, kx + 11, y + 22], fill=(4, 19, 10) if on else DIM)
    return y + 38


def chip(d, x, y, w, h, label, selected, size=15):
    round_rect(d, [x, y, x + w, y + h], 10, fill=PRIMARY if selected else SURFACE2, outline=None if selected else PRIMARY_D)
    f = fk(size)
    draw_text(d, (x + w / 2, y + h / 2), fit_text(d, label, f, w - 8), f, (4, 19, 10) if selected else PRIMARY, anchor="mm", bold=selected)


def build_phone_preview():
    canvas = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(canvas)
    draw_text(d, (60, 32), "Balni 양방향 통역 v1.4 — 폰 메인(상대 안내 · 발음 억양 · 복구 문장 · 되묻기 · 최근 요점) · 통역 설정 v1.4", fk(27), TEXT, bold=True)

    # ── (1) 폰 메인 ───────────────────────────────────────────
    px, py, pw, ph = 60, 88, 560, 964
    round_rect(d, [px, py, px + pw, py + ph], 36, fill=BG, outline=(40, 60, 50), width=2)
    cx = px + 22
    cw = pw - 44
    y = py + 12
    draw_text(d, (cx, y), "Balni 양방향 통역", fk(22), TEXT, bold=True)
    round_rect(d, [px + pw - 70, y - 2, px + pw - 24, y + 36], 18, fill=SURFACE2, outline=DIVIDER)
    draw_text(d, (px + pw - 47, y + 17), "설정", fk(14), PRIMARY, anchor="mm")
    y += 26
    draw_text(d, (cx, y), "● 통역 중 (녹음 중) · 내 차례 · 안경 연결됨 · 배터리 84%", fk(13), PRIMARY)
    y += 20
    chips = ["한↔영", "한↔일", "한↔중", "자동 감지"]
    gap = 6
    bw = (cw - gap * 3) // 4
    for i, c in enumerate(chips):
        chip(d, cx + i * (bw + gap), y, bw, 30, c, i == 1, 13)
    y += 36
    draw_text(d, (cx, y), "언어: 한국어 ↔ 일본어 · 마이크: 폰 · 톤: 자동", fk(11.5), DIM)
    y += 18

    # ⑳ 상대 안내 카드 (통역 시작 때 1회)
    round_rect(d, [cx, y, cx + cw, y + 80], 14, fill=SURFACE2, outline=PRIMARY_D)
    draw_text(d, (cx + 12, y + 6), fit_text(d, "この会話は翻訳アプリで通訳しています。内容はこの端末に保存されません。", fk(12), cw - 24), fk(12), TEXT, bold=True)
    draw_text(d, (cx + 12, y + 26), "통역 전에 상대에게 이 화면을 보여 주세요.", fk(11), DIM)
    hw = (cw - 30) // 2
    chip(d, cx + 12, y + 44, hw, 28, "상대에게 보여주기", True, 12)
    chip(d, cx + 18 + hw, y + 44, hw, 28, "확인 — 다시 보지 않기", False, 11)
    y += 88

    # 결과 카드 — 내 말 + ⑬ 억양 카드 + ⑭ 복구 버튼 + ⑮ 되묻기 2개
    rc_top = y
    round_rect(d, [cx - 4, rc_top, cx + cw + 4, rc_top + 430], 22, fill=SURFACE, outline=DIVIDER)
    x2 = cx + 10
    iw = cw - 20
    y += 10
    draw_text(d, (x2, y), "내 말 → 일본어 · 온라인 번역", fk(13), PRIMARY, bold=True)
    y += 18
    draw_text(d, (x2, y), "토이레와 도코데스카?", fk(19), TEXT, bold=True)
    y += 24
    draw_text(d, (x2, y), fit_text(d, "トイレはどこですか？   (내 말: 화장실이 어디에 있나요?)", fk(11.5), iw), fk(11.5), DIM)
    y += 16
    # ⑬ 발음 억양 카드 (간격을 넉넉하게)
    gh = 126
    round_rect(d, [x2, y, x2 + iw, y + gh], 12, fill=INPUT_BG, outline=PRIMARY_D)
    gx = x2 + 10
    draw_text(d, (gx, y + 5), "한글 발음 · 고저/강약 억양", fk(11), PRIMARY, bold=True)
    draw_text(d, (gx, y + 24), fit_text(d, "▲   →   →   →   ▲   ↘   →   →   ↗", fm(12), iw - 20), fm(12), HUD_NORMAL)
    draw_text(d, (gx, y + 45), fit_text(d, "토  이  레  와   도  코  데  스  카?", fm(19), iw - 20), fm(19), HUD_BRIGHT, bold=True)
    for bx, shade in zip([0, 55, 110, 165, 220, 275, 330, 385, 440], [1, 0, 0, 0, 1, 0, 0, 0, 1]):
        d.rectangle([gx + bx, y + 71, gx + bx + 24, y + 79], fill=HUD_BRIGHT if shade else HUD_DIM)
    draw_text(d, (gx, y + 87), fit_text(d, "한 줄 요약: 토▲이레→와 도▲코↘데스→카↗?", fk(11.5), iw - 20), fk(11.5), TEXT, bold=True)
    draw_text(d, (gx, y + 107), fit_text(d, "▲ 강하게(높음) → 평탄 ↘ 내려감 ↗ 끝 올려 묻기", fk(10.5), iw - 20), fk(10.5), DIM)
    y += gh + 8
    chip(d, x2, y, iw, 28, "못 알아들었어요 — 닫기", False, 12)
    y += 34
    # ⑭ 복구 문장 4종 (앞 2개 + 나머지 표시)
    rescue = [("다시 말해 주세요", "もう一度お願いします", "모오 이치도 오네가이시마스"),
              ("조금 천천히 말해 주세요", "もう少しゆっくりお願いします", "모오 스코시 윳쿠리 오네가이시마스")]
    for i, (ko, fo, pr) in enumerate(rescue):
        round_rect(d, [x2, y, x2 + iw, y + 36], 10, fill=SURFACE2, outline=PRIMARY_D)
        draw_text(d, (x2 + 8, y + 3), fit_text(d, f"{i + 1}. {ko} → {fo}", fk(12), iw - 16), fk(12), TEXT, bold=True)
        draw_text(d, (x2 + 8, y + 20), f"발음  {pr}", fk(11), PRIMARY)
        y += 40
    draw_text(d, (x2, y), "3. 여기 써 주세요  ·  4. 알겠습니다 — 같은 카드에 이어짐", fk(10.5), DIM)
    y += 18
    # ⑮ 되묻기 2개
    draw_text(d, (x2, y), "되묻기 질문 — 탭 하면 바로 보내 드려요", fk(12), PRIMARY, bold=True)
    y += 20
    for i, (txt, pr, mn) in enumerate([("あなたは？", "아나타와?", "당신은요?"), ("大丈夫ですか？", "다이조부데스카?", "괜찮으세요?")]):
        round_rect(d, [x2, y, x2 + iw, y + 36], 10, fill=SURFACE2, outline=PRIMARY_D)
        draw_text(d, (x2 + 8, y + 3), fit_text(d, f"되묻기 {i + 1}. {txt}  ({mn})", fk(12), iw - 16), fk(12), TEXT, bold=True)
        draw_text(d, (x2 + 8, y + 20), f"발음  {pr}", fk(11), PRIMARY)
        y += 40

    # ⑯ 최근 요점 카드 (+ ④ 대화 기록)
    y = rc_top + 438
    round_rect(d, [cx - 4, y, cx + cw + 4, y + 120], 20, fill=SURFACE, outline=DIVIDER)
    draw_text(d, (x2, y + 8), "최근 요점 (저장 안 함)", fk(13), PRIMARY, bold=True)
    gy = y + 30
    for ln in ["지금 상황: 호텔 체크인 중, 예약자 이름 확인",
               "상대가 원하는 것: 예약 확인증 또는 여권",
               "내가 대답할 것: 예약자 KIM을 말하고 여권을 보여 주세요"]:
        draw_text(d, (x2, gy), fit_text(d, ln, fk(11.5), iw), fk(11.5), TEXT)
        gy += 18
    chip(d, x2, y + 86, iw, 26, "지우기", False, 12)
    y += 128

    draw_text(d, (cx, y), "대화 기록 (최근 20턴 · 세션을 끝내면 지워집니다)", fk(11.5), DIM, bold=True)
    y += 20
    for who, txt, tr in [("상대", "予約はありますか？", "예약하셨나요?"), ("나", "はい、予約しました", "네, 예약했습니다")]:
        mine = who == "나"
        bx = cx + cw // 2 + 2 if mine else cx
        bw2 = cw // 2 - 4
        round_rect(d, [bx, y, bx + bw2, y + 38], 10, fill=SURFACE2, outline=PRIMARY if mine else DIVIDER)
        draw_text(d, (bx + 8, y + 3), f"{who} · 19:42", fk(10), DIM)
        draw_text(d, (bx + 8, y + 18), fit_text(d, f"{txt} / {tr}", fk(11), bw2 - 14), fk(11), TEXT, bold=mine)
        y += 42

    # ── (2) 통역 설정 v1.4 — 화면 · 소리 ───────────────────────
    gx, gy, gw, gh = 660, 88, 580, 506
    round_rect(d, [gx, gy, gx + gw, gy + gh], 24, fill=SURFACE, outline=DIVIDER)
    draw_text(d, (gx + 22, gy + 12), "통역 설정 — 안경 화면 · 소리", fk(20), TEXT, bold=True)
    yy = gy + 50
    draw_text(d, (gx + 22, yy), "안경 글자 크기 · 줄 수", fk(13), DIM, bold=True)
    yy += 22
    fw = (gw - 44 - 18) // 4
    for i, label in enumerate(["자동", "작게 24px·4줄", "보통 30px·3줄", "크게 36px·2줄"]):
        chip(d, gx + 22 + i * (fw + 6), yy, fw, 34, label, i == 0, 12)
    yy += 44
    yy = switch_row(d, gx + 22, yy, gw - 44, "배터리 절약 + 눈 피로 방지", True, 16)
    draw_text(d, (gx + 22, yy - 6), "무음 9초 뒤 최저 밝기 · 채움 박스 제거 · 20분마다 `20분 사용 · 눈 쉬기`", fk(11), DIM)
    yy += 20
    yy = switch_row(d, gx + 22, yy, gw - 44, "한글 발음 억양 표시 (강약·화살표 큰 카드)", True, 15)
    yy += 2
    draw_text(d, (gx + 22, yy), "현지어 TTS 속도", fk(13), DIM, bold=True)
    yy += 20
    sw = (gw - 44 - 12) // 3
    for i, label in enumerate(["0.75×", "1.0×", "1.25×"]):
        chip(d, gx + 22 + i * (sw + 6), yy, sw, 32, label, i == 1, 13)
    yy += 40
    draw_text(d, (gx + 22, yy), "목소리 (피치 근사)", fk(13), DIM, bold=True)
    yy += 20
    for i, label in enumerate(["기본", "여(높은 톤)", "남(낮은 톤)"]):
        chip(d, gx + 22 + i * (sw + 6), yy, sw, 32, label, i == 0, 13)
    yy += 42
    round_rect(d, [gx + 22, yy, gx + gw - 22, yy + 146], 16, fill=SURFACE2, outline=DIVIDER)
    draw_text(d, (gx + 36, yy + 8), "듣기 범위 · 무음 대기", fk(15), TEXT, bold=True)
    lw = (gw - 44 - 44 - 8) // 2
    chip(d, gx + 36, yy + 34, lw, 34, "앞사람 1:1 (기본)", True, 13)
    chip(d, gx + 44 + lw, yy + 34, lw, 34, "주변 전체 (안내방송·테이블)", False, 12)
    iw2 = (gw - 44 - 44 - 16) // 3
    for i, label in enumerate(["끄기", "1분", "3분"]):
        chip(d, gx + 36 + i * (iw2 + 8), yy + 78, iw2, 34, label, i == 2, 13)
    draw_text(d, (gx + 36, yy + 120), fit_text(d, "읽기 잠금은 어느 모드에서도 최대 30초 · 대기 중 1탭 = 재개만", fk(11), gw - 88), fk(11), DIM)

    # ── (3) 통역 설정 v1.4 — 준비 메모 · 상대 안내 ───────────
    tx, ty, tw, th = 1290, 88, 570, 420
    round_rect(d, [tx, ty, tx + tw, ty + th], 24, fill=SURFACE, outline=DIVIDER)
    draw_text(d, (tx + 22, ty + 12), "통역 설정 — 준비 메모 · 프라이버시", fk(20), TEXT, bold=True)
    yy = ty + 50
    draw_text(d, (tx + 22, yy), "준비 메모 — 상황·예약·이름 (최대 300자, 선택)", fk(13), DIM, bold=True)
    yy += 24
    pw2 = (tw - 44 - 24) // 5
    for i, label in enumerate(["호텔", "식당", "병원", "교통", "쇼핑"]):
        chip(d, tx + 22 + i * (pw2 + 6), yy, pw2, 32, label, i == 0, 12)
    yy += 40
    round_rect(d, [tx + 22, yy, tx + tw - 22, yy + 82], 12, fill=INPUT_BG, outline=DIVIDER)
    draw_text(d, (tx + 34, yy + 8), "호텔 체크인, 예약자 KIM, 2박, 조식 포함", fk(14), TEXT)
    draw_text(d, (tx + 34, yy + 32), "예약자 KIM · 여권 제시 · 조식 7시", fk(14), TEXT)
    draw_text(d, (tx + 34, yy + 58), fit_text(d, "예약명·상황·이름만 적으세요 — 민감정보는 적지 마세요.", fk(11), tw - 80), fk(11), WARN)
    yy += 90
    bw2 = tw - 44
    chip(d, tx + 22, yy, bw2 * 0.6, 36, "준비 메모 저장 (기기에 남김)", True, 13)
    chip(d, tx + 22 + bw2 * 0.6 + 10, yy, bw2 * 0.4 - 10, 36, "지우기", False, 13)
    yy += 44
    draw_text(d, (tx + 22, yy), "준비 메모 34자 · 이번 세션에만 (기기에 저장 안 됨)", fk(12), DIM)
    yy += 22
    draw_text(d, (tx + 22, yy), "통역을 끝내면 초기화 · 저장 누른 것만 이 휴대폰에 남습니다 · 추가 API 호출 0회", fk(11), DIM)
    yy += 30
    round_rect(d, [tx + 22, yy, tx + tw - 22, yy + 84], 16, fill=SURFACE2, outline=DIVIDER)
    yy2 = yy + 12
    yy2 = switch_row(d, tx + 36, yy2, tw - 72, "통역 중 상대 안내 카드 보여주기", True, 15)
    draw_text(d, (tx + 36, yy2), "시작 때 상대 언어로 1회 · 180° 회전 카드 · 기록 ON/OFF 문구 분기", fk(11), DIM)

    draw_text(d, (60, 1052), "v1.4 · versionCode 5 / versionName 1.4 · 0원(기존 Gemini 무료 1콜·로컬) · 실기기·실블루투스·실Gemini API·실음성 미확인", fk(13), DIM)

    out = os.path.join(OUT_DIR, "preview_v1_4_phone.png")
    canvas.save(out)
    return out


if __name__ == "__main__":
    print(build_phone_preview())
    print(build_glasses_preview())
