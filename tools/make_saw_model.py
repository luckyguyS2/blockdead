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
    """면마다 uv 를 0..16 안으로 직접 정한다. 자동 uv 는 좌표가 16 을 넘으면 옆 텍스처를 읽어 빨갛게 보인다."""
    sx, sy, sz = (min(16, abs(b[i] - a[i])) for i in range(3))
    uv = {"north": [0, 0, sx, sy], "south": [0, 0, sx, sy], "east": [0, 0, sz, sy], "west": [0, 0, sz, sy],
          "up": [0, 0, sx, sz], "down": [0, 0, sx, sz]}
    return {"from": a, "to": b, "faces": {f: {"texture": f"#{tex}", "uv": [round(v, 3) for v in uv[f]]}
                                          for f in uv}}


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
    parts.append(chain([7, 0.6, -16], [9, 5.4, -15], spin))
    return parts


# ------------------------------------------------------------------ 1인칭: 두 손으로 잡은 전기톱
# 표시 변환은 0 으로 두고 (손 모델과 같은 방식) 카메라 앞 공간에 직접 놓는다.
# 몸통은 화면 왼쪽 아래, 톱날은 오른쪽 위로 기울어진다 (z 축 22.5도).
TILT = 22.5
PIVOT = [-4, 0, 3]


def tilted(e):
    e = dict(e)
    e["rotation"] = {"origin": PIVOT, "axis": "z", "angle": TILT}
    return e


def fp_saw(spin):
    """톱날이 +x 쪽. 몸통 x -14..-2."""
    parts = [
        el([-14, -4, 0], [-2, 3, 7], "saw_body"),
        el([-12, 3, 3], [-11, 5.5, 4], "saw_dark"),
        el([-6, 3, 3], [-5, 5.5, 4], "saw_dark"),
        el([-12, 5, 3], [-5, 6, 4], "saw_dark"),                 # 뒤 손잡이
        el([-2.5, -4.5, -1], [-1.5, 6, 0], "saw_grip"),          # 앞 손잡이 고리
        el([-2.5, -4.5, 7], [-1.5, 6, 8], "saw_grip"),
        el([-2.5, 5, -1], [-1.5, 6, 8], "saw_grip"),
        el([-14, 0, 7], [-10, 2.5, 8.2], "saw_dark"),             # 머플러
        el([-9, 3, 1], [-7.5, 3.8, 2.5], "saw_cap"),
        el([-2, -1.2, 2.6], [28, 1.8, 4.4], "saw_bar"),
    ]
    su, sv = ("saw_spin_u", "saw_spin_v") if spin else ("saw_chain_u", "saw_chain_v")
    for x1, x2 in ((-2, 13), (13, 28)):
        for y1, y2 in ((1.6, 2.4), (-2.0, -1.2)):
            parts.append({"from": [x1, y1, 2.4], "to": [x2, y2, 4.6], "faces": {
                "north": {"texture": f"#{su}", "uv": [0, 0, x2 - x1, y2 - y1]},
                "south": {"texture": f"#{su}", "uv": [0, 0, x2 - x1, y2 - y1]},
                "up": {"texture": f"#{sv}", "uv": [0, 0, x2 - x1, 2.2]},
                "down": {"texture": f"#{sv}", "uv": [0, 0, x2 - x1, 2.2]},
                "east": {"texture": f"#{su}", "uv": [0, 0, 2.2, 0.8]},
                "west": {"texture": f"#{su}", "uv": [0, 0, 2.2, 0.8]}}})
    parts.append(chain([28, -2.0, 2.4], [29.5, 2.4, 4.6], spin))
    return [tilted(e) for e in parts]


