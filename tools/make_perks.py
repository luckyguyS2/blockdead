"""퍼크 그림: 원작처럼 어두운 마름모 위 흰 선 그림.

- 아이템 그림 (고르기 화면): textures/item/perk/<이름>.png 64x64, items/perk_<이름>.json
- HUD 글꼴 (오른쪽 아래 마름모 4개): font/perk.json, 줄 3개(위/가운데/아래) x 그림 17개
- 고르기 화면 배경: font/gui.json 의 0xF100 (큰 상자 176x222 를 덮는다)

    python3 tools/make_perks.py
"""
import json
import math
import pathlib

from PIL import Image, ImageDraw, ImageFilter

ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead"
S = 128  # 그리는 크기
W = (240, 240, 235, 255)

# 원작 등급 색 (테두리): 생존자는 초록/보라, 살인마는 빨강/보라
PERKS = {
    "sprint_burst": ("s", (60, 160, 70)),
    "self_care": ("s", (60, 160, 70)),
    "iron_will": ("s", (150, 70, 190)),
    "decisive_strike": ("s", (150, 70, 190)),
    "borrowed_time": ("s", (150, 70, 190)),
    "kindred": ("s", (60, 160, 70)),
    "prove_thyself": ("s", (60, 160, 70)),
    "adrenaline": ("s", (150, 70, 190)),
    "bbq": ("k", (150, 70, 190)),
    "pop": ("k", (200, 60, 50)),
    "unnerving": ("k", (200, 60, 50)),
    "nurses_calling": ("k", (150, 70, 190)),
    "brutal_strength": ("k", (200, 60, 50)),
    "enduring": ("k", (200, 60, 50)),
    "sloppy_butcher": ("k", (200, 60, 50)),
    "corrupt_intervention": ("k", (150, 70, 190)),
    "inner_strength": ("s", (150, 70, 190)),
    "hex_ruin": ("k", (200, 60, 50)),
    "hex_noed": ("k", (90, 160, 220)),
}
ORDER = list(PERKS) + ["empty"]


def diamond(border):
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    c = S / 2
    pts = [(c, 4), (S - 4, c), (c, S - 4), (4, c)]
    d.polygon(pts, fill=(18, 16, 20, 245))
    # 안쪽에 은은한 빛
    glow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse([c - 40, c - 40, c + 40, c + 40], fill=border + (70,))
    glow = glow.filter(ImageFilter.GaussianBlur(14))
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).polygon(pts, fill=255)
    img.paste(glow, (0, 0), Image.composite(glow.getchannel("A"), Image.new("L", (S, S), 0), mask))
    d = ImageDraw.Draw(img)
    d.line(pts + [pts[0]], fill=border + (255,), width=7, joint="curve")
    inner = [(c, 14), (S - 14, c), (c, S - 14), (14, c)]
    d.line(inner + [inner[0]], fill=(255, 255, 255, 40), width=2)
    return img, d


def lw(d, pts, width=7):
    d.line(pts, fill=W, width=width, joint="curve")


