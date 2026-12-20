#!/usr/bin/env python3
"""Balni 양방향 통역 v1.0 예상화면 2장.

1) preview_v1_0_phone.png   — 1920×1080: 폰 메인(심플) + ⚙️ 설정 드롭다운/설정·API 화면
2) preview_v1_0_glasses.png — 1920×1080: 안경 480×640 #00FF66 HUD 3상태(실제 480×640 픽셀 그대로)

안경 HUD 좌표는 shared/HudLayoutEngine 과 같은 규칙(패딩 16, 30px/24px, 줄 높이 1.25,
상단 영역 420px, 하단 스트립 446px 구분선·458px 시작)으로 그린다.
"""
import os
from PIL import Image, ImageDraw, ImageFont

FONT_K = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"
FONT_M = "/usr/share/fonts/pickle-hwp/NotoSansMonoCJKkr-Regular.ttf"
OUT_DIR = "/workspace/downloads/balni_translator_v1_0"
os.makedirs(OUT_DIR, exist_ok=True)


def fk(size):
    return ImageFont.truetype(FONT_K, size)


def fm(size):
    return ImageFont.truetype(FONT_M, size)


BG = (7, 12, 9)
SURFACE = (15, 24, 19)
SURFACE2 = (22, 35, 27)
PRIMARY = (0, 230, 118)
PRIMARY_D = (0, 137, 74)
TEXT = (232, 245, 238)
DIM = (138, 163, 152)
DIVIDER = (31, 51, 40)
INPUT_BG = (11, 19, 14)
WARN = (255, 213, 79)
STOP = (255, 82, 82)
HUD_BRIGHT = (0, 255, 102)
HUD_NORMAL = (0, 204, 82)
HUD_DIM = (0, 122, 51)


EMOJI_FONT_PATH = "/usr/share/fonts/truetype/noto/NotoColorEmoji.ttf"


def _is_emoji_cp(cp):
    return (0x1F000 <= cp <= 0x1FAFF) or (0x2600 <= cp <= 0x27BF) or (0x2B00 <= cp <= 0x2BFF) or cp in (0x2139, 0x26A0)


def split_rich(text):
    """이모지 클러스터와 일반 텍스트로 나눈다 (ZWJ·변형 선택자 포함)"""
    out = []
    i = 0
    n = len(text)
    while i < n:
        cp = ord(text[i])
        if _is_emoji_cp(cp) or (cp == 0xFE0F and out):
            j = i + 1
            if j < n and ord(text[j]) == 0xFE0F:
                j += 1
            while j < n and ord(text[j]) == 0x200D and j + 1 < n:
                j += 2
                if j < n and ord(text[j]) in (0xFE0F,) or (j < n and 0x1F3FB <= ord(text[j]) <= 0x1F3FF):
                    j += 1
            out.append((text[i:j], True))
            i = j
        else:
            j = i
            while j < n and not _is_emoji_cp(ord(text[j])) and ord(text[j]) != 0xFE0F:
                j += 1
            out.append((text[i:j], False))
            i = j
    return out


_emoji_cache = {}


def emoji_img(ch, px):
    if "\uFE0F" not in ch and len(ch) == 1:
        ch = ch + "\uFE0F"
    key = (ch, px)
    if key in _emoji_cache:
        return _emoji_cache[key]
    try:
        f = ImageFont.truetype(EMOJI_FONT_PATH, 109)
        tmp = Image.new("RGBA", (220, 220), (0, 0, 0, 0))
        ImageDraw.Draw(tmp).text((0, 0), ch, font=f, embedded_color=True)
        bbox = tmp.getbbox()
        if not bbox:
            im = Image.new("RGBA", (px, px), (0, 0, 0, 0))
        else:
            crop = tmp.crop(bbox)
            w, h = crop.size
            scale = px / max(w, h)
            im = crop.resize((max(1, int(w * scale)), max(1, int(h * scale))), Image.LANCZOS)
    except Exception:
        im = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    _emoji_cache[key] = im
    return im


