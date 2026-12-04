"""2차 소품: 토템(일반/저주/부서짐), 상자(닫힘/열림), 해치(닫힘/열림), 아이템 4종 (손전등, 구급상자, 공구상자, 열쇠).

    python3 tools/make_props.py
"""
import json
import pathlib

import numpy as np
from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead"
rng = np.random.default_rng(31)
TEX = ROOT / "textures" / "item"


def noisy(rgb, spread=9):
    return np.array(rgb, dtype=float) + rng.normal(0, spread, (16, 16, 1))


def save(name, img):
    Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)).save(TEX / f"{name}.png")


def textures():
    bone = noisy((205, 196, 170), 10)
    bone[rng.random((16, 16)) < 0.12] *= 0.7
    save("totem_bone", bone)
    skull = noisy((222, 214, 190), 8)
    skull[5:9, 3:7] = (25, 20, 20)
    skull[5:9, 9:13] = (25, 20, 20)
    skull[11:13, 6:10] = (60, 50, 45)
    save("totem_skull", skull)
    stick = noisy((70, 50, 34), 8)
    for x in range(16):
        stick[:, x] *= rng.uniform(0.75, 1.1)
    save("totem_stick", stick)
    stone = noisy((88, 86, 90), 12)
    save("totem_stone", stone)
    candle = noisy((230, 220, 190), 6)
    candle[:3] = (255, 180, 60)
    save("totem_candle", candle)
    crate = noisy((110, 78, 48), 8)
    crate[::5] *= 0.6
    crate[:, [0, 15]] *= 0.55
    save("chest_wood", crate)
    metal = noisy((70, 70, 74), 8)
    metal[[1, 14], 1:15] = (120, 120, 126)
    save("chest_metal", metal)
    plate = noisy((78, 80, 84), 8)
    for i in range(0, 16, 4):
        plate[i, :] *= 0.75
    plate[[2, 13]][:, [2, 13]] = (150, 150, 150)
    save("hatch_plate", plate)
    dark = noisy((8, 8, 12), 3)
    save("hatch_dark", dark)


def box(a, b, tex, rot=None):
    sx, sy, sz = (min(16, abs(b[i] - a[i])) for i in range(3))
    uv = {"north": [0, 0, sx, sy], "south": [0, 0, sx, sy], "east": [0, 0, sz, sy], "west": [0, 0, sz, sy],
          "up": [0, 0, sx, sz], "down": [0, 0, sx, sz]}
    e = {"from": a, "to": b, "faces": {f: {"texture": f"#{tex}", "uv": [round(v, 3) for v in uv[f]]} for f in uv}}
    if rot:
        e["rotation"] = rot
    return e


def write(name, parts, tex):
    data = {"textures": {k: f"blockdead:item/{v}" for k, v in tex.items()} | {"particle": f"blockdead:item/{list(tex.values())[0]}"},
            "elements": parts}
    (ROOT / "models" / "item" / f"{name}.json").write_text(json.dumps(data, indent=1) + "\n", encoding="utf-8")
    (ROOT / "items" / f"{name}.json").write_text(json.dumps(
        {"model": {"type": "minecraft:model", "model": f"blockdead:item/{name}"}}, indent=1) + "\n", encoding="utf-8")


# 블록 한 칸 = 모델 16. 땅은 y=0 (게임에서 블록 가운데 아래쪽에 맞춰 띄운다).
def totem(kind):
    parts = [
        box([2, 0, 3], [7, 2.5, 8], "stone"), box([9, 0, 2], [14, 2, 7], "stone"), box([4, 0, 9], [10, 3, 14], "stone"),
        box([7, 2, 7], [9, 14, 9], "stick", {"origin": [8, 2, 8], "axis": "z", "angle": 22.5}),
        box([7, 2, 7], [9, 14, 9], "stick", {"origin": [8, 2, 8], "axis": "x", "angle": -22.5}),
        box([7.2, 2, 7.2], [8.8, 16, 8.8], "stick"),
        box([3, 11, 7.5], [13, 12, 8.5], "bone"),
        box([5, 6, 7.5], [11, 7, 8.5], "bone", {"origin": [8, 6.5, 8], "axis": "z", "angle": 22.5}),
        box([5.5, 12, 5.5], [10.5, 17, 10.5], "skull"),
        box([6, 11, 5.8], [10, 12, 9], "skull"),
        box([1.5, 2.5, 11], [3, 6, 12.5], "bone"), box([12.5, 2, 3], [14, 5, 4.5], "bone"),
    ]
    if kind == "hex":
        for x, z, h in ((3, 3, 4), (12, 11, 5), (2, 12, 3), (13, 5, 3.5)):
            parts.append(box([x - 0.6, 0, z - 0.6], [x + 0.6, h, z + 0.6], "candle"))
    if kind == "broken":
        parts = parts[:3] + [box([4, 0, 6], [12, 1.5, 9], "bone"), box([6, 0, 4], [10, 3, 8], "skull"),
                             box([3, 0, 9], [13, 1, 10], "stick")]
    return parts