def draw_symbol(name, d):
    c = S / 2
    if name == "sprint_burst":  # 달리는 다리와 속도선
        lw(d, [(70, 38), (60, 62), (74, 78), (64, 96)])
        lw(d, [(60, 62), (46, 74)])
        d.ellipse([66, 26, 80, 40], fill=W)
        for y in (54, 66, 78):
            lw(d, [(28, y), (44, y)], 4)
    elif name == "self_care":  # 손 위 십자
        lw(d, [(c, 40), (c, 76)], 10)
        lw(d, [(c - 18, 58), (c + 18, 58)], 10)
        lw(d, [(36, 88), (52, 96), (76, 96), (92, 84)], 6)
    elif name == "iron_will":  # 다문 입과 이를 악문 턱
        d.arc([38, 36, 90, 96], 200, 340, fill=W, width=7)
        lw(d, [(46, 74), (82, 74)], 6)
        for x in (52, 60, 68, 76):
            lw(d, [(x, 70), (x, 78)], 3)
    elif name == "decisive_strike":  # 칼날
        d.polygon([(c, 28), (c + 9, 72), (c - 9, 72)], fill=W)
        lw(d, [(c - 18, 74), (c + 18, 74)], 6)
        lw(d, [(c, 74), (c, 98)], 8)
    elif name == "borrowed_time":  # 모래시계
        lw(d, [(44, 32), (84, 32)], 6)
        lw(d, [(44, 96), (84, 96)], 6)
        lw(d, [(48, 34), (80, 94)], 6)
        lw(d, [(80, 34), (48, 94)], 6)
        d.polygon([(56, 88), (72, 88), (c, 76)], fill=W)
    elif name == "kindred":  # 눈과 빛줄기
        d.ellipse([34, 48, 94, 80], outline=W, width=6)
        d.ellipse([54, 54, 74, 74], fill=W)
        for a in range(0, 360, 45):
            r1, r2 = 38, 48
            lw(d, [(c + r1 * math.cos(math.radians(a)), c + r1 * math.sin(math.radians(a)) * 0.8),
                   (c + r2 * math.cos(math.radians(a)), c + r2 * math.sin(math.radians(a)) * 0.8)], 3)
    elif name == "prove_thyself":  # 톱니바퀴
        for a in range(0, 360, 45):
            x, y = c + 30 * math.cos(math.radians(a)), c + 30 * math.sin(math.radians(a))
            d.rectangle([x - 6, y - 6, x + 6, y + 6], fill=W)
        d.ellipse([c - 26, c - 26, c + 26, c + 26], fill=W)
        d.ellipse([c - 11, c - 11, c + 11, c + 11], fill=(18, 16, 20, 255))
    elif name == "adrenaline":  # 심장과 번개
        d.ellipse([38, 40, 66, 66], fill=W)
        d.ellipse([62, 40, 90, 66], fill=W)
        d.polygon([(40, 58), (88, 58), (c, 96)], fill=W)
        d.polygon([(68, 36), (54, 66), (66, 66), (58, 92), (78, 58), (66, 58)], fill=(200, 40, 40, 255))
    elif name == "bbq":  # 불꽃
        d.polygon([(c, 28), (82, 64), (78, 90), (c, 100), (50, 90), (46, 64)], fill=W)
        d.polygon([(c, 58), (72, 78), (c, 94), (56, 78)], fill=(200, 60, 30, 255))
    elif name == "pop":  # 터지는 별
        pts = []
        for i in range(16):
            r = 40 if i % 2 == 0 else 18
            a = math.radians(i * 22.5 - 90)
            pts.append((c + r * math.cos(a), c + r * math.sin(a)))
        d.polygon(pts, fill=W)
        d.ellipse([c - 9, c - 9, c + 9, c + 9], fill=(18, 16, 20, 255))
    elif name == "unnerving":  # 스킬 체크 원과 바늘
        d.ellipse([34, 34, 94, 94], outline=W, width=6)
        d.arc([34, 34, 94, 94], 20, 45, fill=(200, 40, 40, 255), width=10)
        lw(d, [(c, c), (c + 22, c - 18)], 5)
        d.ellipse([c - 6, c - 6, c + 6, c + 6], fill=W)
    elif name == "nurses_calling":  # 간호사 모자 십자와 울림
        d.rounded_rectangle([40, 50, 88, 82], 8, outline=W, width=6)
        lw(d, [(c, 56), (c, 76)], 6)
        lw(d, [(c - 10, 66), (c + 10, 66)], 6)
        d.arc([22, 40, 50, 92], 120, 240, fill=W, width=4)
        d.arc([78, 40, 106, 92], 300, 60, fill=W, width=4)
    elif name == "brutal_strength":  # 부러진 판자
        d.polygon([(32, 54), (60, 50), (66, 60), (60, 72), (32, 76)], fill=W)
        d.polygon([(70, 48), (96, 52), (96, 74), (68, 78), (74, 64)], fill=W)
        lw(d, [(64, 40), (60, 50)], 4)
        lw(d, [(66, 88), (68, 78)], 4)
    elif name == "enduring":  # 방패
        d.polygon([(c, 30), (90, 42), (86, 78), (c, 100), (42, 78), (38, 42)], outline=W, width=7)
        lw(d, [(c, 46), (c, 84)], 6)
    elif name == "sloppy_butcher":  # 핏방울 셋
        for x, y, r in ((52, 46, 12), (78, 60, 14), (56, 80, 11)):
            d.polygon([(x, y - r * 2), (x + r, y), (x - r, y)], fill=(200, 30, 30, 255))
            d.ellipse([x - r, y - r, x + r, y + r], fill=(200, 30, 30, 255))
        lw(d, [(36, 98), (92, 98)], 4)
    elif name == "corrupt_intervention":  # 자물쇠
        d.arc([46, 32, 82, 74], 180, 360, fill=W, width=8)
        lw(d, [(46, 52), (46, 62)], 8)
        lw(d, [(82, 52), (82, 62)], 8)
        d.rounded_rectangle([38, 60, 90, 98], 6, fill=W)
        d.ellipse([c - 6, 70, c + 6, 82], fill=(18, 16, 20, 255))
        lw(d, [(c, 80), (c, 90)], 4)


