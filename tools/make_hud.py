"""HUD 그림과 글꼴 (보스바 글자 자리에 그린다).

    python3 tools/make_hud.py

- 보스바(흰색) 막대 그림을 투명하게 바꿔 글자만 보이게 한다.
- 보스바 글자는 화면 위 가운데가 기준이다. 공백 글자(음수 폭 포함)로 좌우를 옮기고,
  글자마다 ascent 를 다르게 한 글꼴로 위아래 줄을 정한다.
- 이름은 마인크래프트 기본 ascii 그림을 줄마다 다른 높이로 다시 등록해 쓴다.
"""
import json
import pathlib

from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets"
BD = ROOT / "blockdead"

# 액션바 글자 줄(핫바 바로 위) 기준으로 위로 올라간 높이 (GUI 픽셀). 아이콘의 윗변 기준.
# 원작처럼 화면 왼쪽 아래에 생존자 초상을 쌓고, 그 위에 발전기 수를 둔다.
GEN_ROW_UP = 236
SURVIVOR_ROW_UP = [200, 170, 140, 110]
ICON_HEIGHT = 24
IMG = 36

ICONS = ["healthy", "injured", "dying", "carried", "hooked", "dead", "escaped", "locker",
         "stage_0", "stage_1", "stage_2", "generator", "frame"]
SPACE_POS, SPACE_NEG = 0xE400, 0xE410
ICON_BASE = 0xE300          # + 줄*16 + 아이콘 번호, 줄 0~3 생존자, 4 발전기
BAR = {"fill": 0xE500, "empty": 0xE501, "gen": 0xE510, "heal": 0xE511, "gate": 0xE512, "rescue": 0xE513,
       "kick": 0xE514, "hook": 0xE515, "saw": 0xE516}

WHITE, RED, DARK = (240, 240, 240, 255), (200, 30, 30, 255), (20, 20, 22, 230)


def canvas():
    img = Image.new("RGBA", (IMG, IMG), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img)


def finish(img):
    # 글자 폭이 그림 끝까지로 고정되도록 오른쪽 위에 거의 투명한 점 (스킬 체크 원과 같은 이유)
    img.putpixel((IMG - 1, 0), (255, 255, 255, 1))
    return img


def frame(d, color=(150, 150, 150, 255)):
    d.polygon([(18, 1), (35, 18), (18, 35), (1, 18)], fill=DARK, outline=color, width=2)


def person(d, color, x=18, y=10, lying=False):
    if lying:
        d.ellipse([7, 18, 13, 24], fill=color)
        d.rounded_rectangle([12, 19, 29, 25], 3, fill=color)
        return
    d.ellipse([x - 4, y - 1, x + 4, y + 7], fill=color)
    d.rounded_rectangle([x - 8, y + 8, x + 8, y + 18], 4, fill=color)


def icon(name):
    img, d = canvas()
    if name == "healthy":
        frame(d); person(d, WHITE)
    elif name == "injured":
        frame(d, (200, 80, 60, 255)); person(d, WHITE)
        d.line([(10, 26), (26, 10)], fill=RED, width=3)
    elif name == "dying":
        frame(d, RED); person(d, (230, 200, 200, 255), lying=True)
        d.line([(12, 9), (24, 9)], fill=RED, width=2); d.line([(18, 4), (18, 14)], fill=RED, width=2)
    elif name == "carried":
        frame(d, RED); person(d, (230, 200, 200, 255), lying=True)
        d.polygon([(18, 4), (12, 11), (24, 11)], fill=RED)
    elif name == "hooked":
        frame(d, RED)
        d.line([(18, 6), (18, 18)], fill=WHITE, width=3)
        d.arc([10, 14, 26, 30], 0, 180, fill=WHITE, width=3)
        d.polygon([(10, 22), (8, 16), (13, 19)], fill=WHITE)
    elif name == "dead":
        frame(d, (90, 90, 90, 255))
        d.ellipse([9, 7, 27, 24], fill=(210, 210, 210, 255))
        d.rectangle([13, 22, 23, 29], fill=(210, 210, 210, 255))
        d.ellipse([12, 12, 17, 17], fill=DARK); d.ellipse([19, 12, 24, 17], fill=DARK)
        d.line([(15, 25), (15, 29)], fill=DARK); d.line([(18, 25), (18, 29)], fill=DARK); d.line([(21, 25), (21, 29)], fill=DARK)
    elif name == "escaped":
        frame(d, (90, 180, 90, 255))
        d.rectangle([9, 8, 21, 28], outline=WHITE, width=2)
        d.polygon([(16, 18), (24, 12), (24, 15), (29, 15), (29, 21), (24, 21), (24, 24)], fill=(120, 220, 120, 255))
    elif name == "locker":
        frame(d); d.rectangle([12, 6, 24, 30], outline=WHITE, width=2)
        for y in (10, 13, 16):
            d.line([(15, y), (21, y)], fill=WHITE)
    elif name.startswith("stage_"):
        n = int(name[-1])
        for i in range(2):
            color = RED if i < n else (80, 80, 80, 255)
            d.rectangle([4 + i * 15, 14, 16 + i * 15, 22], fill=color)
    elif name == "generator":
        d.rectangle([5, 14, 31, 30], fill=(170, 70, 50, 255), outline=(40, 30, 30, 255), width=2)
        d.rectangle([9, 18, 27, 26], fill=(60, 40, 35, 255))
        for i, x in enumerate((10, 16, 22)):
            d.rectangle([x, 6 if i % 2 else 9, x + 4, 14], fill=(200, 200, 205, 255))
        d.line([(28, 14), (28, 3)], fill=(90, 90, 95, 255), width=3)
    elif name == "frame":
        frame(d)
    return finish(img)


