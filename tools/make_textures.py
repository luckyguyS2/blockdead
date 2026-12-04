"""발전기용 텍스처(32x32)를 절차적으로 그린다.

    python3 tools/make_textures.py
"""
import pathlib
import random

from PIL import Image, ImageDraw

OUT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead" / "textures" / "block"
N = 32


def noise(base, spread, seed):
    rnd = random.Random(seed)
    img = Image.new("RGBA", (N, N))
    px = img.load()
    for y in range(N):
        for x in range(N):
            k = rnd.uniform(-spread, spread)
            px[x, y] = tuple(max(0, min(255, int(c + k))) for c in base) + (255,)
    return img


def blotches(img, colors, count, size, seed):
    rnd = random.Random(seed)
    d = ImageDraw.Draw(img)
    for _ in range(count):
        x, y = rnd.randrange(N), rnd.randrange(N)
        r = rnd.randint(1, size)
        c = rnd.choice(colors)
        d.ellipse([x - r, y - r, x + r, y + r], fill=c + (rnd.randint(120, 230),))
    return img


def frame(img, color, width=1):
    d = ImageDraw.Draw(img)
    for i in range(width):
        d.rectangle([i, i, N - 1 - i, N - 1 - i], outline=color + (255,))
    return img


def rivets(img, step=10):
    d = ImageDraw.Draw(img)
    for x in range(3, N, step):
        for y in (3, N - 4):
            d.point((x, y), fill=(60, 40, 30, 255))
            d.point((x, y - 1), fill=(190, 150, 120, 255))
    return img


def streaks(img, color, count, seed):
    """위에서 흘러내린 녹 자국."""
    rnd = random.Random(seed)
    px = img.load()
    for _ in range(count):
        x, y = rnd.randrange(N), rnd.randrange(N // 2)
        length = rnd.randint(4, 14)
        for i in range(length):
            if y + i >= N:
                break
            a = 1 - i / length
            r, g, b, _ = px[x, y + i]
            px[x, y + i] = (int(r + (color[0] - r) * a * 0.7), int(g + (color[1] - g) * a * 0.7),
                            int(b + (color[2] - b) * a * 0.7), 255)
    return img


def speckle(img, colors, density, seed):
    rnd = random.Random(seed)
    px = img.load()
    for y in range(N):
        for x in range(N):
            if rnd.random() < density:
                px[x, y] = rnd.choice(colors) + (255,)
    return img


def rust_paint():
    img = noise((122, 48, 36), 10, 1)                         # 바랜 빨간 페인트
    speckle(img, [(98, 52, 30), (84, 44, 28), (140, 70, 40)], 0.18, 2)
    streaks(img, (92, 50, 28), 10, 3)
    frame(img, (66, 32, 24))
    return rivets(img)


def engine_side():
    img = rust_paint()
    d = ImageDraw.Draw(img)
    for y in range(7, 26, 4):                                 # 통풍구
        d.rectangle([5, y, 26, y + 1], fill=(28, 22, 20, 255))
        d.line([5, y + 2, 26, y + 2], fill=(150, 90, 60, 255))
    return img


def dark_steel():
    img = noise((58, 60, 64), 8, 4)
    rnd = random.Random(5)
    d = ImageDraw.Draw(img)
    for _ in range(14):                                       # 긁힌 자국
        x, y = rnd.randrange(N), rnd.randrange(N)
        d.line([x, y, x + rnd.randint(2, 6), y + rnd.randint(-1, 1)], fill=(96, 98, 102, 255))
    speckle(img, [(88, 56, 36), (74, 50, 34)], 0.05, 6)
    return frame(img, (34, 35, 38))


def chrome():
    img = Image.new("RGBA", (N, N))
    px = img.load()
    for y in range(N):
        for x in range(N):
            t = abs(x - N * 0.35) / N
            v = int(235 - t * 160)
            px[x, y] = (v, v, min(255, v + 8), 255)
    return speckle(img, [(150, 120, 90)], 0.02, 7)


def wood():
    img = noise((122, 88, 52), 10, 8)
    d = ImageDraw.Draw(img)
    rnd = random.Random(9)
    for y in range(0, N, 8):                                  # 널빤지
        d.line([0, y, N, y], fill=(62, 42, 24, 255))
        for _ in range(3):
            gy = y + rnd.randint(2, 6)
            d.line([rnd.randint(0, 10), gy, rnd.randint(20, 31), gy], fill=(100, 70, 40, 255))
        d.point((rnd.randint(4, 28), y + 4), fill=(40, 30, 20, 255))
    return img


def fuel_tank():
    img = noise((150, 34, 30), 8, 10)
    d = ImageDraw.Draw(img)
    d.rectangle([0, 4, N, 7], fill=(205, 90, 80, 255))        # 반사광
    speckle(img, [(110, 50, 30), (96, 44, 28)], 0.1, 11)
    streaks(img, (100, 52, 30), 6, 12)
    return frame(img, (80, 20, 18))


def bulb(on):
    img = Image.new("RGBA", (N, N), (40, 36, 30, 255) if not on else (255, 220, 140, 255))
    d = ImageDraw.Draw(img)
    if on:
        d.ellipse([6, 6, 25, 25], fill=(255, 250, 225, 255))
        d.ellipse([11, 11, 20, 20], fill=(255, 255, 255, 255))
    else:
        d.ellipse([6, 6, 25, 25], fill=(120, 110, 80, 255))
        d.arc([9, 9, 22, 22], 200, 320, fill=(200, 190, 150, 255), width=2)
    return img


def control_panel():
    img = dark_steel()
    d = ImageDraw.Draw(img)
    d.rectangle([5, 5, 26, 14], fill=(20, 20, 22, 255))
    for i, c in enumerate([(200, 40, 30), (230, 190, 40), (60, 170, 60)]):
        d.ellipse([7 + i * 7, 7, 11 + i * 7, 11], fill=c + (255,))
    d.rectangle([12, 18, 19, 27], fill=(150, 150, 155, 255))  # 스위치
    d.rectangle([14, 16, 17, 22], fill=(200, 40, 30, 255))
    return img


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    textures = {
        "rust_paint": rust_paint(), "engine_side": engine_side(), "dark_steel": dark_steel(),
        "chrome": chrome(), "wood": wood(), "fuel_tank": fuel_tank(),
        "bulb_off": bulb(False), "bulb_on": bulb(True), "control_panel": control_panel(),
    }
    for name, img in textures.items():
        img.save(OUT / f"{name}.png")
    sheet = Image.new("RGBA", (N * len(textures), N))
    for i, img in enumerate(textures.values()):
        sheet.paste(img, (i * N, 0))
    sheet.resize((sheet.width * 4, sheet.height * 4), Image.NEAREST).save("/tmp/textures.png")
    print("ok", list(textures))