class RichDraw(ImageDraw.ImageDraw):
    """PIL ImageDraw + 컬러 이모지 폴백 (NotoColorEmoji)"""

    def textlength(self, text, font=None, *a, **k):
        w = 0.0
        for run, is_emoji in split_rich(text or ""):
            if is_emoji:
                size = font.size if font else 20
                w += size * 1.16 * max(1, run.count("\u200d") + 1 if "\u200d" in run else 1) if "\u200d" in run else size * 1.08
            else:
                w += super().textlength(run, font=font)
        return w

    def text(self, xy, text, fill=None, font=None, anchor=None, *a, **k):
        if not text:
            return
        if anchor is None and not any(e for _, e in split_rich(text)):
            return super().text(xy, text, fill=fill, font=font, anchor=anchor, *a, **k)
        x, y = xy
        size = int(font.size if font else 20)
        for run, is_emoji in split_rich(text):
            if is_emoji:
                em = emoji_img(run, int(size * 1.05))
                self._image.paste(em, (int(x), int(y + (size - em.size[1]) * 0.55)), em)
                x += em.size[0] + max(1, int(size * 0.06))
            else:
                super().text((x, y), run, fill=fill, font=font, anchor=anchor, *a, **k)
                x += super().textlength(run, font=font)


W, H = 1920, 1080


def wrap(d, text, font, maxw):
    lines, cur = [], ""
    for ch in text:
        if ch == "\n":
            lines.append(cur)
            cur = ""
            continue
        trial = cur + ch
        if d.textlength(trial, font=font) > maxw and cur:
            lines.append(cur)
            cur = ch
        else:
            cur = trial
    if cur:
        lines.append(cur)
    return lines


def rrect(d, box, r, fill=None, outline=None, width=1):
    d.rounded_rectangle(box, r, fill=fill, outline=outline, width=width)


# ═══════════════════════════════════════════════════════════════════════════
# 1) PHONE
# ═══════════════════════════════════════════════════════════════════════════
img = Image.new("RGB", (W, H), BG)
d = RichDraw(img)
d.text((60, 26), "Balni 양방향 통역 v1.0 (versionCode 1) — 예상화면 ① 폰: 심플 메인 · ⚙️ 설정 드롭다운 · API 키 보안",
       font=fk(30), fill=TEXT)
d.text((60, 72), "폰+로키드 안경 2-APK · 턴 기반(1탭 나 말하기 / 길게 상대 말하기) · 읽는 동안 마이크 잠금 · TTS 기본 OFF · Gemini 3.5 Flash-Lite + ML Kit 폴백",
       font=fk(18), fill=DIM)


def phone_frame(dx, dy, pw=880, ph=920):
    rrect(d, (dx, dy, dx + pw, dy + ph), 36, fill=(10, 16, 12), outline=(56, 76, 64), width=4)
    rrect(d, (dx + 8, dy + 8, dx + pw - 8, dy + ph - 8), 30, fill=BG)
    return dx + 24, dy + 22, pw - 48


# ── 폰 ① 메인 ────────────────────────────────────────────────────────────
px, py, pw = phone_frame(60, 120)
d.text((px, py), "Balni 양방향 통역", font=fk(28), fill=TEXT)
rrect(d, (px + pw - 54, py - 4, px + pw, py + 50), 12, fill=SURFACE, outline=DIVIDER, width=2)
d.text((px + pw - 34, py + 2), "⚙", font=fk(30), fill=PRIMARY)
d.text((px, py + 44), "● 통역 중 · 상대 차례 · 안경 연결됨", font=fk(17), fill=PRIMARY)

cy = py + 84
d.text((px, cy), "언어 쌍", font=fk(16), fill=DIM)
cy += 24
cw = (pw - 16) // 3
for i, (lab, sel) in enumerate([("한↔영", True), ("한↔일", False), ("한↔중", False)]):
    bx = px + i * (cw + 8)
    rrect(d, (bx, cy, bx + cw, cy + 46), 12, fill=PRIMARY if sel else SURFACE, outline=None if sel else DIVIDER, width=2)
    d.text((bx + cw / 2 - d.textlength(lab, font=fk(20)) / 2, cy + 9), lab, font=fk(20), fill=(4, 19, 10) if sel else TEXT)
cy += 62
d.text((px, cy), "언어: 한국어 ↔ 영어 · 마이크: 폰 마이크", font=fk(15), fill=DIM)

cy += 30
rrect(d, (px, cy, px + pw, cy + 62), 14, fill=STOP)
d.text((px + pw / 2 - 64, cy + 13), "■ 통역 종료", font=fk(24), fill=(255, 255, 255))

