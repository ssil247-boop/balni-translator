#!/usr/bin/env python3
"""Balni 양방향 통역 v1.1 예상화면 2장.

1) downloads/balni_translator_v1_1/preview_v1_1_phone.png   — 1920×1080
   폰 심플 메인(2지선다 답장 제안 + 한글 발음 카드·톤 표시) + ⚙️ 통역 설정 v1.1(톤·관계 프로필·프라이버시·세션 기록 내보내기) + ⚙️ 드롭다운 4줄
2) downloads/balni_translator_v1_1/preview_v1_1_glasses.png — 1920×1080
   로키드 안경 480×640 #00FF66 HUD 1:1 픽셀 3상태 — 답장 제안 2지선다(25px × 2행, 한글 발음) · 내 말 한글 발음(읽기 잠금) · 긴급 24px

HUD 좌표는 shared/HudLayoutEngine.kt(v1.1) 와 같은 규칙으로 그린다:
  패딩 16 · 상단 14 · 메인 끝 420 · 답장 블록 replyTop = 420 - n×25×1.25 - 4 (2행=353.5)
  배터리 박스 x=430,y=472,30×14 → 상태줄 maxW=410 (겹침 0px) · 야간 모드 · 톤 표시
  겹침 검사는 HudOverlapChecker 와 같은 사각형 규칙(engine 과 같은 글자 폭 근사)으로 스크립트에서 확인한다.
"""
import os
from PIL import Image, ImageDraw, ImageFont

FONT_K = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"
FONT_M = "/usr/share/fonts/pickle-hwp/NotoSansMonoCJKkr-Regular.ttf"
OUT_DIR = "/workspace/downloads/balni_translator_v1_1"
os.makedirs(OUT_DIR, exist_ok=True)

W, H = 1920, 1080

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

_font_cache = {}


def fk(size):
    return _font_cache.setdefault(("k", size), ImageFont.truetype(FONT_K, size))


def fm(size):
    return _font_cache.setdefault(("m", size), ImageFont.truetype(FONT_M, size))


# ── TextMetrics.charWeight 와 같은 글자 폭 근사 ─────────────────────────
def char_weight(c):
    cp = ord(c)
    if c.isspace():
        return 0.40
    if cp in range(0xAC00, 0xD7A4):
        return 1.0
    if 0x2E80 <= cp <= 0x9FFF or 0x3000 <= cp <= 0x303F or 0xFF00 <= cp <= 0xFFEF:
        return 1.0
    if 0x0E00 <= cp <= 0x0E7F or 0x0900 <= cp <= 0x0DFF:
        return 0.95
    if 0x0600 <= cp <= 0x06FF or 0x0590 <= cp <= 0x05FF:
        return 0.85
    if "0" <= c <= "9":
        return 0.62
    if c.isupper():
        return 0.68
    if c in "ilj|!'.,:;·()[]…-/":
        return 0.40
    return 0.58


def est_width(text, size):
    return sum(char_weight(c) for c in text) * size


def fit_text(text, maxw, size):
    text = text.strip()
    if not text or maxw <= 0 or est_width(text, size) <= maxw:
        return text
    g = list(text)
    for cut in range(len(g) - 1, 0, -1):
        cand = "".join(g[:cut]).rstrip() + "…"
        if est_width(cand, size) <= maxw:
            return cand
    return "…"


def wrap_engine(text, maxw, size, max_lines):
    """공백/한글 토큰 단위 근사 줄바꿈 — 미리보기용(엔진과 같은 폭 모델)."""
    clean = text.replace("\n", " ").strip()
    if not clean:
        return [""]
    lines, cur = [], ""
    tokens = []
    buf = ""
    for ch in clean:
        if ch == " ":
            if buf:
                tokens.append(buf)
                buf = ""
            tokens.append(" ")
        elif ord(ch) > 0x2E7F:
            if buf:
                tokens.append(buf)
                buf = ""
            tokens.append(ch)
        else:
            buf += ch
    if buf:
        tokens.append(buf)
    # 금칙: 닫는 문장부호는 앞 토큰에 붙인다(줄 첫머리에 오지 않게)
    merged = []
    for tk in tokens:
        if tk in "。、，．,.;:!?！？：；)）]】」』〉》" and merged:
            merged[-1] += tk
        else:
            merged.append(tk)
    tokens = merged
    for tk in tokens:
        if cur == "" and tk == " ":
            continue
        if est_width(cur + tk, size) <= maxw:
            cur += tk
        else:
            if cur.strip():
                lines.append(cur.rstrip())
            cur = tk.lstrip()
            while est_width(cur, size) > maxw and len(cur) > 1:
                # 글자 단위 절단
                cut = len(cur) - 1
                while cut > 1 and est_width(cur[:cut], size) > maxw:
                    cut -= 1
                lines.append(cur[:cut])
                cur = cur[cut:]
    if cur.strip():
        lines.append(cur.rstrip())
    return lines[:max_lines]