def skull(d, cx, cy, r=24):
    d.ellipse([cx - r, cy - r, cx + r, cy + r * 0.9], fill=W)
    d.rectangle([cx - r * 0.55, cy + r * 0.6, cx + r * 0.55, cy + r * 1.15], fill=W)
    for ex in (-0.42, 0.42):
        d.ellipse([cx + ex * r - 7, cy - 4, cx + ex * r + 7, cy + 10], fill=(18, 16, 20, 255))
    d.polygon([(cx, cy + 12), (cx - 4, cy + 20), (cx + 4, cy + 20)], fill=(18, 16, 20, 255))


def draw_more(name, d):
    c = S / 2
    if name == "inner_strength":  # 토템과 하트
        lw(d, [(c, 34), (c, 96)], 6)
        lw(d, [(46, 50), (82, 50)], 5)
        d.ellipse([46, 64, 66, 84], fill=(220, 60, 70, 255))
        d.ellipse([62, 64, 82, 84], fill=(220, 60, 70, 255))
        d.polygon([(46, 76), (82, 76), (64, 98)], fill=(220, 60, 70, 255))
    elif name == "hex_ruin":  # 금 간 해골과 톱니
        skull(d, c, 58)
        lw(d, [(c - 2, 34), (c + 6, 46), (c - 4, 56)], 3)
        for x in range(40, 92, 10):
            d.polygon([(x, 96), (x + 5, 86), (x + 10, 96)], fill=W)
    elif name == "hex_noed":  # 해골과 불꽃
        skull(d, c, 64, 20)
        d.polygon([(c, 24), (c + 12, 40), (c + 6, 44), (c, 36), (c - 6, 44), (c - 12, 40)], fill=(120, 200, 255, 255))


def icon(name):
    if name == "empty":
        img, d = diamond((90, 90, 95))
        return img
    role, color = PERKS[name]
    img, d = diamond(color)
    draw_symbol(name, d)
    draw_more(name, d)
    return img


# ------------------------------------------------------------------ HUD 글꼴
HUD_SIZE = 40  # 화면에 그려지는 크기 (글꼴 단위)
HUD_PIXELS = 128  # 그림 해상도
# 마름모 4개 배치: 위, 왼쪽, 오른쪽, 아래 (원작과 같은 모양). up = 액션바 줄에서 위로 올라간 높이
LEVELS = {"top": 26, "mid": 5, "bottom": -16}  # ascent
PERK_BASE = 0xE600


def padded(img, ascent):
    """높은 해상도 그림을 height 크기로 줄여 그린다 (글꼴은 그림 픽셀 수와 상관없이 height 로 맞춘다)."""
    big = img.resize((HUD_PIXELS, HUD_PIXELS), Image.LANCZOS)
    big.putpixel((HUD_PIXELS - 1, 0), (255, 255, 255, 1))
    return big, HUD_SIZE, ascent


FILL_STEPS = 10


def fill_overlay(f):
    """마름모 안쪽을 아래에서 f 만큼 반투명 빨강으로 채우고, 차오른 선을 밝게 긋는다."""
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    if f <= 0:
        return img
    mask = Image.new("L", (S, S), 0)
    c = S / 2
    ImageDraw.Draw(mask).polygon([(c, 9), (S - 9, c), (c, S - 9), (9, c)], fill=255)
    top = int(round(S - 9 - (S - 18) * f))
    red = Image.new("RGBA", (S, S), (190, 20, 20, 150))
    cut = Image.new("L", (S, S), 0)
    ImageDraw.Draw(cut).rectangle([0, top, S, S], fill=255)
    from PIL import ImageChops
    img.paste(red, (0, 0), ImageChops.multiply(mask, cut))
    if f < 1:
        line = Image.new("RGBA", (S, S), (255, 90, 70, 230))
        band = Image.new("L", (S, S), 0)
        ImageDraw.Draw(band).rectangle([0, top, S, top + 3], fill=255)
        img.paste(line, (0, 0), ImageChops.multiply(mask, band))
    return img