cy += 78
half = (pw - 10) // 2
rrect(d, (px, cy, px + half, cy + 66), 16, fill=SURFACE, outline=DIVIDER, width=2)
d.text((px + 18, cy + 18), "🎤 나 말하기", font=fk(21), fill=TEXT)
rrect(d, (px + half + 10, cy, px + pw, cy + 66), 16, fill=HUD_NORMAL, outline=None)
d.text((px + half + 28, cy + 18), "● 상대 말하기 (듣는 중)", font=fk(20), fill=(4, 19, 10))
cy += 74
d.text((px, cy), "1탭 = 나 말하기 · 길게 누르기 = 상대 말하기 · 지금: 상대 차례", font=fk(14), fill=DIM)

# 결과 카드
cy += 26
card_top = cy
rrect(d, (px, cy, px + pw, cy + 372), 18, fill=SURFACE, outline=DIVIDER, width=2)
cy += 16
d.text((px + 18, cy), "[EN → KO] 상대 말 · Gemini 3.5 Flash-Lite", font=fk(15), fill=PRIMARY)
cy += 28
d.text((px + 18, cy), "게이트 12번은 어디에 있나요?", font=fk(34), fill=TEXT)
cy += 54
d.text((px + 18, cy), "Where is Gate 12?", font=fk(20), fill=DIM)
cy += 34
d.text((px + 18, cy), "핵심: Gate 12 · 14:30", font=fk(22), fill=HUD_BRIGHT)
cy += 38
d.text((px + 18, cy), "ℹ 안경에 표시했습니다 · 내 차례입니다", font=fk(15), fill=WARN)
cy += 36
rrect(d, (px + 18, cy, px + pw - 100, cy + 44), 10, fill=INPUT_BG, outline=DIVIDER, width=2)
d.text((px + 30, cy + 10), "직접 입력 (텍스트 통역)", font=fk(17), fill=DIM)
rrect(d, (px + pw - 92, cy, px + pw - 16, cy + 44), 10, fill=PRIMARY)
d.text((px + pw - 72, cy + 9), "보내기", font=fk(17), fill=(4, 19, 10))
cy += 58

rrect(d, (px, cy, px + pw, cy + 54), 12, fill=SURFACE2, outline=PRIMARY_D, width=2)
d.text((px + pw / 2 - 130, cy + 13), "🔄 상대에게 보여주기 카드", font=fk(20), fill=PRIMARY)
cy += 70
d.text((px, cy), "오늘 42/500 · 약 34원 · Gemini 3.5 Flash-Lite", font=fk(17), fill=TEXT)
cy += 26
d.text((px, cy), "무료 한도는 태평양 자정(한국 시간 16~17시)에 초기화됩니다.", font=fk(14), fill=DIM)
cy += 24
d.text((px, cy), "안경 480×640 · #00FF66 녹색: 위쪽 한국어 번역/한글 발음, 아래 스트립에 금액·시간·게이트·상태·배터리", font=fk(13), fill=DIM)

# ── 폰 ② ⚙️ 설정 드롭다운 오버레이 + 설정/API 화면 ───────────────────────
px2, py2, pw2 = phone_frame(990, 120)
d.text((px2, py2), "Balni 양방향 통역", font=fk(28), fill=TEXT)
rrect(d, (px2 + pw2 - 54, py2 - 4, px2 + pw2, py2 + 50), 12, fill=SURFACE, outline=PRIMARY, width=2)
d.text((px2 + pw2 - 34, py2 + 2), "⚙", font=fk(30), fill=PRIMARY)
# 드롭다운 뒤 API 입력 화면
sy = py2 + 86
d.text((px2, sy), "← 🔑 API 입력", font=fk(24), fill=TEXT)
sy += 48
rrect(d, (px2, sy, px2 + pw2, sy + 332), 16, fill=SURFACE, outline=DIVIDER, width=2)
d.text((px2 + 18, sy + 16), "Gemini API 키", font=fk(23), fill=TEXT)
d.text((px2 + 18, sy + 54), "저장 상태: AIza…7f3c (저장됨, 39자)", font=fk(16), fill=DIM)
rrect(d, (px2 + 18, sy + 84, px2 + pw2 - 18, sy + 132), 10, fill=INPUT_BG, outline=DIVIDER, width=2)
d.text((px2 + 32, sy + 98), "••••••••••••••••••••••••••••••••", font=fk(20), fill=TEXT)
bw = (pw2 - 54) // 2
rrect(d, (px2 + 18, sy + 144, px2 + 18 + bw, sy + 190), 10, fill=SURFACE2, outline=PRIMARY_D, width=2)
d.text((px2 + 40, sy + 155), "👁️ 보기", font=fk(19), fill=PRIMARY)
rrect(d, (px2 + 36 + bw, sy + 144, px2 + pw2 - 18, sy + 190), 10, fill=SURFACE2, outline=PRIMARY_D, width=2)
d.text((px2 + 58 + bw, sy + 155), "📋 복사", font=fk(19), fill=PRIMARY)
rrect(d, (px2 + 18, sy + 202, px2 + pw2 - 18, sy + 250), 10, fill=PRIMARY)
d.text((px2 + pw2 / 2 - 60, sy + 213), "API 키 저장", font=fk(20), fill=(4, 19, 10))
d.text((px2 + 18, sy + 262), "✓ API 키가 저장되었습니다 (이 휴대폰에 암호화 저장)", font=fk(15), fill=PRIMARY)
d.text((px2 + 18, sy + 290), "🔒 onPause 시 자동 다시 가림 · 민감 클립보드(EXTRA_IS_SENSITIVE)", font=fk(15), fill=DIM)

