"""1인칭 손 모델 (시험판): 생존자 작업 손, 살인마 무기.

    python3 tools/make_hands.py

1인칭 좌표: 모델 (8,8,8) 이 화면 오른쪽 아래 손 위치. +X 오른쪽, +Y 위, -Z 앞(화면 안쪽).
우클릭을 누르고 있는 동안(아이템 사용 중) use_cycle 로 프레임이 넘어가 손이 움직인다.
3인칭에서는 생존자 손은 숨기고, 살인마는 무기만 보인다.
"""
import json
import math
import pathlib
import random

from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead"
N = 16

# 위치를 고칠 때는 이 숫자들을 바꾼다.
FIRST_PERSON = {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]}
ARM_TILT = 45            # 팔이 화면 아래에서 위로 올라오는 각도
PERIOD = 20              # 작업 동작 한 바퀴 틱 수 (1초)
FRAMES = 20              # 한 바퀴 프레임 수 (매 틱 한 장)
BASE_Y, BASE_Z = 9, 0  # 손 위치 (클수록 위, 작을수록 화면 안쪽)


def texture(name, base, spread, seed, extra=None):
    rnd = random.Random(seed)
    img = Image.new("RGBA", (N, N))
    px = img.load()
    for y in range(N):
        for x in range(N):
            k = rnd.uniform(-spread, spread)
            px[x, y] = tuple(max(0, min(255, int(c + k))) for c in base) + (255,)
    if extra:
        extra(ImageDraw.Draw(img), rnd)
    path = ROOT / "textures" / "item" / f"{name}.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path)


def textures():
    texture("sleeve", (62, 70, 88), 8, 1, lambda d, r: [d.line([0, y, 15, y], fill=(48, 54, 70, 255)) for y in (3, 9, 14)])
    texture("cuff", (40, 44, 56), 5, 2)
    texture("skin", (198, 150, 118), 6, 3, lambda d, r: d.line([0, 11, 15, 11], fill=(170, 124, 96, 255)))
    texture("glove", (54, 38, 28), 8, 4, lambda d, r: [d.point((r.randrange(16), r.randrange(16)), fill=(90, 20, 18, 255)) for _ in range(10)])
    texture("killer_sleeve", (40, 34, 30), 10, 5, lambda d, r: [d.line([r.randrange(16), 0, r.randrange(16), 15], fill=(25, 20, 18, 255)) for _ in range(3)])
    texture("blade", (150, 152, 158), 10, 6, lambda d, r: (
        d.line([0, 1, 15, 1], fill=(215, 215, 220, 255)),
        [d.point((r.randrange(16), r.randrange(4, 16)), fill=(110, 16, 16, 255)) for _ in range(30)]))
    texture("handle", (70, 46, 30), 8, 7, lambda d, r: [d.line([0, y, 15, y], fill=(40, 26, 16, 255)) for y in (4, 8, 12)])


def face_uv(w, h):
    return [0, 0, min(16, max(0.5, w)), min(16, max(0.5, h))]


def el(frm, to, tex, rotation=None):
    (x1, y1, z1), (x2, y2, z2) = frm, to
    sx, sy, sz = x2 - x1, y2 - y1, z2 - z1
    sizes = {"north": (sx, sy), "south": (sx, sy), "east": (sz, sy), "west": (sz, sy), "up": (sx, sz), "down": (sx, sz)}
    e = {"from": frm, "to": to, "faces": {k: {"uv": face_uv(*v), "texture": "#" + tex} for k, v in sizes.items()}}
    if rotation:
        e["rotation"] = rotation
    for c in frm + to:
        assert -16 <= c <= 32, (frm, to)
    return e


def arm(x, dy, dz, sleeve="sleeve", hand="skin", width=4):
    """x: 팔 왼쪽 끝. 손끝이 z 가 작은 쪽(앞)."""
    y0, z0 = BASE_Y + dy, BASE_Z + dz
    rot = {"origin": [x + width / 2, y0 + 2, z0 + 4.5], "axis": "x", "angle": ARM_TILT}
    return [
        el([x - 0.4, y0 - 0.4, z0], [x + width + 0.4, y0 + width + 0.4, z0 + 4.5], hand, rot),           # 손
        el([x - 0.6, y0 - 0.6, z0 + 4.5], [x + width + 0.6, y0 + width + 0.6, z0 + 6], "cuff", rot),     # 소매 끝
        # 소매가 길면 움직일 때 카메라 뒤로 넘어가 화면이 검게 깜빡인다. 화면 밖까지만 닿게 짧게.
        el([x - 0.5, y0 - 0.5, z0 + 6], [x + width + 0.5, y0 + width + 0.5, z0 + 13], sleeve, rot),
    ]


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=1) + "\n", encoding="utf-8")


def model(name, elements, textures_used, first_person=None):
    fp = first_person or FIRST_PERSON
    data = {
        "textures": {t: f"blockdead:item/{t}" for t in textures_used} | {"particle": f"blockdead:item/{textures_used[0]}"},
        "elements": elements,
        "display": {"firstperson_righthand": fp, "firstperson_lefthand": fp,
                    "gui": {"rotation": [30, 225, 0], "scale": [0.35, 0.35, 0.35]}},
    }
    write(ROOT / "models" / "item" / f"{name}.json", data)


def ref(name):
    return {"type": "minecraft:model", "model": f"blockdead:item/{name}"}


SURVIVOR_TEX = ["sleeve", "cuff", "skin"]


