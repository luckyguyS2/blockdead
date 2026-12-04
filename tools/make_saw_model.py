"""전기톱 손 모델 (왼손). 시동/돌진 중에는 떨리는 프레임을 번갈아 보여 준다.

    python3 tools/make_saw_model.py
"""
import json
import pathlib

import numpy as np
from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead"
rng = np.random.default_rng(5)

TEXTURES = ["saw_body", "saw_dark", "saw_grip", "saw_cap", "saw_bar", "saw_chain_u", "saw_chain_v",
            "saw_spin_u", "saw_spin_v"]


def noisy(rgb, spread=9):
    return np.array(rgb, dtype=float) + rng.normal(0, spread, (16, 16, 1))


def chain_frame(shift, along_u):
    """톱날: 가장자리를 따라 4칸마다 이빨, shift 만큼 밀려 있다."""
    img = noisy((58, 56, 54), 6)
    for i in range(16):
        pos = (i + shift) % 4
        tooth = (205, 205, 210) if pos == 0 else (150, 150, 155) if pos == 1 else None
        link = (95, 93, 90) if pos in (2, 3) else None
        for d in range(16):
            u, v = (i, d) if along_u else (d, i)
            if tooth:
                img[v, u] = np.array(tooth) + rng.normal(0, 6)
            elif link and 3 <= d <= 12:
                img[v, u] = np.array(link) + rng.normal(0, 6)
    return img


def textures():
    out = ROOT / "textures" / "item"
    body = noisy((150, 34, 26))
    for y in range(2, 14, 3):
        body[y] *= 0.55  # 냉각 핀
    body += rng.normal(0, 14, (16, 16, 1)) * (rng.random((16, 16, 1)) < 0.15)
    for name, img in {"saw_body": body, "saw_dark": noisy((28, 28, 30)), "saw_grip": noisy((70, 70, 74)),
                      "saw_cap": noisy((210, 170, 40), 12)}.items():
        Image.fromarray(img.clip(0, 255).astype(np.uint8)).save(out / f"{name}.png")
    bar = noisy((150, 152, 156), 7)
    bar[[1, 14]] *= 0.7
    for x in (3, 8, 13):
        bar[7:9, x] = (70, 70, 72)  # 리벳
    Image.fromarray(bar.clip(0, 255).astype(np.uint8)).save(out / "saw_bar.png")
    # 멈춘 톱날 / 도는 톱날 (가로로 흐름, 세로로 흐름)
    for along_u, suffix in ((True, "u"), (False, "v")):
        Image.fromarray(chain_frame(0, along_u).clip(0, 255).astype(np.uint8)).save(out / f"saw_chain_{suffix}.png")
        frames = np.concatenate([chain_frame(-k, along_u) for k in range(4)], axis=0)
        Image.fromarray(frames.clip(0, 255).astype(np.uint8)).save(out / f"saw_spin_{suffix}.png")
        (out / f"saw_spin_{suffix}.png.mcmeta").write_text(json.dumps({"animation": {"frametime": 1}}) + "\n")


def el(a, b, tex):
    return {"from": a, "to": b, "faces": {f: {"texture": f"#{tex}"} for f in
                                          ("north", "south", "east", "west", "up", "down")}}


def chain(a, b, spin):
    """톱날 띠. 옆면은 z 를 따라(u), 윗면/아랫면도 z 를 따라(v) 흐른다."""
    su, sv = ("saw_spin_u", "saw_spin_v") if spin else ("saw_chain_u", "saw_chain_v")
    length = b[2] - a[2]
    wide = b[0] - a[0]
    tall = b[1] - a[1]
    side = {"texture": f"#{su}", "uv": [0, 0, length, tall]}
    flat = {"texture": f"#{sv}", "uv": [0, 0, wide, length]}
    end = {"texture": f"#{su}", "uv": [0, 0, wide, tall]}
    return {"from": a, "to": b, "faces": {"east": side, "west": side, "up": flat, "down": flat,
                                          "north": end, "south": end}}


def elements(spin):
    parts = [
        el([4, 0, 10], [12, 7, 21], "saw_body"),
        el([7.4, 7, 12.5], [8.6, 9, 13.5], "saw_dark"),
        el([7.4, 7, 18], [8.6, 9, 19], "saw_dark"),
        el([7.4, 8.6, 12.5], [8.6, 9.6, 19], "saw_dark"),
        el([3, 2, 9], [13, 3, 10], "saw_grip"),
        el([3, 3, 9], [4, 9, 10], "saw_grip"),
        el([12, 3, 9], [13, 9, 10], "saw_grip"),
        el([3, 8, 9], [13, 9, 10], "saw_grip"),
        el([12, 1, 11], [13.2, 4, 15], "saw_dark"),
        el([5, 7, 19], [6.5, 7.8, 20.5], "saw_cap"),
        el([12, 4.5, 17], [13.5, 6, 18.5], "saw_dark"),
        el([7.25, 1.3, -15], [8.75, 4.7, 10], "saw_bar"),
    ]
    for z1, z2 in ((-15, -2), (-2, 10)):
        parts.append(chain([7, 4.6, z1], [9, 5.4, z2], spin))
        parts.append(chain([7, 0.6, z1], [9, 1.4, z2], spin))
    parts.append(chain([7, 0.6, -16.4], [9, 5.4, -15], spin))
    return parts


# 오른손 기준으로 맞춘 1인칭 변환. 왼손은 Y, Z 회전을 뒤집는다.
FP = {"rotation": [6, -18, 6], "translation": [-1, 3.5, -2], "scale": [0.72, 0.72, 0.72]}
TP = {"rotation": [0, 180, 0], "translation": [0, 1, -3], "scale": [0.7, 0.7, 0.7]}


def mirror(d):
    r = d["rotation"]
    return {"rotation": [r[0], -r[1], -r[2]], "translation": d["translation"], "scale": d["scale"]}


def shaken(d, dx, dy):
    t = d["translation"]
    return {"rotation": d["rotation"], "translation": [round(t[0] + dx, 2), round(t[1] + dy, 2), t[2]], "scale": d["scale"]}


def write(name, fp, spin=False):
    data = {
        "textures": {k: f"blockdead:item/{k}" for k in TEXTURES} | {"particle": "blockdead:item/saw_body"},
        "elements": elements(spin),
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
        write(f"killer_saw_rev_{i}", shaken(FP, dx, dy), spin=True)
        entries.append({"threshold": i, "model": ref(f"killer_saw_rev_{i}")})
    item = {"model": {"type": "minecraft:condition", "property": "minecraft:using_item",
                      "on_true": {"type": "minecraft:range_dispatch", "property": "minecraft:use_cycle", "period": 4,
                                  "entries": entries, "fallback": ref("killer_saw")},
                      "on_false": ref("killer_saw")}}
    (ROOT / "items" / "killer_saw.json").write_text(json.dumps(item, indent=1) + "\n", encoding="utf-8")
    print("ok")