sy += 354
rrect(d, (px2, sy, px2 + pw2, sy + 300), 16, fill=SURFACE, outline=DIVIDER, width=2)
d.text((px2 + 18, sy + 14), "⚙️ 통역 설정 (뒤로가기 → ⚙️ 드롭다운 복귀)", font=fk(20), fill=TEXT)
rows = [
    ("마이크 경로", ["폰 마이크", "안경 직접 녹음", "HFP/SCO"]),
    ("화면 · 소리", ["기본 30px", "TTS 기본 OFF", "자동 감지"]),
    ("모델", ["gemini-3.5-flash-lite"]),
]
ry = sy + 54
for label, chips in rows:
    d.text((px2 + 18, ry), label, font=fk(15), fill=DIM)
    cx = px2 + 130
    for chip in chips:
        tw = d.textlength(chip, font=fk(16))
        rrect(d, (cx, ry - 4, cx + tw + 26, ry + 30), 10, fill=SURFACE2, outline=PRIMARY_D, width=1)
        d.text((cx + 13, ry + 2), chip, font=fk(16), fill=PRIMARY)
        cx += tw + 36
    ry += 46
d.text((px2 + 18, ry + 4), "자동 펌업 ON/OFF (기본 ON) · 펌업 4자리 비밀번호 게이트 · 후원 링크 카카오페이", font=fk(15), fill=TEXT)
d.text((px2 + 18, ry + 32), "EncryptedSharedPreferences(Keystore AES256_GCM) · API 키는 헤더 x-goog-api-key 로만 전송", font=fk(14), fill=DIM)
d.text((px2 + 18, ry + 58), "무료 티어 고지: 무료 키 입력·출력은 Google 제품 개선(학습)에 사용될 수 있음 · ML Kit 오프라인 폴백", font=fk(14), fill=DIM)

# 드롭다운 팝업(카카오톡 스타일 둥근 흰색 4줄 — 화면 위에 마지막으로)
pop_x = px2 + pw2 - 330
pop_y = py2 + 54
rrect(d, (pop_x, pop_y, pop_x + 330, pop_y + 216), 18, fill=(255, 255, 255))
for i, row in enumerate(["⚙️ 통역 설정", "🔑 API 입력", "🔄 펌업 (업데이트)", "☕ 후원하기"]):
    d.text((pop_x + 26, pop_y + 18 + i * 50), row, font=fk(20), fill=(27, 29, 33))

# 하단 안내
d.text((60, 1044), "예상화면이며 실기기(폰·로키드 안경) 동작 확인 전입니다. 실제 레이아웃·문구는 테스트·빌드 기준으로 일치시켰습니다.", font=fk(15), fill=DIM)
path1 = os.path.join(OUT_DIR, "preview_v1_0_phone.png")
img.save(path1)

# ═══════════════════════════════════════════════════════════════════════════
# 2) GLASSES — 480×640 1:1, #00FF66 단색
# ═══════════════════════════════════════════════════════════════════════════
PAD = 16
TOP_M = 14
MAIN_BOTTOM = 420
RULE_Y = 446
STRIP_TOP = 458