def _is_emoji_cp(cp):
    return (0x1F000 <= cp <= 0x1FAFF) or (0x2600 <= cp <= 0x27BF) or (0x2B00 <= cp <= 0x2BFF) \
        or (0x2300 <= cp <= 0x23FF) or cp in (0x2139, 0x26A0, 0x2699, 0x2696, 0x2705, 0x274C, 0x2728)


def split_rich(text):
    """이모지 클러스터(ZWJ·변형 선택자·피부색 포함)와 일반 텍스트로 나눈다."""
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
                if j < n and (ord(text[j]) == 0xFE0F or 0x1F3FB <= ord(text[j]) <= 0x1F3FF):
                    j += 1
            out.append((text[i:j], True))
            i = j
        else:
            j = i
            while j < n and not _is_emoji_cp(ord(text[j])) and ord(text[j]) != 0xFE0F:
                if ord(text[j]) == 0x200D:
                    j += 1
                    continue
                j += 1
            out.append((text[i:j], False))
            i = j
    return out


class RichDraw(ImageDraw.ImageDraw):
    """PIL Draw + 컬러 이모지 폴백(NotoColorEmoji)."""

    def text(self, xy, text, fill=None, font=None, anchor=None, *a, **k):
        if not text:
            return
        runs = split_rich(text)
        if anchor is None and not any(is_e for _, is_e in runs):
            return super().text(xy, text, fill=fill, font=font, anchor=anchor, *a, **k)
        x, y = xy
        size = int(font.size if font else 20)
        for run, is_emoji in runs:
            if is_emoji:
                em = emoji_img(run.replace("\uFE0F", ""), int(size * 1.05))
                if em.size[0] > 2:
                    self._image.paste(em, (int(x), int(y + (size - em.size[1]) * 0.55)), em)
                    x += em.size[0] + max(0, int(size * 0.10))
                else:
                    x += max(1, int(size * 0.5))
            else:
                super().text((x, y), run, fill=fill, font=font)
                x += super().textlength(run, font=font)

EMOJI_FONT_PATH = "/usr/share/fonts/truetype/noto/NotoColorEmoji.ttf"
_emoji_cache = {}


def emoji_img(ch, px):
    key = (ch, px)
    if key in _emoji_cache:
        return _emoji_cache[key]
    try:
        f = ImageFont.truetype(EMOJI_FONT_PATH, 109)
        tmp = Image.new("RGBA", (220, 220), (0, 0, 0, 0))
        ImageDraw.Draw(tmp).text((0, 0), ch + "\uFE0F", font=f, embedded_color=True)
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


def rrect(d, box, r, fill=None, outline=None, width=1):
    d.rounded_rectangle(box, r, fill=fill, outline=outline, width=width)


# ═══════════════════════════════════════════════════════════════════════════
# 1) PHONE
# ═══════════════════════════════════════════════════════════════════════════
img = Image.new("RGB", (W, H), BG)
d = RichDraw(img)
d.text((60, 24), "Balni 양방향 통역 v1.1 (versionCode 2) — 예상화면 ① 폰: 2지선다 답장 제안 · 톤 · 프라이버시/세션 기록",
       font=fk(29), fill=TEXT)
d.text((60, 68), "폰+로키드 안경 2-APK · 상대 말 답장 제안 2개+한글 발음 · 톤·관계 프로필(격식/반말/친밀) · 온디바이스 전용 · SRT/VTT/CSV 내보내기 · 적응형 VAD",
       font=fk(17), fill=DIM)