# ------------------------------------------------------------------ 고르기 화면 배경 (큰 상자 176x222)
def slot_xy(slot):
    return 7 + (slot % 9) * 18, 17 + (slot // 9) * 18


def menu_background():
    w, h = 176, 222
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # 어두운 판, 피 묻은 듯한 가장자리
    d.rounded_rectangle([0, 0, w - 1, h - 1], 4, fill=(14, 12, 14, 255), outline=(70, 20, 20, 255), width=2)
    for y in range(h):
        shade = int(10 * math.sin(y / 9))
        d.line([(2, y), (w - 3, y)], fill=(16 + shade // 3, 13, 15, 255))
    for top, color in ((0, (60, 150, 70)), (27, (190, 50, 45))):
        # 고른 칸 4개: 큰 마름모
        for i, slot in enumerate((2, 4, 6, 8)):
            x, y = slot_xy(top + slot)
            cx, cy = x + 9, y + 9
            d.polygon([(cx, cy - 12), (cx + 12, cy), (cx, cy + 12), (cx - 12, cy)], fill=(28, 24, 28, 255),
                      outline=color, width=2)
        # 퍼크 목록 칸: 작은 마름모 바탕 (생존자 9, 살인마 10 -> 마지막 줄로 넘친다)
        count = sum(1 for k, (r, _) in PERKS.items() if r == ("k" if top else "s"))
        for i in range(count):
            x, y = slot_xy(top + 9 + i)
            cx, cy = x + 9, y + 9
            d.polygon([(cx, cy - 9), (cx + 9, cy), (cx, cy + 9), (cx - 9, cy)], fill=(24, 22, 26, 255),
                      outline=(70, 66, 72, 255))
        # 줄 구분선 (생존자 칸 아래만)
        if top == 0:
            x0, y0 = slot_xy(top + 18)
            d.line([(10, y0 + 6), (w - 10, y0 + 6)], fill=color + (120,), width=1)
    # 이름 칸 (0, 27) 둘레
    for slot in (0, 27):
        x, y = slot_xy(slot)
        d.rectangle([x, y, x + 17, y + 17], outline=(90, 80, 70, 255))
    # 아래쪽 내 가방 칸
    for row in range(4):
        for col in range(9):
            x = 7 + col * 18
            y = 139 + row * 18 + (4 if row == 3 else 0)
            d.rectangle([x, y, x + 17, y + 17], fill=(30, 28, 30, 255), outline=(55, 52, 56, 255))
    return img


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


if __name__ == "__main__":
    tex = ROOT / "textures" / "item" / "perk"
    tex.mkdir(parents=True, exist_ok=True)
    providers = []
    for i, name in enumerate(ORDER):
        big = icon(name)
        big.resize((128, 128), Image.LANCZOS).save(tex / f"{name}.png")
        write(ROOT / "models" / "item" / f"perk_{name}.json",
              {"parent": "minecraft:item/generated", "textures": {"layer0": f"blockdead:item/perk/{name}"}})
        write(ROOT / "items" / f"perk_{name}.json",
              {"model": {"type": "minecraft:model", "model": f"blockdead:item/perk_{name}"}})
        for r, (level, up) in enumerate(LEVELS.items()):
            img, height, ascent = padded(big, up)
            path = ROOT / "textures" / "font" / "perk" / level / f"{name}.png"
            path.parent.mkdir(parents=True, exist_ok=True)
            img.save(path)
            providers.append({"type": "bitmap", "file": f"blockdead:font/perk/{level}/{name}.png",
                              "ascent": min(ascent, height), "height": height, "chars": [chr(PERK_BASE + r * 32 + i)]})
    # 쿨타임 덮개: 원작처럼 빨간 빛이 아래에서 위로 차오른다. 11단계 (0%~100%), 글자 = 기준 + 17 + 단계
    for step in range(FILL_STEPS + 1):
        over = fill_overlay(step / FILL_STEPS)
        for r, (level, up) in enumerate(LEVELS.items()):
            img, height, ascent = padded(over, up)
            path = ROOT / "textures" / "font" / "perk" / level / f"fill_{step}.png"
            img.save(path)
            providers.append({"type": "bitmap", "file": f"blockdead:font/perk/{level}/fill_{step}.png",
                              "ascent": min(ascent, height), "height": height,
                              "chars": [chr(PERK_BASE + r * 32 + len(ORDER) + step)]})
    write(ROOT / "font" / "perk.json", {"providers": providers})
    preview = icon("sprint_burst")
    preview.alpha_composite(fill_overlay(0.6))
    preview.save("/tmp/perk_fill.png")
    bg = menu_background()
    (ROOT / "textures" / "font" / "gui").mkdir(parents=True, exist_ok=True)
    bg.save(ROOT / "textures" / "font" / "gui" / "perk_menu.png")
    write(ROOT / "font" / "gui.json", {"providers": [
        {"type": "bitmap", "file": "blockdead:font/gui/perk_menu.png", "ascent": 13, "height": 222, "chars": [""]}]})
    # 확인용 모음
    sheet = Image.new("RGBA", (128 * 9, 128 * 2), (40, 40, 40, 255))
    for i, name in enumerate(ORDER):
        sheet.alpha_composite(Image.open(tex / f"{name}.png"), ((i % 9) * 128, (i // 9) * 128))
    sheet.save("/tmp/perk_sheet.png")
    bg.resize((352, 444), Image.NEAREST).save("/tmp/perk_menu.png")
    print("ok", len(ORDER))