def survivor():
    """작업 동작: 한 바퀴(PERIOD 틱)를 FRAMES 장으로 나눠 매 틱 바뀐다.
    두 손이 반대 박자로 앞뒤·위아래로 원을 그리듯 움직인다 (사인 곡선)."""
    # 대상을 보고 있지만 누르지 않을 때: 손이 화면 아래에 살짝 걸쳐 보인다.
    model("hands_idle", arm(3, -4, 2) + arm(-9, -4, 2), SURVIVOR_TEX)
    entries = []
    for i in range(FRAMES):
        t = i / FRAMES * 2 * math.pi
        right = (0.7 * math.cos(t), -1.6 * math.sin(t))
        left = (0.7 * math.cos(t + math.pi), -1.6 * math.sin(t + math.pi))
        name = f"hands_work_{i:02d}"
        model(name, arm(3, *[round(v, 2) for v in right]) + arm(-9, *[round(v, 2) for v in left]), SURVIVOR_TEX)
        entries.append({"threshold": i * PERIOD / FRAMES, "model": ref(name)})
    write(ROOT / "models" / "item" / "empty.json", {"textures": {"particle": "blockdead:item/skin"}, "elements": []})
    working = {"type": "minecraft:range_dispatch", "property": "minecraft:use_cycle", "period": PERIOD,
               "entries": entries, "fallback": ref("hands_work_00")}
    first_person = {"type": "minecraft:condition", "property": "minecraft:using_item",
                    "on_true": working, "on_false": ref("hands_idle")}
    write(ROOT / "items" / "survivor_hands.json", {"model": {
        "type": "minecraft:select", "property": "minecraft:display_context",
        "cases": [{"when": ["firstperson_righthand", "firstperson_lefthand"], "model": first_person}],
        "fallback": ref("empty"),
    }})


def cleaver(dy, dz):
    """오른손에 쥔 큰 식칼. 손잡이는 손 안, 칼날은 위로."""
    y0, z0 = BASE_Y + dy, BASE_Z + dz
    rot = {"origin": [5, y0 + 2, z0 + 4.5], "axis": "x", "angle": ARM_TILT}
    return [
        el([4.5, y0 + 1, z0 - 1], [5.5, y0 + 8, z0 + 1], "handle", rot),
        el([4.6, y0 + 8, z0 - 4], [5.4, y0 + 18, z0 + 3], "blade", rot),
    ]


KILLER_TEX = ["killer_sleeve", "cuff", "glove", "handle", "blade"]
KILLER_PERIOD = 16       # 내리찍기 한 번 틱 수
KILLER_BASE = {"rotation": [0, -8, 0], "translation": [3, -1.5, 1], "scale": [0.72, 0.72, 0.72]}


def killer_pose(rx, ty, tz):
    """기본 자세에서 팔 전체를 X축으로 rx도 돌리고 위(ty), 앞(tz)으로 옮긴 1인칭 변환."""
    b = KILLER_BASE
    return {"rotation": [round(b["rotation"][0] + rx, 2), b["rotation"][1], b["rotation"][2]],
            "translation": [b["translation"][0], round(b["translation"][1] + ty, 2), round(b["translation"][2] + tz, 2)],
            "scale": b["scale"]}


def chop(phase):
    """0~1 한 번의 내리찍기: 천천히 치켜들고(0~0.45) 빠르게 내리찍고(0.45~0.6) 돌아온다."""
    def ease(x):
        return x * x * (3 - 2 * x)
    if phase < 0.45:
        k = ease(phase / 0.45)
        return killer_pose(-38 * k, 2.5 * k, 1.5 * k)
    if phase < 0.6:
        k = ease((phase - 0.45) / 0.15)
        return killer_pose(-38 + 88 * k, 2.5 - 5.5 * k, 1.5 - 4.5 * k)
    k = ease((phase - 0.6) / 0.4)
    return killer_pose(50 - 50 * k, -3 + 3 * k, -3 + 3 * k)


def killer():
    elements = arm(3, 0, 1, "killer_sleeve", "glove", 4) + cleaver(0, 1)
    model("killer_weapon", elements, KILLER_TEX, killer_pose(0, 0, 0))
    entries = []
    for i in range(KILLER_PERIOD):
        name = f"killer_chop_{i:02d}"
        model(name, elements, KILLER_TEX, chop(i / KILLER_PERIOD))
        entries.append({"threshold": i, "model": ref(name)})
    # 3인칭: 무기만. 일반 손에 든 도구처럼 보이도록 세운다.
    write(ROOT / "models" / "item" / "killer_weapon_held.json", {
        "textures": {"handle": "blockdead:item/handle", "blade": "blockdead:item/blade", "particle": "blockdead:item/blade"},
        "elements": [el([7.5, 0, 7.5], [8.5, 8, 8.5], "handle"), el([7.6, 8, 4], [8.4, 19, 11], "blade")],
        "display": {"thirdperson_righthand": {"rotation": [0, -90, 0], "translation": [0, 2, 1], "scale": [0.9, 0.9, 0.9]},
                    "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 2, 1], "scale": [0.9, 0.9, 0.9]},
                    "gui": {"rotation": [0, 90, 0], "scale": [0.8, 0.8, 0.8]}},
    })
    chopping = {"type": "minecraft:range_dispatch", "property": "minecraft:use_cycle", "period": KILLER_PERIOD,
                "entries": entries, "fallback": ref("killer_chop_00")}
    first_person = {"type": "minecraft:condition", "property": "minecraft:using_item",
                    "on_true": chopping, "on_false": ref("killer_weapon")}
    write(ROOT / "items" / "killer_weapon.json", {"model": {
        "type": "minecraft:select", "property": "minecraft:display_context",
        "cases": [{"when": ["firstperson_righthand", "firstperson_lefthand"], "model": first_person}],
        "fallback": ref("killer_weapon_held"),
    }})


if __name__ == "__main__":
    textures()
    survivor()
    killer()
    print("ok")