def phone_frame(dx, dy, pw=880, ph=920):
    rrect(d, (dx, dy, dx + pw, dy + ph), 36, fill=(10, 16, 12), outline=(56, 76, 64), width=4)
    rrect(d, (dx + 8, dy + 8, dx + pw - 8, dy + ph - 8), 30, fill=BG)
    return dx + 24, dy + 22, pw - 48


# ── 폰 ① 심플 메인 (v1.1) ───────────────────────────────────────────────
px, py, pw = phone_frame(60, 104)
d.text((px, py), "Balni 양방향 통역", font=fk(27), fill=TEXT)
rrect(d, (px + pw - 54, py - 4, px + pw, py + 48), 12, fill=SURFACE, outline=DIVIDER, width=2)
d.text((px + pw - 34, py + 0), "⚙", font=fk(30), fill=PRIMARY)
d.text((px, py + 42), "● 통역 중 · 🔴 REC · 상대 차례 · 안경 연결됨", font=fk(16), fill=PRIMARY)

cy = py + 78
d.text((px, cy), "언어 쌍", font=fk(15), fill=DIM)
cy += 22
cw = (pw - 24) // 4
for i, (lab, sel) in enumerate([("한↔영", True), ("한↔일", False), ("한↔중", False), ("🌐 더", False)]):
    bx = px + i * (cw + 8)
    rrect(d, (bx, cy, bx + cw, cy + 42), 12, fill=PRIMARY if sel else SURFACE, outline=None if sel else DIVIDER, width=2)
    tw = d.textlength(lab, font=fk(18))
    d.text((bx + cw / 2 - tw / 2, cy + 8), lab, font=fk(18), fill=(4, 19, 10) if sel else TEXT)
cy += 54
d.text((px, cy), "언어: 한국어 ↔ 영어 · 마이크: 폰 마이크 · 톤: 격식", font=fk(14), fill=DIM)

cy += 26
rrect(d, (px, cy, px + pw, cy + 54), 14, fill=STOP)
tw = d.textlength("■ 통역 종료", font=fk(21))
d.text((px + pw / 2 - tw / 2, cy + 11), "■ 통역 종료", font=fk(21), fill=(255, 255, 255))

cy += 66
half = (pw - 10) // 2
rrect(d, (px, cy, px + half, cy + 56), 16, fill=SURFACE, outline=DIVIDER, width=2)
d.text((px + 16, cy + 14), "🎤 나 말하기", font=fk(18), fill=TEXT)
rrect(d, (px + half + 10, cy, px + pw, cy + 56), 16, fill=HUD_NORMAL, outline=None)
d.text((px + half + 24, cy + 14), "● 상대 말하기 (듣는 중)", font=fk(17), fill=(4, 19, 10))
cy += 62
d.text((px, cy), "1탭 = 나 말하기 · 길게 누르기 = 상대 말하기 · 지금: 상대 차례", font=fk(13), fill=DIM)

# 결과 카드 (답장 제안 2지선다 + 한글 발음)
cy += 22
card_top = cy
rrect(d, (px, cy, px + pw, cy + 456), 18, fill=SURFACE, outline=DIVIDER, width=2)
cy += 14
d.text((px + 16, cy), "[EN → KO] 상대 말 · Gemini 3.5 Flash-Lite", font=fk(14), fill=PRIMARY)
cy += 26
d.text((px + 16, cy), "예약하셨나요?", font=fk(30), fill=TEXT)
cy += 44
d.text((px + 16, cy), "Do you have a reservation?", font=fk(17), fill=DIM)
cy += 28
d.text((px + 16, cy), "핵심: 19:00 · 2명", font=fk(19), fill=HUD_BRIGHT)
cy += 30
d.text((px + 16, cy), "💬 답장 제안 2개 — 안경 1탭 또는 아래 선택", font=fk(15), fill=PRIMARY)
cy += 26
for i, (foreign, pron, meaning) in enumerate([
    ("Yes, I have a reservation.", "예스, 아이 해브 어 레저베이션", "예약했습니다"),
    ("No, I'll wait, thank you.", "노, 아일 웨이트, 땡큐", "아니요, 기다릴게요"),
]):
    rrect(d, (px + 16, cy, px + pw - 16, cy + 66), 12, fill=SURFACE2, outline=PRIMARY_D, width=1)
    d.text((px + 28, cy + 7), f"{i + 1}. {foreign}", font=fk(16), fill=TEXT)
    d.text((px + 28, cy + 29), f"🔊 {pron}", font=fk(15), fill=PRIMARY)
    d.text((px + 28, cy + 48), f"({meaning})", font=fk(12), fill=DIM)
    cy += 72