def hud_frame(x0, y0, title, subtitle=None, notice="", connected=True, battery=82, mic="폰",
              strip="", status_text="", closing=""):
    """안경 480×640 — HudLayoutEngine.build 와 같은 규칙으로 1:1 렌더"""
    d.rectangle((x0, y0, x0 + 480, y0 + 640), fill=(0, 0, 0))
    maxw = 480 - PAD * 2
    x = x0 + PAD
    cur = y0 + TOP_M

    def put(text, baseline, size, bold, color, max_w=maxw):
        font = fm(size)
        # 폭 안으로 줄이기
        while d.textlength(text, font=font) > max_w and len(text) > 1:
            text = text[:-2] + "…"
        d.text((x, baseline - size * 0.82), text, font=font, fill=color)

    def wrap_hud(text, size, max_lines):
        font = fm(size)
        import re as _re
        out = []
        for para in text.split("\n"):
            tokens = _re.findall(r"[A-Za-z0-9,.]+|.", para)
            curline = ""
            for tk in tokens:
                if d.textlength(curline + tk, font=font) > maxw and curline:
                    out.append(curline.rstrip())
                    curline = tk.lstrip()
                else:
                    curline += tk
            if curline.strip():
                out.append(curline.rstrip())
        if len(out) > max_lines:
            return out[:max_lines], True
        return out, False

    if subtitle is None:
        title_text = notice if notice else ("통역 대기 중" if connected else "폰 연결 대기 중")
        put(title_text, cur + 26 * 0.82, 26, True, HUD_BRIGHT)
        cur += 26 * 1.06 + 10
        sub = "" if notice else ("폰에서 시작을 누르면 여기에 번역이 뜹니다" if connected else "폰에서 Balni 양방향 통역을 실행하세요")
        if sub:
            put(sub, cur + 15 * 0.82, 15, False, HUD_NORMAL)
    else:
        mode, main, orig, badge, state, urgent, pages, page = subtitle
        badge_line = badge + (f"  {page}/{pages}" if pages > 1 else "")
        if badge_line:
            put(badge_line, cur + 18 * 0.82, 18, True, HUD_NORMAL)
            cur += 18 * 1.06 + 8
        size = 24 if urgent else 30
        lh = size * 1.25
        lines, trunc = wrap_hud(main, size, 3)
        base = cur + size * 0.82
        last_bottom = base
        for ln in lines:
            put(ln, base, size, True, HUD_BRIGHT)
            last_bottom = base + size * 0.24
            base += lh
        if orig:
            osz = 19
            o_lines, _ = wrap_hud(orig, osz, 2)
            ob = last_bottom + 8 + osz * 0.82
            for ln in o_lines:
                if ob - osz * 0.82 > MAIN_BOTTOM - osz:
                    break
                put(ln, ob, osz, False, HUD_NORMAL)
                last_bottom = ob + osz * 0.24
                ob += osz * 1.16
        if state:
            nsz = 15
            nb = last_bottom + 10 + nsz * 0.82
            if nb + nsz * 0.24 <= MAIN_BOTTOM:
                put(state, nb, nsz, False, HUD_DIM)

    # 하단 스트립
    d.line((x, y0 + RULE_Y, x + maxw, y0 + RULE_Y), fill=HUD_DIM, width=1)
    sc = y0 + STRIP_TOP + 8
    if strip:
        put(strip, sc + 20 * 0.82, 20, True, HUD_BRIGHT, maxw - 44)
        sc += 20 * 1.20 + 6
    else:
        sc += 6
    if 0 <= battery <= 100:
        bx, by = x0 + 480 - PAD - 34, y0 + STRIP_TOP + 14
        d.rectangle((bx, by, bx + 30, by + 14), outline=HUD_NORMAL, width=2)
        d.rectangle((bx + 30, by + 4, bx + 33, by + 10), fill=HUD_NORMAL)
        fw = max(1, 26 * battery // 100)
        d.rectangle((bx + 2, by + 2, bx + 2 + fw, by + 12), fill=HUD_NORMAL)
    parts = [("● 연결" if connected else "○ 연결 대기")]
    parts.append(status_text or "상대 차례")
    parts.append("🎤 " + mic + " 켜짐" if subtitle and subtitle[0] == "pron" else ("🎤 " + mic + " 켜짐" if title.startswith("①") or title.startswith("③") else "🔇 " + mic + " 꺼짐"))
    if subtitle and subtitle[0] == "pron":
        parts.append("🔒 잠금")
    if 0 <= battery <= 100:
        parts.append(f"배터리 {battery}%")
    put(" · ".join(parts), sc + 16 * 0.82, 16, False, HUD_NORMAL)
    sc += 16 * 1.24 + 4
    put("1탭: 재개·다음 · 길게: 상대 말 · 두 번 탭: 종료", min(sc + 13 * 0.82, y0 + 640 - PAD - 13 * 0.2), 13, False, HUD_DIM)

    if closing:
        d.rectangle((x0, y0, x0 + 480, y0 + 640), fill=(0, 0, 0))
        put(closing, y0 + 320, 22, True, HUD_BRIGHT)

    # 라벨(이미지 위 설명 — 안경 화면 밖 상단)
    d.text((x0, y0 - 34), title, font=fk(20), fill=TEXT)


g = Image.new("RGB", (W, H), BG)
d = RichDraw(g)
d.text((60, 26), "Balni 양방향 통역 v1.0 — 예상화면 ② 로키드 안경 480×640 · #00FF66 단색 HUD (1:1 픽셀)",
       font=fk(30), fill=TEXT)
d.text((60, 72), "상단: 상대 말 한국어 번역(30px 3줄) 또는 내 말 한글 발음 · 긴급 24px 3줄 · 하단 스트립: 숫자·금액·시간·게이트 + 연결/마이크/턴/잠금 + 배터리",
       font=fk(18), fill=DIM)

# ① 상대 말 → 한국어 번역
s1 = ("ko", "탑승 게이트는 12번이고 지금 바로 탑승을 시작합니다\n14시 30분까지 오세요", "Please proceed to Gate 12 now. Boarding starts at 2:30 PM.",
      "[EN → KO] 상대 말", "상대 말 번역 — 내 차례", False, 2, 1)
hud_frame(100, 150, "① 상대 말 → 한국어 번역 · 하단 키 스트립 + 배터리", s1, battery=82, mic="폰", strip="Gate 12 · 14:30", status_text="상대 차례")
# ② 내 말 → 한글 발음 + 읽기 잠금
s2 = ("pron", "웨어 이즈 더 게이트 트웰브?", "Where is Gate 12?", "[KO → EN] 내 말 · 한글 발음",
      "읽는 중 · 마이크 꺼짐 — 안경 1탭 = 재개", False, 1, 1)
hud_frame(700, 150, "② 내 말 → 한글 발음 (읽는 동안 마이크 잠금 · 3~4초)", s2, battery=77, mic="안경", strip="Gate 12", status_text="내 차례")
# ③ 긴급 24px 3줄
s3 = ("ko", "지금 당장 구급차를 불러 주세요. 아버지가 가슴 통증을 느끼고 숨을 쉬지 못하고 있어요.", "Please call an ambulance right now. My father has chest pain and cannot breathe.",
      "[EN → KO] 상대 말 · 긴급", "상대 말 번역 — 내 차례", True, 1, 1)
hud_frame(1300, 150, "③ 긴급 문장 → 24px 3줄 (한 줄 18자 × 3줄)", s3, battery=64, mic="폰", strip="119", status_text="상대 차례")

# 하단: 연결 대기 / 업데이트/종료 안내 미니 2장
d.text((60, 846), "연결 대기 · 펌업 · 종료 화면", font=fk(20), fill=TEXT)
mini1 = Image.new("RGB", (480, 640), (0, 0, 0))
# 1:1 축소로 두 장 넣기 위해 여기서는 240×320으로 축소
tmp = Image.new("RGB", (W, H), BG)
# 별도 캔버스에 렌더하기 위해 함수 재사용 대신 작은 설명 카드로 대체
dg = RichDraw(g)
for i, (t, desc) in enumerate([
    ("폰 연결 대기 중", "안경을 켜면 폰의 SPP 서버에 본드 기기로 자동 연결"),
    ("안경 앱 업데이트 중 42%", "폰이 보낸 APK 조각을 SHA-256 검증 후 설치 화면"),
    ("Balni 양방향 통역을 종료합니다", "두 번 탭 또는 KEYCODE_ENTER → 1.5초 안내 후 종료"),
]):
    bx = 100 + i * 600
    rrect(dg, (bx, 886, bx + 560, 1034), 16, fill=(0, 0, 0), outline=(0, 122, 51), width=2)
    dg.text((bx + 20, 902), t, font=fk(24), fill=HUD_BRIGHT)
    dg.text((bx + 20, 950), desc, font=fk(17), fill=HUD_NORMAL)

dg.text((60, 1048), "예상화면이며 실기기(안경 AudioRecord 직접 녹음·배터리·SPP 16kHz 연속 전송)는 확인 전입니다. 좌표·겹침 0건은 단위 테스트(HudOverlapChecker)로 검증했습니다.",
       font=fk(14), fill=DIM)
path2 = os.path.join(OUT_DIR, "preview_v1_0_glasses.png")
g.save(path2)
print("saved", path1, path2)