def chest(opened):
    parts = [box([1, 0, 3], [15, 8, 13], "wood"), box([0.8, 0, 2.8], [2, 8.2, 4], "metal"),
             box([14, 0, 2.8], [15.2, 8.2, 4], "metal"), box([0.8, 0, 12], [2, 8.2, 13.2], "metal"),
             box([14, 0, 12], [15.2, 8.2, 13.2], "metal"), box([7, 5, 2.6], [9, 7.5, 3], "metal")]
    if opened:
        parts.append(box([1, 8, 12], [15, 9.5, 22], "wood", {"origin": [8, 8, 13], "axis": "x", "angle": 45}))
        parts.append(box([2, 7, 4], [14, 7.5, 12], "dark"))
    else:
        parts.append(box([1, 8, 3], [15, 10, 13], "wood"))
    return parts


def hatch(opened):
    rim = [box([-4, 0, -4], [20, 0.6, -2], "plate"), box([-4, 0, 18], [20, 0.6, 20], "plate"),
           box([-4, 0, -2], [-2, 0.6, 18], "plate"), box([18, 0, -2], [20, 0.6, 18], "plate")]
    if opened:
        return rim + [box([-2, 0.05, -2], [18, 0.1, 18], "dark"),
                      box([-2, 0, 18], [18, 1.2, 30], "plate", {"origin": [8, 0, 18], "axis": "x", "angle": -22.5})]
    return rim + [box([-2, 0, -2], [18, 0.9, 18], "plate"), box([6, 0.9, 7], [10, 1.4, 9], "metal")]


def item_icons():
    """16x16 손 아이템 그림."""
    def canvas():
        img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
        return img, ImageDraw.Draw(img)

    img, d = canvas()  # 손전등
    d.line([(3, 12), (9, 6)], fill=(60, 60, 66, 255), width=4)
    d.polygon([(8, 4), (12, 2), (14, 4), (12, 8)], fill=(160, 160, 168, 255))
    d.point([(13, 3), (12, 4)], fill=(255, 250, 200, 255))
    img.save(TEX / "flashlight.png")
    img, d = canvas()  # 구급상자
    d.rectangle([2, 4, 13, 13], fill=(200, 40, 40, 255), outline=(120, 20, 20, 255))
    d.rectangle([6, 6, 9, 11], fill=(240, 240, 240, 255))
    d.rectangle([5, 7, 10, 10], fill=(240, 240, 240, 255))
    d.rectangle([6, 2, 9, 4], outline=(90, 90, 90, 255))
    img.save(TEX / "medkit.png")
    img, d = canvas()  # 공구상자
    d.rectangle([1, 6, 14, 13], fill=(200, 160, 40, 255), outline=(110, 85, 20, 255))
    d.rectangle([5, 3, 10, 6], outline=(80, 80, 80, 255))
    d.line([(1, 9), (14, 9)], fill=(110, 85, 20, 255))
    img.save(TEX / "toolbox.png")
    img, d = canvas()  # 열쇠 (부서진 열쇠)
    d.ellipse([1, 1, 7, 7], outline=(210, 190, 120, 255), width=2)
    d.line([(6, 6), (14, 14)], fill=(210, 190, 120, 255), width=2)
    d.line([(11, 11), (9, 13)], fill=(210, 190, 120, 255), width=2)
    d.line([(13, 13), (11, 15)], fill=(210, 190, 120, 255), width=2)
    img.save(TEX / "broken_key.png")
    for name in ("flashlight", "medkit", "toolbox", "broken_key"):
        (ROOT / "models" / "item" / f"{name}.json").write_text(json.dumps(
            {"parent": "minecraft:item/handheld", "textures": {"layer0": f"blockdead:item/{name}"}}, indent=1) + "\n")
        (ROOT / "items" / f"{name}.json").write_text(json.dumps(
            {"model": {"type": "minecraft:model", "model": f"blockdead:item/{name}"}}, indent=1) + "\n")


if __name__ == "__main__":
    textures()
    t = {"stone": "totem_stone", "stick": "totem_stick", "bone": "totem_bone", "skull": "totem_skull",
         "candle": "totem_candle"}
    write("totem", totem("dull"), t)
    write("totem_hex", totem("hex"), t)
    write("totem_broken", totem("broken"), t)
    c = {"wood": "chest_wood", "metal": "chest_metal", "dark": "hatch_dark"}
    write("chest", chest(False), c)
    write("chest_open", chest(True), c)
    h = {"plate": "hatch_plate", "dark": "hatch_dark", "metal": "chest_metal"}
    write("hatch", hatch(False), h)
    write("hatch_open", hatch(True), h)
    item_icons()
    print("ok")