cy += 12
d.text((px + 16, cy), "ℹ 답장 제안 2개 — 안경 1탭 또는 위 버튼으로 골라 바로 읽어 보세요", font=fk(13), fill=WARN)
cy += 30
rrect(d, (px + 16, cy, px + pw - 100, cy + 42), 10, fill=INPUT_BG, outline=DIVIDER, width=2)
d.text((px + 28, cy + 9), "직접 입력 — 내 말 (한국어 → 영어)", font=fk(14), fill=DIM)
rrect(d, (px + pw - 92, cy, px + pw - 16, cy + 42), 10, fill=PRIMARY)
d.text((px + pw - 68, cy + 9), "보내기", font=fk(15), fill=(4, 19, 10))
cy += 52

rrect(d, (px, cy, px + pw, cy + 44), 12, fill=SURFACE2, outline=PRIMARY_D, width=2)
tw = d.textlength("🔄 상대에게 보여주기 카드", font=fk(17))
d.text((px + pw / 2 - tw / 2, cy + 10), "🔄 상대에게 보여주기 카드", font=fk(17), fill=PRIMARY)
cy += 54
d.text((px, cy), "오늘 42/500 · 약 34원 · Gemini 3.5 Flash-Lite", font=fk(15), fill=TEXT)
cy += 22
d.text((px, cy), "안경 480×640 · 위 30px 번역/한글 발음, 아래 2지선다 답장 제안 25px 2행 · 스트립·톤·배터리", font=fk(12), fill=DIM)

# ── 폰 ② ⚙️ 통역 설정 v1.1 + 드롭다운 ─────────────────────────────────
px2, py2, pw2 = phone_frame(990, 104)
d.text((px2, py2), "Balni 양방향 통역", font=fk(27), fill=TEXT)
rrect(d, (px2 + pw2 - 54, py2 - 4, px2 + pw2, py2 + 48), 12, fill=SURFACE, outline=PRIMARY, width=2)
d.text((px2 + pw2 - 34, py2 + 0), "⚙", font=fk(30), fill=PRIMARY)

sy = py2 + 66
d.text((px2, sy), "← ⚙️ 통역 설정", font=fk(22), fill=TEXT)
sy += 40
rrect(d, (px2, sy, px2 + pw2, sy + 250), 16, fill=SURFACE, outline=DIVIDER, width=2)
d.text((px2 + 16, sy + 12), "톤 · 관계 프로필", font=fk(19), fill=TEXT)
tx = px2 + 16
for i, (lab, sel) in enumerate([("자동", False), ("격식", True), ("반말", False), ("친밀", False)]):
    bw = (pw2 - 32 - 18) // 4
    bx = tx + i * (bw + 6)
    rrect(d, (bx, sy + 42, bx + bw, sy + 78), 10, fill=PRIMARY if sel else SURFACE2, outline=None if sel else PRIMARY_D, width=1)
    tw = d.textlength(lab, font=fk(15))
    d.text((bx + bw / 2 - tw / 2, sy + 47), lab, font=fk(15), fill=(4, 19, 10) if sel else PRIMARY)
d.text((px2 + 16, sy + 88), "상대 프로필 — 이름·호칭", font=fk(13), fill=DIM)
rrect(d, (px2 + 16, sy + 108, px2 + pw2 - 16, sy + 140), 10, fill=INPUT_BG, outline=DIVIDER, width=1)
d.text((px2 + 28, sy + 114), "김 사장님", font=fk(14), fill=TEXT)
d.text((px2 + 16, sy + 148), "관계", font=fk(13), fill=DIM)
rrect(d, (px2 + 16, sy + 168, px2 + pw2 - 16, sy + 200), 10, fill=INPUT_BG, outline=DIVIDER, width=1)
d.text((px2 + 28, sy + 174), "거래처 · 상사", font=fk(14), fill=TEXT)
d.text((px2 + 16, sy + 210), "용어집: 정산서=settlement · 격식은 敬語/vous/Sie/usted · 답장 제안도 같은 톤", font=fk(12), fill=DIM)

