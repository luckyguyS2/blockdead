"""살인마 외형: 가면(머리에 쓰는 3D 아이템 모델)과 작업복(장비 텍스처).

    python3 tools/make_outfit.py

작업복은 마인크래프트 갑옷과 같은 64x32 배치 (머리 0,0 / 몸통 16,16 / 팔 40,16 / 다리 0,16).
"""
import json
import pathlib
import random

from PIL import Image, ImageDraw

BD = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead"
rnd = random.Random(42)


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=1) + "\n", encoding="utf-8")


def fill_noise(img, box, base, spread):
    x0, y0, x1, y1 = box
    px = img.load()
    for y in range(y0, y1):
        for x in range(x0, x1):
            k = rnd.uniform(-spread, spread)
            px[x, y] = tuple(max(0, min(255, int(c + k))) for c in base) + (255,)


def blood(img, box, count, big=False):
    x0, y0, x1, y1 = box
    px = img.load()
    for _ in range(count):
        x, y = rnd.randrange(x0, x1), rnd.randrange(y0, y1)
        for i in range(rnd.randint(1, 6 if big else 3)):
            yy = y + i
            if yy < y1:
                px[x, yy] = (rnd.randint(90, 130), 8, 8, 255)
        if big and x + 1 < x1:
            px[x + 1, y] = (110, 10, 10, 255)


def coveralls():
    """몸통, 팔, 다리 + 장화. 해진 갈색 작업복에 피."""
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    fill_noise(img, (16, 16, 40, 32), (66, 54, 42), 9)        # 몸통
    fill_noise(img, (40, 16, 56, 32), (60, 50, 40), 9)        # 팔
    fill_noise(img, (0, 16, 16, 32), (52, 44, 36), 8)         # 다리
    fill_noise(img, (0, 28, 16, 32), (24, 20, 18), 5)         # 장화
    d.rectangle([20, 20, 27, 22], fill=(40, 32, 26, 255))     # 가슴 주머니
    d.line([(16, 26), (40, 26)], fill=(34, 26, 20, 255))      # 허리띠
    d.line([(24, 20), (24, 32)], fill=(44, 36, 28, 255))      # 지퍼
    d.line([(40, 27), (56, 27)], fill=(30, 24, 20, 255))      # 소매 끝
    blood(img, (16, 18, 40, 32), 9, big=True)
    blood(img, (40, 22, 56, 32), 6, big=True)
    blood(img, (0, 18, 16, 28), 4)
    return img


def legs():
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    fill_noise(img, (0, 16, 16, 32), (52, 44, 36), 8)
    fill_noise(img, (16, 16, 40, 32), (48, 40, 32), 6)        # 허리 부분
    blood(img, (0, 16, 16, 30), 8)
    return img


def mask_texture():
    """하얗게 금 간 가면: 눈구멍, 금, 피."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    fill_noise(img, (0, 0, 16, 16), (226, 220, 206), 10)
    d = ImageDraw.Draw(img)
    d.rectangle([3, 5, 6, 7], fill=(10, 8, 8, 255))           # 눈
    d.rectangle([9, 5, 12, 7], fill=(10, 8, 8, 255))
    d.line([(7, 10), (8, 10)], fill=(60, 50, 46, 255))        # 코
    for x in (4, 6, 8, 10, 11):                               # 입 숨구멍
        d.point((x, 13), fill=(30, 26, 24, 255))
    d.line([(12, 0), (10, 4), (11, 6)], fill=(120, 110, 100, 255))   # 금
    d.line([(2, 15), (4, 11)], fill=(120, 110, 100, 255))
    blood(img, (0, 9, 16, 16), 3)
    blood(img, (9, 0, 16, 5), 3)
    return img


def strap_texture():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    fill_noise(img, (0, 0, 16, 16), (40, 30, 24), 8)
    return img


def el(frm, to, tex):
    (x1, y1, z1), (x2, y2, z2) = frm, to
    sx, sy, sz = x2 - x1, y2 - y1, z2 - z1
    sizes = {"north": (sx, sy), "south": (sx, sy), "east": (sz, sy), "west": (sz, sy), "up": (sx, sz), "down": (sx, sz)}
    faces = {}
    for k, (w, h) in sizes.items():
        if k == "north" and tex == "mask":
            uv = [0, 0, 16, 16]                               # 얼굴 앞면은 텍스처 전체
        else:
            uv = [0, 0, min(16, max(0.5, w)), min(16, max(0.5, h))]
        faces[k] = {"uv": uv, "texture": "#" + tex}
    return {"from": frm, "to": to, "faces": faces}


if __name__ == "__main__":
    tex = BD / "textures"
    (tex / "entity" / "equipment" / "humanoid").mkdir(parents=True, exist_ok=True)
    (tex / "entity" / "equipment" / "humanoid_leggings").mkdir(parents=True, exist_ok=True)
    coveralls().save(tex / "entity" / "equipment" / "humanoid" / "killer.png")
    legs().save(tex / "entity" / "equipment" / "humanoid_leggings" / "killer.png")
    write(BD / "equipment" / "killer.json", {"layers": {
        "humanoid": [{"texture": "blockdead:killer"}],
        "humanoid_leggings": [{"texture": "blockdead:killer"}],
    }})
    (tex / "item").mkdir(parents=True, exist_ok=True)
    mask_texture().save(tex / "item" / "killer_mask.png")
    strap_texture().save(tex / "item" / "killer_strap.png")
    # 머리(16칸 정육면체 기준)의 앞(북쪽)에 붙는 가면판과 뒤로 두르는 끈
    write(BD / "models" / "item" / "killer_mask.json", {
        "textures": {"mask": "blockdead:item/killer_mask", "strap": "blockdead:item/killer_strap",
                     "particle": "blockdead:item/killer_mask"},
        "elements": [
            el([0.5, 0.5, -1.2], [15.5, 16.2, -0.2], "mask"),          # 가면판
            el([-0.4, 9, -0.6], [0, 11, 16.4], "strap"),             # 왼쪽 끈
            el([16, 9, -0.6], [16.4, 11, 16.4], "strap"),            # 오른쪽 끈
            el([-0.4, 9, 16], [16.4, 11, 16.4], "strap"),            # 뒤 끈
        ],
        "display": {"head": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
                    "gui": {"rotation": [0, 180, 0], "scale": [0.7, 0.7, 0.7]}},
    })
    write(BD / "items" / "killer_mask.json", {"model": {"type": "minecraft:model", "model": "blockdead:item/killer_mask"}})
    # 미리보기
    prev = Image.new("RGBA", (64 * 6, 32 * 6), (50, 60, 80, 255))
    prev.alpha_composite(coveralls().resize((64 * 6, 32 * 6), Image.NEAREST))
    m = Image.new("RGBA", (96, 96), (50, 60, 80, 255)); m.alpha_composite(mask_texture().resize((96, 96), Image.NEAREST))
    out = Image.new("RGBA", (64 * 6 + 110, 32 * 6), (30, 30, 36, 255))
    out.paste(prev, (0, 0)); out.paste(m, (64 * 6 + 8, 40))
    out.save("/tmp/outfit.png")
    print("ok")