def fp_arm(hand_x, hand_y, hand_z):
    """손끝이 (hand_x, hand_y, hand_z) 를 잡는 팔. 화면 아래에서 앞으로 뻗는다 (x 축 기울기)."""
    w = 4
    x = hand_x - w / 2
    rot = {"origin": [hand_x, hand_y, hand_z + 2], "axis": "x", "angle": 45}
    return [
        {**el([x - 0.4, hand_y - 2.4, hand_z - 0.5], [x + w + 0.4, hand_y + 1.6, hand_z + 4], "glove"), "rotation": rot},
        {**el([x - 0.6, hand_y - 2.6, hand_z + 4], [x + w + 0.6, hand_y + 1.8, hand_z + 5.5], "cuff"), "rotation": rot},
        {**el([x - 0.5, hand_y - 2.5, hand_z + 5.5], [x + w + 0.5, hand_y + 1.7, hand_z + 14], "killer_sleeve"), "rotation": rot},
        {**el([x - 0.5, hand_y - 2.5, hand_z + 14], [x + w + 0.5, hand_y + 1.7, hand_z + 22], "killer_sleeve"), "rotation": rot},
    ]


def rot_point(p):
    a = np.radians(TILT)
    x, y = p[0] - PIVOT[0], p[1] - PIVOT[1]
    return [PIVOT[0] + x * np.cos(a) - y * np.sin(a), PIVOT[1] + x * np.sin(a) + y * np.cos(a), p[2]]


OFFSET = [0, 9, -12]
VIEW_X = -6  # 왼쪽으로 옮기기는 좌표 범위 때문에 표시 변환으로 한다


def shifted(e):
    e = json.loads(json.dumps(e))
    e["from"] = [round(a + b, 3) for a, b in zip(e["from"], OFFSET)]
    e["to"] = [round(a + b, 3) for a, b in zip(e["to"], OFFSET)]
    if "rotation" in e:
        e["rotation"]["origin"] = [round(a + b, 3) for a, b in zip(e["rotation"]["origin"], OFFSET)]
    return e


def fp_elements(spin):
    rear = rot_point([-8.5, 5.5, 3.5])   # 뒤 손잡이 (왼손)
    front = rot_point([-2, 2, 3.5])      # 앞 손잡이 (오른손)
    parts = fp_saw(spin) + fp_arm(rear[0], rear[1], 5.5) + fp_arm(front[0] + 2, front[1] - 1, 8)
    return [shifted(e) for e in parts]


ZERO = {"rotation": [0, 0, 0], "translation": [VIEW_X, 0, 0], "scale": [1, 1, 1]}

# ------------------------------------------------------------------ 3인칭: 손에 든 칼과 같은 잡는 법에서 계산
# 바닐라 칼(handheld)은 그림의 대각선 (1,1,0) 이 날 방향이고, 3인칭 오른손 변환은 회전 (0,-90,55), 이동 (0,4,0.5).
# 우리 톱날(-z 방향)이 그 대각선으로, 톱의 위(+y)가 그림 평면의 (-1,1,0) 으로 가도록 한 번 더 돌려 합친다.


def rot_xyz(rx, ry, rz):
    def m(axis, deg):
        a = np.radians(deg)
        c, s_ = np.cos(a), np.sin(a)
        if axis == "x":
            return np.array([[1, 0, 0], [0, c, -s_], [0, s_, c]])
        if axis == "y":
            return np.array([[c, 0, s_], [0, 1, 0], [-s_, 0, c]])
        return np.array([[c, -s_, 0], [s_, c, 0], [0, 0, 1]])
    return m("x", rx) @ m("y", ry) @ m("z", rz)


def to_xyz(r):
    """R = Rx Ry Rz 를 각도로."""
    ry = np.degrees(np.arcsin(np.clip(r[0, 2], -1, 1)))
    rx = np.degrees(np.arctan2(-r[1, 2], r[2, 2]))
    rz = np.degrees(np.arctan2(-r[0, 1], r[0, 0]))
    return [round(rx, 1), round(ry, 1), round(rz, 1)]