sy += 266
rrect(d, (px2, sy, px2 + pw2, sy + 316), 16, fill=SURFACE, outline=DIVIDER, width=2)
d.text((px2 + 16, sy + 12), "프라이버시 · 세션 기록 (v1.1)", font=fk(19), fill=TEXT)
rows = [
    ("🧹 최근 번역 지우기 (문맥·최근 번역·스트립)", WARN),
    ("[ON ] 온디바이스 전용 (ML Kit — Gemini 로 안 보냄)", PRIMARY),
    ("[OFF] 화면 캡처·최근 앱 미리보기 가리기 (FLAG_SECURE)", DIM),
    ("[OFF] 안경 야간 · 클럽 저휘도 모드", DIM),
    ("[ON ] 세션 대화 기록 (옵트인 · 타임코드 · SRT/VTT/CSV)", PRIMARY),
]
ry = sy + 46
for label, color in rows:
    d.text((px2 + 16, ry), label, font=fk(14), fill=color)
    ry += 30
d.text((px2 + 16, ry + 2), "세션 기록: 12건 · 기록 켜짐", font=fk(12), fill=DIM)
bw3 = (pw2 - 32 - 12) // 3
for i, lab in enumerate(["내보내기 SRT", "내보내기 VTT", "내보내기 CSV"]):
    bx = px2 + 16 + i * (bw3 + 6)
    rrect(d, (bx, ry + 26, bx + bw3, ry + 62), 10, fill=SURFACE2, outline=PRIMARY_D, width=1)
    tw = d.textlength(lab, font=fk(14))
    d.text((bx + bw3 / 2 - tw / 2, ry + 32), lab, font=fk(14), fill=PRIMARY)
d.text((px2 + 16, ry + 70), "⬇️ ML Kit 오프라인 모델 미리 받기 · 종료 시 문맥·최근 번역 자동 초기화", font=fk(12), fill=DIM)

# 드롭다운 팝업 (카카오톡 스타일 둥근 흰색 4줄)
pop_x = px2 + pw2 - 330
pop_y = py2 + 58
rrect(d, (pop_x, pop_y, pop_x + 330, pop_y + 216), 18, fill=(255, 255, 255))
for i, row in enumerate(["⚙️ 통역 설정", "🔑 API 입력", "🔄 펌업 (업데이트)", "☕ 후원하기"]):
    d.text((pop_x + 26, pop_y + 18 + i * 50), row, font=fk(20), fill=(27, 29, 33))

d.text((60, 1042), "예상화면이며 실기기(폰·로키드 안경) 동작 확인 전입니다. v1.1: 답장 제안 2지선다(25px×2행) · 톤/관계 프로필 · 프라이버시 · 세션 기록 내보내기.",
       font=fk(14), fill=DIM)
path1 = os.path.join(OUT_DIR, "preview_v1_1_phone.png")
img.save(path1)

# ═══════════════════════════════════════════════════════════════════════════
# 2) GLASSES — 480×640 1:1, #00FF66 단색 (v1.1 HudLayoutEngine 규칙)
# ═══════════════════════════════════════════════════════════════════════════
PAD = 16
TOP_M = 14
MAIN_BOTTOM = 420
RULE_Y = 446
STRIP_TOP = 458
REPLY_SIZE = 25.0
REPLY_HEADER = 15.0


def hud_char(text, size, bold=False):
    return fm(size)


def hud_text(draw, x, baseline, text, size, color, maxw=448.0):
    fitted = fit_text(text, maxw, size)
    draw.text((x, baseline - size * 0.82), fitted, font=fm(size), fill=color)