def bar_glyph(kind):
    if kind in ("fill", "empty"):
        img = Image.new("RGBA", (3, 6), WHITE if kind == "fill" else (60, 60, 64, 220))
        return img
    img, d = canvas()
    if kind == "gen":
        return icon("generator")
    if kind == "heal":
        d.rectangle([14, 6, 22, 30], fill=WHITE); d.rectangle([6, 14, 30, 22], fill=WHITE)
    elif kind == "gate":
        d.rectangle([8, 6, 28, 30], outline=WHITE, width=3); d.rectangle([16, 12, 20, 22], fill=(240, 200, 60, 255))
    elif kind == "rescue":
        return icon("hooked")
    elif kind == "kick":
        d.polygon([(6, 28), (18, 4), (30, 28)], outline=RED, width=3); d.line([(18, 12), (18, 21)], fill=RED, width=3)
    elif kind == "hook":
        return icon("hooked")
    elif kind == "saw":
        # 전기톱: 몸통과 톱날
        d.rectangle([4, 14, 16, 28], fill=(200, 40, 30, 255))
        d.rectangle([16, 18, 33, 24], fill=WHITE)
        for x in range(17, 33, 4):
            d.rectangle([x, 16, x + 1, 26], fill=(150, 150, 155, 255))
        d.rectangle([6, 9, 14, 13], outline=WHITE, width=2)
    return finish(img)


def bitmap(file, char, ascent, height):
    return {"type": "bitmap", "file": file, "ascent": ascent, "height": height, "chars": [chr(char)]}


ASCII_ROWS = ["\u0000" * 16, "\u0000" * 16,
              " !\"#$%&'()*+,-./", "0123456789:;<=>?", "@ABCDEFGHIJKLMNO", "PQRSTUVWXYZ[\\]^_",
              "`abcdefghijklmno", "pqrstuvwxyz{|}~\u0000"] + ["\u0000" * 16] * 8


def ascent_for(up):
    return 7 + up


def save(img, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path)


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


# 글자 그림은 256픽셀 칸에 담겨야 한다. 위로 많이 올리려면 여백까지 합친 높이가 256 이하여야 하므로
# 아이콘을 GUI 픽셀과 1:1 크기(24픽셀)로 줄여서 쓴다.
SCALE = 1
MAX_GLYPH = 256
TEXT_CHARS = [" !\"#$%&'()*+,-./", "0123456789:;<=>?", "@ABCDEFGHIJKLMNO", "PQRSTUVWXYZ[\\]^_",
              "`abcdefghijklmno", "pqrstuvwxyz{|}~\u0000"]
TEXT_ADVANCE = 7                # 글자 폭 고정 (Hud.java 와 같아야 한다)


def padded(img, up):
    """마인크래프트 글꼴은 ascent 가 height 보다 클 수 없다. 그래서 그림 아래에 투명한 여백을 붙여
    height 를 키우고, ascent = height 로 맞춰 글자를 위로 올린다. 반환: (그림, height)."""
    height = 7 + up
    assert height <= MAX_GLYPH, (up, height)
    small = img.resize((ICON_HEIGHT, ICON_HEIGHT), Image.LANCZOS)
    small.putpixel((ICON_HEIGHT - 1, 0), (255, 255, 255, 1))
    canvas = Image.new("RGBA", (ICON_HEIGHT, height), (0, 0, 0, 0))
    canvas.alpha_composite(small, (0, 0))
    return canvas, height