def third_person():
    d = np.array([1, 1, 0]) / np.sqrt(2)        # 칼날 방향
    up = np.array([-1, 1, 0]) / np.sqrt(2)      # 그림 평면 안의 수직
    side = np.cross(d, up)
    # 톱의 축: 톱날 -z, 위 +y, 옆 x  →  d, up, side
    src = np.array([[0, 0, -1], [0, 1, 0], [1, 0, 0]], dtype=float).T
    dst = np.array([d, up, np.cross(d, up) * 1.0]).T
    # 손으로 쓰는 좌표계가 맞도록 옆 방향 부호를 맞춘다
    if np.linalg.det(dst @ np.linalg.inv(src)) < 0:
        dst[:, 2] *= -1
    r0 = dst @ np.linalg.inv(src)
    handheld = rot_xyz(0, -90, 55)
    total = handheld @ r0
    scale = 0.55
    # 잡는 곳: 칼 손잡이(그림 (3,3)) 자리에 톱의 뒤 손잡이(8, 9, 16)가 오도록 이동을 맞춘다
    grip_sword = np.array([3 - 8, 3 - 8, 0]) * 0.85
    grip_saw = (np.array([8, 9, 16]) - 8) * scale
    shift = handheld @ grip_sword - total @ grip_saw
    translation = np.array([0, 4, 0.5]) + shift
    return {"rotation": to_xyz(total), "translation": [round(v, 2) for v in translation], "scale": [scale] * 3}


TP = third_person()


def mirror(d):
    r = d["rotation"]
    return {"rotation": [r[0], -r[1], -r[2]], "translation": [-d["translation"][0]] + d["translation"][1:],
            "scale": d["scale"]}


def write_model(name, data):
    (ROOT / "models" / "item" / f"{name}.json").write_text(json.dumps(data, indent=1) + "\n", encoding="utf-8")


def textures_map():
    return {k: f"blockdead:item/{k}" for k in TEXTURES + ["glove", "cuff", "killer_sleeve"]} | {
        "particle": "blockdead:item/saw_body"}


def ref(name):
    return {"type": "minecraft:model", "model": f"blockdead:item/{name}"}


if __name__ == "__main__":
    textures()
    # 1인칭 (두 손), 멈춤 + 떨림 4장
    write_model("killer_saw", {"textures": textures_map(), "elements": fp_elements(False),
                               "display": {"firstperson_righthand": ZERO, "firstperson_lefthand": ZERO}})
    shakes = [(0.3, 0.2), (-0.25, -0.1), (0.2, -0.25), (-0.15, 0.25)]
    entries = []
    for i, (dx, dy) in enumerate(shakes):
        shake = {"rotation": [0, 0, 0], "translation": [VIEW_X + dx, dy, 0], "scale": [1, 1, 1]}
        write_model(f"killer_saw_rev_{i}", {"textures": textures_map(), "elements": fp_elements(True),
                                            "display": {"firstperson_righthand": shake, "firstperson_lefthand": shake}})
        entries.append({"threshold": i, "model": ref(f"killer_saw_rev_{i}")})
    # 3인칭과 다른 곳: 톱만
    write_model("killer_saw_held", {"textures": textures_map(), "elements": elements(False),
                                    "display": {"thirdperson_righthand": TP, "thirdperson_lefthand": mirror(TP),
                                                "gui": {"rotation": [30, 135, 0], "scale": [0.4, 0.4, 0.4]},
                                                "ground": {"scale": [0.5, 0.5, 0.5]}}})
    first_person = {"type": "minecraft:condition", "property": "minecraft:using_item",
                    "on_true": {"type": "minecraft:range_dispatch", "property": "minecraft:use_cycle", "period": 4,
                                "entries": entries, "fallback": ref("killer_saw")},
                    "on_false": ref("killer_saw")}
    item = {"model": {"type": "minecraft:select", "property": "minecraft:display_context",
                      "cases": [{"when": ["firstperson_righthand", "firstperson_lefthand"], "model": first_person}],
                      "fallback": ref("killer_saw_held")}}
    (ROOT / "items" / "killer_saw.json").write_text(json.dumps(item, indent=1) + "\n", encoding="utf-8")
    print("3인칭 변환:", TP)