def hud_v11(draw, x0, y0, title, cfg):
    """v1.1 HudLayoutEngine.build 와 같은 좌표로 480×640 HUD 를 그린다 + 겹침 0 검사."""
    draw.rectangle((x0, y0, x0 + 480, y0 + 640), fill=(0, 0, 0))
    maxw = 448.0
    x = x0 + PAD
    texts = []  # (label, left, top, right, bottom, region)

    def put(text, baseline, size, color, max_w=maxw, bold=False, region="MAIN"):
        fitted = fit_text(text, max_w, size)
        draw.text((x, y0 + baseline - size * 0.82), fitted, font=fm(int(size)), fill=color)
        w = est_width(fitted, size)
        texts.append((fitted, x - x0, baseline - size * 0.82, x - x0 + w, baseline + size * 0.24, region))

    replies = cfg.get("replies") or []
    reply_count = min(len(replies), 2)
    reply_top = MAIN_BOTTOM - reply_count * REPLY_SIZE * 1.25 - 4.0 if reply_count else None
    content_limit = (reply_top - 18.0 - 15.0 * 0.82) if reply_count else MAIN_BOTTOM
    night = cfg.get("night", False)

    def col(c):
        if not night:
            return c
        if c == HUD_BRIGHT:
            return HUD_NORMAL
        if c == HUD_NORMAL:
            return HUD_DIM
        return HUD_DIM

    sub = cfg.get("subtitle")
    cur = TOP_M
    if sub is None:
        t = cfg.get("notice") or ("통역 대기 중" if cfg.get("connected", True) else "폰 연결 대기 중")
        put(t, cur + 26 * 0.82, 26, col(HUD_BRIGHT))
    else:
        badge = sub.get("badge", "")
        if sub.get("pages", 1) > 1:
            badge += f"  {sub.get('page', 1)}/{sub['pages']}"
        if badge:
            put(badge, cur + 18 * 0.82, 18, col(HUD_NORMAL))
            cur += 18 * 1.06 + 8
        size = 24.0 if sub.get("urgent") else 30.0
        lh = size * 1.25
        lines = wrap_engine(sub.get("main", ""), maxw, size, 3)
        base = cur + size * 0.82
        last_bottom = base
        for ln in lines:
            if base + size * 0.24 > content_limit:
                break
            put(ln, base, size, col(HUD_BRIGHT))
            last_bottom = base + size * 0.24
            base += lh
        if sub.get("orig"):
            osz = 19.0
            o_lines = wrap_engine(sub["orig"], maxw, osz, 2)
            ob = last_bottom + 8 + osz * 0.82
            for ln in o_lines:
                if ob - osz * 0.82 + osz * 1.06 > content_limit:
                    break
                put(ln, ob, osz, col(HUD_NORMAL))
                last_bottom = ob + osz * 0.24
                ob += osz * 1.16
        if sub.get("state"):
            nsz = 15.0
            nb = last_bottom + 10 + nsz * 0.82
            if nb + nsz * 0.24 <= content_limit:
                put(sub["state"], nb, nsz, col(HUD_DIM))

    # ② 답장 제안 25px × 2행
    if reply_count:
        hb = reply_top - 8.0
        header = f"답장 제안 {reply_count}개 · 1탭 선택" + (" (1↔2)" if reply_count == 2 else "")
        put(header, hb, REPLY_HEADER, col(HUD_DIM))
        sel = cfg.get("selected", 0)
        for i in range(reply_count):
            row = replies[i]
            label = f"{i + 1}. {row['pron'] or row['text']}"
            rb = reply_top + i * REPLY_SIZE * 1.25 + REPLY_SIZE * 0.82
            put(label, rb, REPLY_SIZE, col(HUD_BRIGHT if i == sel else HUD_NORMAL))

    # ③ 하단 스트립
    draw.line((x, y0 + RULE_Y, x + maxw, y0 + RULE_Y), fill=HUD_DIM, width=1)
    sc = STRIP_TOP + 8.0
    battery = cfg.get("battery", -1)
    bx, by = 480 - PAD - 34, STRIP_TOP + 14
    if 0 <= battery <= 100:
        draw.rectangle((x0 + bx, y0 + by, x0 + bx + 30, y0 + by + 14), outline=col(HUD_NORMAL), width=2)
        draw.rectangle((x0 + bx + 30, y0 + by + 4, x0 + bx + 33, y0 + by + 10), fill=col(HUD_NORMAL))
        fw = max(1, 26 * battery // 100)
        fill_c = col(HUD_BRIGHT if battery <= 20 else HUD_NORMAL)
        draw.rectangle((x0 + bx + 2, y0 + by + 2, x0 + bx + 2 + fw, y0 + by + 12), fill=fill_c)
    status_maxw = (bx - PAD - 4) if 0 <= battery <= 100 else maxw
    strip = cfg.get("strip", "")
    if strip:
        put(fit_text(strip, status_maxw, 20), sc + 20 * 0.82, 20, col(HUD_BRIGHT), max_w=status_maxw, region="BOTTOM")
        sc += 20 * 1.20 + 6
    else:
        sc += 6
    parts = ["● 연결" if cfg.get("connected", True) else "○ 연결 대기"]
    parts.append("내 차례" if cfg.get("turn") == "me" else "상대 차례")
    mic = cfg.get("mic", "폰")
    parts.append(("🔇 " if cfg.get("mic_off") else "🎤 ") + mic + (" 꺼짐" if cfg.get("mic_off") else " 켜짐"))
    tone = cfg.get("tone", "")
    if tone:
        parts.append("톤 " + tone)
    if cfg.get("locked"):
        parts.append("🔒 잠금")
    if 0 <= battery <= 15:
        parts.append(f"⚠ 저전력 {battery}%")
    elif 0 <= battery <= 100:
        parts.append(f"배터리 {battery}%")
    status_line = " · ".join(parts)
    ssz = 16.0
    while ssz > 12 and est_width(status_line, ssz) > status_maxw:
        ssz -= 1.0
    put(fit_text(status_line, status_maxw, ssz), sc + ssz * 0.82, ssz, col(HUD_NORMAL), max_w=status_maxw, region="BOTTOM")
    sc += ssz * 1.24 + 4
    hint = ("1탭: 답장 선택 · 길게: 상대 말 · 두 번 탭: 종료" if reply_count
            else "1탭: 재개·다음 · 길게: 상대 말 · 두 번 탭: 종료")
    put(hint, min(sc + 13 * 0.82, 640 - PAD - 13 * 0.2), 13, col(HUD_DIM), region="BOTTOM")

    # 겹침 0 검사 (engine 사각형 규칙과 동일)
    def overlaps(a, b):
        return a[1] < b[3] - 0.5 and b[1] < a[3] - 0.5 and a[2] < b[4] - 0.5 and b[2] < a[4] - 0.5
    for i in range(len(texts)):
        a = texts[i]
        if a[1] < -0.5 or a[3] > 480.5 or a[2] < -0.5 or a[4] > 640.5:
            raise AssertionError(f"HUD 이탈: {a}")
        if a[5] == "MAIN" and a[4] > MAIN_BOTTOM + 0.5:
            raise AssertionError(f"상단 영역 침범: {a}")
        if a[5] == "BOTTOM" and a[2] < STRIP_TOP - 0.5:
            raise AssertionError(f"하단 영역 침범: {a}")
        for j in range(i + 1, len(texts)):
            b = texts[j]
            if overlaps(a, b):
                raise AssertionError(f"글자 겹침: {a} ↔ {b}")
    # 배터리 박스 테두리와 글자 겹침 검사
    if 0 <= battery <= 100:
        box = (bx, by, bx + 30, by + 14)
        for a in texts:
            if a[1] < box[2] - 0.5 and box[0] < a[3] - 0.5 and a[2] < box[3] - 0.5 and box[1] < a[4] - 0.5:
                raise AssertionError(f"배터리 박스·글자 겹침: {a}")

    draw.text((x0, y0 - 32), title, font=fk(19), fill=TEXT)


g = Image.new("RGB", (W, H), BG)
dg = RichDraw(g)
dg.text((60, 24), "Balni 양방향 통역 v1.1 — 예상화면 ② 로키드 안경 480×640 · #00FF66 단색 HUD (1:1 픽셀)",
        font=fk(29), fill=TEXT)
dg.text((60, 68), "상대 말 아래 2지선다 답장 제안 25px×2행(한글 발음) · 내 말 한글 발음(읽기 잠금) · 긴급 24px · 톤 표시 · 배터리 박스 겹침 0px",
        font=fk(17), fill=DIM)

replies = [
    {"text": "Yes, I have a reservation.", "pron": "예스, 아이 해브 어 레저베이션"},
    {"text": "No, I'll wait, thank you.", "pron": "노, 아일 웨이트, 땡큐"},
]
cfg1 = {
    "subtitle": {
        "badge": "[EN → KO] 상대 말",
        "main": "예약하셨나요?",
        "orig": "Do you have a reservation?",
        "state": "답장 제안 — 안경 1탭 선택",
    },
    "replies": replies, "selected": 0,
    "battery": 82, "mic": "폰", "mic_off": True, "turn": "other", "tone": "격식", "strip": "19:00 · 2명", "locked": False,
}
hud_v11(dg, 100, 150, "① 상대 말 → 답장 제안 2지선다 (25px × 2행 · 한글 발음 · 겹침 0px)", cfg1)

cfg2 = {
    "subtitle": {
        "badge": "[KO → EN] 내 말 · 한글 발음",
        "main": "예스, 아이 해브 어 레저베이션",
        "orig": "Yes, I have a reservation.",
        "state": "읽는 중 · 마이크 꺼짐 — 안경 1탭 = 재개",
    },
    "replies": [], "battery": 55, "mic": "폰", "mic_off": True, "turn": "me", "tone": "격식", "strip": "19:00 · 2명", "locked": True,
}
hud_v11(dg, 700, 150, "② 내 말 → 한글 발음 (읽는 동안 마이크 잠금 · 3~4초)", cfg2)

cfg3 = {
    "subtitle": {
        "badge": "[EN → KO] 상대 말 · ⚠ 확인 필요",
        "main": "지금 당장 구급차를 불러 주세요. 아버지가 가슴 통증을 느끼고 숨을 쉬지 못하고 있어요.",
        "orig": "Please call an ambulance right now. My father has chest pain and cannot breathe.",
        "state": "상대 말 번역 — 내 차례",
    },
    "replies": [], "battery": 12, "mic": "폰", "mic_off": True, "turn": "other", "tone": "격식", "strip": "119", "locked": False,
}
hud_v11(dg, 1300, 150, "③ 긴급 24px 3줄 + ⚠ 확인 필요 배지 + 저전력(12%) 경고 · 톤 표시", cfg3)

# 하단 설명 카드 3개
for i, (t, desc) in enumerate([
    ("2지선다 답장 제안", "상대 말 번역 뒤 REPLY_WAIT 3.5초 — 안경 1탭 = pick(선택), 폰 카드 버튼도 같은 동작 · 최대 2개(MAX_OUTPUT_TOKENS 800)"),
    ("한글 발음 25px × 2행", "현지어 원문의 한글 발음만 표시 · 라틴 전사 가드(normalize) · 선택 행은 BRIGHT 강조"),
    ("겹침 0px 검증", "상태줄 ↔ 배터리 박스 좌측 기준 maxW 410 · 넘치면 12px 자동 축소 · 모든 배터리·야간·선택 상태 단위 테스트 통과"),
]):
    bx = 100 + i * 600
    rrect(dg, (bx, 850, bx + 560, 1010), 16, fill=(0, 0, 0), outline=(0, 122, 51), width=2)
    dg.text((bx + 20, 864), t, font=fk(22), fill=HUD_BRIGHT)
    for li, line in enumerate(wrap_engine(desc, 520, 15, 4)):
        dg.text((bx + 20, 906 + li * 24), line, font=fk(15), fill=HUD_NORMAL)

dg.text((60, 1042), "예상화면이며 실기기(안경 AudioRecord 직접 녹음·배터리·SPP 16kHz 연속 전송)는 확인 전입니다. HUD 겹침 0px 는 스크립트와 HudOverlapChecker 단위 테스트로 검증했습니다.",
        font=fk(13), fill=DIM)
path2 = os.path.join(OUT_DIR, "preview_v1_1_glasses.png")
g.save(path2)
print("saved", path1, path2)