def text_atlas(up):
    """이름용 글꼴: 직접 그린 작은 글씨를 줄마다 여백을 붙여 만든다. 글자 폭은 모두 같게."""
    from PIL import ImageFont
    font = ImageFont.load_default(size=9)
    cell_w, height = 8, 7 + up - 8
    cell_h = height
    assert cell_h <= MAX_GLYPH
    atlas = Image.new("RGBA", (cell_w * 16, cell_h * len(TEXT_CHARS)), (0, 0, 0, 0))
    d = ImageDraw.Draw(atlas)
    for r, row in enumerate(TEXT_CHARS):
        for c, ch in enumerate(row):
            if ch == "\u0000":
                continue
            x, y = c * cell_w, r * cell_h
            glyph = Image.new("L", (cell_w * 2, 16), 0)
            ImageDraw.Draw(glyph).text((0, -1), ch, fill=255, font=font)
            glyph = glyph.point(lambda v: 255 if v > 110 else 0).crop((0, 0, cell_w - 2, 9))
            atlas.paste((255, 255, 255, 255), (x, y), glyph)
            atlas.putpixel((x + TEXT_ADVANCE - 2, y), (255, 255, 255, 1))   # 폭 고정용 점
    return atlas, height


if __name__ == "__main__":
    rows = SURVIVOR_ROW_UP + [GEN_ROW_UP]
    providers = [{"type": "space", "advances": {
        **{chr(SPACE_POS + k): 2 ** k for k in range(10)},
        **{chr(SPACE_NEG + k): -(2 ** k) for k in range(10)},
    }}]
    for name in ICONS:
        save(icon(name), BD / "textures" / "font" / "hud" / f"{name}.png")
    for r, up in enumerate(rows):
        for i, name in enumerate(ICONS):
            img, height = padded(icon(name), up)
            save(img, BD / "textures" / "font" / "hud" / f"row{r}" / f"{name}.png")
            providers.append(bitmap(f"blockdead:font/hud/row{r}/{name}.png", ICON_BASE + r * 16 + i, height, height))
        atlas, height = text_atlas(up)
        save(atlas, BD / "textures" / "font" / "hud" / f"row{r}" / "text.png")
        write(BD / "font" / f"hud_text{r}.json", {"providers": [
            {"type": "bitmap", "file": f"blockdead:font/hud/row{r}/text.png", "ascent": height, "height": height,
             "chars": TEXT_CHARS}]})
    write(BD / "font" / "hud.json", {"providers": providers})
    for prov in providers[1:]:
        assert prov["ascent"] <= prov["height"], prov
    # 원작에 없는 하트, 배고픔, 경험치 막대를 숨긴다 (리소스팩이 켜져 있을 때만).
    hidden = ["heart/container", "heart/container_blinking", "heart/full", "heart/full_blinking", "heart/half",
              "heart/half_blinking", "heart/hardcore_full", "heart/hardcore_half", "heart/hardcore_full_blinking",
              "heart/hardcore_half_blinking", "heart/absorbing_full", "heart/absorbing_half",
              "food_empty", "food_full", "food_half", "food_empty_hunger", "food_full_hunger", "food_half_hunger",
              "experience_bar_background", "experience_bar_progress", "armor_empty", "armor_full", "armor_half"]
    for name in hidden:
        save(Image.new("RGBA", (9, 9), (0, 0, 0, 0)), ROOT / "minecraft" / "textures" / "gui" / "sprites" / "hud" / f"{name}.png")
    bar = []
    for kind, char in BAR.items():
        img = bar_glyph(kind)
        save(img, BD / "textures" / "font" / "bar" / f"{kind}.png")
        small = kind in ("fill", "empty")
        bar.append(bitmap(f"blockdead:font/bar/{kind}.png", char, 5 if small else 8, 6 if small else 11))
    write(BD / "font" / "bar.json", {"providers": bar})
    for part in ("white_background", "white_progress"):
        save(Image.new("RGBA", (182, 5), (0, 0, 0, 0)), ROOT / "minecraft" / "textures" / "gui" / "sprites" / "boss_bar" / f"{part}.png")
    # 글씨 확인용
    atlas, _ = text_atlas(10)
    atlas.crop((0, 0, 128, 6 * 9)).resize((512, 216), Image.NEAREST).save("/tmp/hud_font.png")
    print("ok", len(providers))
