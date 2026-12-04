"""전기톱 손 모델 (왼손). 시동/돌진 중에는 떨리는 프레임을 번갈아 보여 준다.

    python3 tools/make_saw_model.py
"""
import json
import pathlib

import numpy as np
from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead"
rng = np.random.default_rng(5)

COLORS = {
    "saw_body": (150, 34, 26),
    "saw_dark": (28, 28, 30),
    "saw_grip": (70, 70, 74),
    "saw_bar": (150, 152, 156),
    "saw_chain": (60, 58, 56),
}


def textures():
    for name, rgb in COLORS.items():
        base = np.array(rgb, dtype=float)
        img = base + rng.normal(0, 9, (16, 16, 1))
        if name == "saw_body":
            img[::5] *= 0.8  # 녹 줄무늬
            img += rng.normal(0, 14, (16, 16, 1)) * (rng.random((16, 16, 1)) < 0.15)
        if name == "saw_chain":
            img[:, ::2] *= 1.5  # 톱니
        Image.fromarray(img.clip(0, 255).astype(np.uint8)).save(ROOT / "textures" / "item" / f"{name}.png")


def el(a, b, tex):
    return {"from": a, "to": b, "faces": {f: {"texture": f"#{tex}"} for f in
                                          ("north", "south", "east", "west", "up", "down")}}


ELEMENTS = [
    el([4, 0, 10], [12, 7, 22], "saw_body"),
    el([7, 7, 12], [9, 10, 13], "saw_dark"),
    el([7, 7, 19], [9, 10, 20], "saw_dark"),
    el([7, 9, 12], [9, 11, 20], "saw_dark"),
    el([3, 2, 9], [13, 3, 10], "saw_grip"),
    el([3, 3, 9], [4, 9, 10], "saw_grip"),
    el([12, 3, 9], [13, 9, 10], "saw_grip"),
    el([3, 8, 9], [13, 9, 10], "saw_grip"),
    el([6.8, 0.6, -16], [9.2, 5.4, 10], "saw_chain"),
    el([12, 4, 16], [13.5, 6, 18], "saw_dark"),
    el([4.5, 7, 20], [6.5, 8.5, 22], "saw_dark"),
]

# 오른손 기준으로 맞춘 1인칭 변환. 왼손은 Y, Z 회전을 뒤집는다.
FP = {"rotation": [4, -16, 6], "translation": [-0.5, 2.5, -2.5], "scale": [0.58, 0.58, 0.58]}
TP = {"rotation": [0, 180, 0], "translation": [0, 1, -3], "scale": [0.7, 0.7, 0.7]}


def mirror(d):
    r = d["rotation"]
    return {"rotation": [r[0], -r[1], -r[2]], "translation": d["translation"], "scale": d["scale"]}


def shaken(d, dx, dy):
    t = d["translation"]
    return {"rotation": d["rotation"], "translation": [round(t[0] + dx, 2), round(t[1] + dy, 2), t[2]], "scale": d["scale"]}


def write(name, fp):
    data = {
        "textures": {k: f"blockdead:item/{k}" for k in COLORS} | {"particle": "blockdead:item/saw_body"},
        "elements": ELEMENTS,
        "display": {"firstperson_righthand": fp, "firstperson_lefthand": mirror(fp),
                    "thirdperson_righthand": TP, "thirdperson_lefthand": mirror(TP),
                    "gui": {"rotation": [30, 135, 0], "scale": [0.4, 0.4, 0.4]}},
    }
    (ROOT / "models" / "item" / f"{name}.json").write_text(json.dumps(data, indent=1) + "\n", encoding="utf-8")


def ref(name):
    return {"type": "minecraft:model", "model": f"blockdead:item/{name}"}


if __name__ == "__main__":
    textures()
    write("killer_saw", FP)
    shakes = [(0.25, 0.15), (-0.2, -0.1), (0.15, -0.2), (-0.1, 0.2)]
    entries = []
    for i, (dx, dy) in enumerate(shakes):
        write(f"killer_saw_rev_{i}", shaken(FP, dx, dy))
        entries.append({"threshold": i, "model": ref(f"killer_saw_rev_{i}")})
    item = {"model": {"type": "minecraft:condition", "property": "minecraft:using_item",
                      "on_true": {"type": "minecraft:range_dispatch", "property": "minecraft:use_cycle", "period": 4,
                                  "entries": entries, "fallback": ref("killer_saw")},
                      "on_false": ref("killer_saw")}}
    (ROOT / "items" / "killer_saw.json").write_text(json.dumps(item, indent=1) + "\n", encoding="utf-8")
    print("ok")
