"""살인마 손 (원작 힐빌리처럼): 오른손 망치 + 왼손 전기톱. 시동을 걸면 두 손으로 전기톱 (make_saw_model.py).
맞힌 뒤 쿨타임 동안 망치를 살짝 던졌다 다시 잡는다 (아이템 쿨타임 진행도로 프레임을 고른다).

    python3 tools/make_saw_model.py && python3 tools/make_hammer.py
"""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import make_saw_model as saw  # noqa: E402

ROOT = saw.ROOT
ORIGIN = np.array([0.56, -0.52, -0.72])  # 1인칭 오른손 아이템 자리 (preview_firstperson 과 같음)
rng = np.random.default_rng(21)


def noisy(rgb, spread=8):
    return np.array(rgb, dtype=float) + rng.normal(0, spread, (16, 16, 1))


def textures():
    out = ROOT / "textures" / "item"
    wood = noisy((92, 62, 38))
    for x in range(16):
        wood[:, x] *= rng.uniform(0.8, 1.1)
    head = noisy((64, 62, 62), 10)
    head[rng.random((16, 16)) < 0.25] = (110, 58, 30)  # 녹
    head[:, :2] *= 0.6
    face = noisy((120, 118, 116), 8)
    face[6:] = noisy((105, 12, 12), 10)[6:]            # 피 묻은 면
    tape = noisy((40, 36, 32), 5)
    tape[::3] *= 0.6
    for name, img in {"hammer_wood": wood, "hammer_head": head, "hammer_face": face, "hammer_tape": tape}.items():
        Image.fromarray(img.clip(0, 255).astype(np.uint8)).save(out / f"{name}.png")


el = saw.el

# 망치: 가운데 (8,8,8) 가 회전 중심. 자루는 y 방향, 머리는 x 로 길다. 잡는 곳 GRIP.
GRIP = np.array([8, -6.5, 8])
SCALE = 0.55


def hammer():
    """원작 힐빌리 망치: 곡괭이에 가까운 모양. 한쪽은 뭉툭한 망치 면, 반대쪽은 아래로 휜 긴 뾰족 날."""
    return [
        el([7, -10, 7], [9, 15, 9], "hammer_wood"),
        el([6.7, -10, 6.7], [9.3, -3, 9.3], "hammer_tape"),
        el([6.6, 13, 6.6], [9.4, 14.5, 9.4], "hammer_head"),
        el([6, 14.5, 6], [10, 19.5, 10], "hammer_head"),       # 머리 가운데 (자루 끼우는 곳)
        el([3, 15, 6.5], [6, 19, 9.5], "hammer_head"),         # 뭉툭한 쪽
        el([2, 15.5, 7], [3, 18.5, 9], "hammer_face"),
        el([10, 15.5, 7], [13.5, 18.8, 9], "hammer_head"),     # 곡괭이 날: 점점 가늘고 아래로 휜다
        el([13.5, 15, 7.3], [16.5, 18, 8.7], "hammer_head"),
        el([16.5, 14.2, 7.6], [19, 16.8, 8.4], "hammer_head"),
        el([19, 13.2, 7.8], [21, 15.4, 8.2], "hammer_face"),
        el([6.5, 19.5, 6.5], [9.5, 20.3, 9.5], "hammer_head"),
    ]


def rx(d):
    return saw.rot_xyz(d, 0, 0)


def ry(d):
    return saw.rot_xyz(0, d, 0)


def rz(d):
    return saw.rot_xyz(0, 0, d)


HAND = np.array([0.42, -0.45, -0.74])         # 오른손이 망치를 쥐는 자리 (화면 공간, 블록)
REST = rz(4) @ rx(-40) @ ry(15)              # 자루는 거의 세우고 머리는 앞을 본다


def display_for(rot, center):
    t = (center - ORIGIN) * 16
    assert np.all(np.abs(t) <= 80), t
    return {"rotation": saw.to_xyz(rot), "translation": [round(v, 2) for v in t], "scale": [SCALE] * 3}


def rest_center():
    grip = (GRIP - 8) / 16 * SCALE
    return HAND - REST @ grip


FRAMES = 12


def toss_frame(k):
    """k 번째 프레임: 위로 살짝 던져 앞으로 한 바퀴 돌린 뒤 같은 자리로 받는다."""
    s = (k + 0.5) / FRAMES
    lift = 0.32 * 4 * s * (1 - s)
    rot = rx(-360 * s) @ REST
    grip = (GRIP - 8) / 16 * SCALE
    # 도는 중심은 무게 중심(머리 쪽)이 아니라 가운데: 던질 때 손에서 떨어진 위치에서 돈다
    center = rest_center() + REST @ grip * 0.0 + np.array([0, lift, -0.05 * math.sin(math.pi * s)])
    return display_for(rot, center)


def arm_right():
    hand = (HAND - ORIGIN) * 16 + 8
    return [e for e in saw.fp_arm(hand[0], hand[1] - 1.5, hand[2] + 1)]


# 왼손 전기톱: 몸통은 화면 왼쪽 아래, 톱날은 앞쪽 조금 오른쪽 위를 본다
SAW_ROT = ry(-14) @ rx(10)
SAW_BODY_VIEW = np.array([-0.50, -0.56, -0.70])
SAW_SCALE = 0.75


def saw_side():
    parts = saw.elements(False)
    # 왼손: 뒤 손잡이 위를 쥐고 팔은 카메라 쪽 아래로
    rot = {"origin": [8, 9.6, 17], "axis": "x", "angle": 45}
    parts += [
        {**el([5.8, 8, 15], [10.2, 12, 19.5], "glove"), "rotation": rot},
        {**el([5.6, 7.8, 19.5], [10.4, 12.2, 21], "cuff"), "rotation": rot},
        {**el([5.7, 7.9, 21], [10.3, 12.1, 32], "killer_sleeve"), "rotation": rot},
    ]
    body = (np.array([8, 3.5, 15.5]) - 8) / 16 * SAW_SCALE
    center = SAW_BODY_VIEW - SAW_ROT @ body
    return parts, {"rotation": saw.to_xyz(SAW_ROT), "translation": [round(v, 2) for v in (center - ORIGIN) * 16],
                   "scale": [SAW_SCALE] * 3}


def third_person_hammer():
    """바닐라 칼(handheld)과 같은 잡는 법: 그림의 대각선 (1,1,0) 이 자루 → 머리 방향."""
    d = np.array([1, 1, 0]) / np.sqrt(2)
    up = np.array([-1, 1, 0]) / np.sqrt(2)
    src = np.array([[0, 1, 0], [1, 0, 0], [0, 0, 1]], dtype=float).T
    dst = np.array([d, up, np.cross(d, up)]).T
    if np.linalg.det(dst @ np.linalg.inv(src)) < 0:
        dst[:, 2] *= -1
    total = saw.rot_xyz(0, -90, 55) @ dst @ np.linalg.inv(src)
    scale = 0.85
    grip_sword = np.array([3 - 8, 3 - 8, 0]) * 0.85
    shift = saw.rot_xyz(0, -90, 55) @ grip_sword - total @ ((GRIP - 8) * scale)
    t = np.array([0, 4, 0.5]) + shift
    return {"rotation": saw.to_xyz(total), "translation": [round(v, 2) for v in t], "scale": [scale] * 3}


MOTION_FRAMES = 12


def lerp(a, b, t):
    return a + (b - a) * max(0.0, min(1.0, t))


def saw_disp(rot, tr):
    return {"rotation": [round(v, 1) for v in rot],
            "translation": [round(saw.VIEW_X + tr[0], 2), round(tr[1], 2), round(tr[2], 2)], "scale": [1, 1, 1]}


def lower(s, start):
    """start 이후 전기톱을 화면 아래로 내린다."""
    t = (s - start) / (1 - start)
    return lerp(0, -16, t), lerp(0, -25, t)


def saw_hit(s):
    """맞힘: 톱을 왼쪽 아래로 크게 그어 내린 뒤(피), 부르르 떨다가 내린다."""
    sweep = min(1.0, s / 0.22)
    rz = lerp(0, -34, sweep)
    tx = lerp(0, -7, sweep)
    ty = lerp(0, -3, sweep)
    shake = 0.6 * math.sin(s * 90) if 0.22 < s < 0.6 else 0
    dy, rx_ = lower(s, 0.62) if s > 0.62 else (0, 0)
    return saw_disp([rx_, 0, rz], [tx + shake, ty + dy, 0]), s < 0.5


def saw_bump(s):
    """부딪힘: 톱이 튕겨 올라오며 크게 흔들리고, 비틀거린 뒤 내린다."""
    kick = math.sin(min(1.0, s / 0.18) * math.pi)
    rz = -24 * kick
    ty = 4 * kick
    tz = 4 * kick
    shake = 1.2 * math.sin(s * 120) * max(0, 1 - s / 0.6)
    dy, rx_ = lower(s, 0.65) if s > 0.65 else (0, 0)
    return saw_disp([rx_ - 10 * kick, 0, rz], [shake, ty + dy, tz]), s < 0.3


def saw_miss(s):
    """빗나감(버튼 뗌): 톱이 힘없이 처지며 내려간다."""
    sag = min(1.0, s / 0.35)
    dy, rx_ = lower(s, 0.35) if s > 0.35 else (0, 0)
    return saw_disp([rx_, 0, lerp(0, -14, sag)], [0, lerp(0, -2, sag) + dy, 0]), s < 0.2


def write_raw(name, elements, display):
    saw.write_model(name, {"textures": saw.textures_map(), "elements": elements, "display": display})


def tex_map():
    return saw.textures_map() | {k: f"blockdead:item/{k}" for k in
                                 ("hammer_wood", "hammer_head", "hammer_face", "hammer_tape")}


def write(name, elements, display):
    saw.write_model(name, {"textures": tex_map(), "elements": elements, "display": display})


def fp(d):
    return {"firstperson_righthand": d, "firstperson_lefthand": d}


if __name__ == "__main__":
    textures()
    zero = {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]}
    parts, disp = saw_side()
    write("killer_fp_saw_side", parts, fp(disp))
    write("killer_fp_arm_right", arm_right(), fp(zero))
    write("killer_fp_hammer", hammer(), fp(display_for(REST, rest_center())))
    for k in range(FRAMES):
        write(f"killer_fp_hammer_{k}", hammer(), fp(toss_frame(k)))
    tp = third_person_hammer()
    write("killer_hammer_held", hammer(), {"thirdperson_righthand": tp, "thirdperson_lefthand": saw.mirror(tp),
                                           "gui": {"rotation": [0, 90, -35], "scale": [0.55, 0.55, 0.55]},
                                           "ground": {"scale": [0.5, 0.5, 0.5]}})
    saw.write_model("killer_empty", {"textures": {"particle": "blockdead:item/saw_body"}, "elements": []})

    # 쿨타임 남은 비율(1 → 0): 0.85 까지는 피 닦기(가만히), 0.85~0.40 사이에 던졌다 받기, 그 뒤 가만히
    start, span = 0.85, 0.45
    step = span / FRAMES
    entries = [{"threshold": 0, "model": saw.ref("killer_fp_hammer")}]
    for k in reversed(range(FRAMES)):
        entries.append({"threshold": round(start - step * (k + 1), 4), "model": saw.ref(f"killer_fp_hammer_{k}")})
    entries.append({"threshold": start, "model": saw.ref("killer_fp_hammer")})
    hammer_anim = {"type": "minecraft:range_dispatch", "property": "minecraft:cooldown", "entries": entries,
                   "fallback": saw.ref("killer_fp_hammer")}
    # 전기톱 동작 (돌진이 끝난 뒤 쿨타임 동안): 남은 쿨타임 비율로 프레임을 고른다
    def motion(name, frames_fn):
        entries = []
        for k in range(MOTION_FRAMES):
            sp = (k + 0.5) / MOTION_FRAMES
            disp, spin = frames_fn(sp)
            write_raw(f"killer_saw_{name}_{k}", saw.fp_elements(spin), fp(disp))
        # 남은 비율 r = 1 - s. 오름차순 문턱
        for k in reversed(range(MOTION_FRAMES)):
            entries.append({"threshold": round(1 - (k + 1) / MOTION_FRAMES, 4),
                            "model": saw.ref(f"killer_saw_{name}_{k}")})
        return {"type": "minecraft:range_dispatch", "property": "minecraft:cooldown", "entries": entries,
                "fallback": saw.ref(f"killer_saw_{name}_0")}

    motions = {"saw_hit": motion("hit", saw_hit), "saw_bump": motion("bump", saw_bump),
               "saw_miss": motion("miss", saw_miss)}
    # 원작처럼 전기톱을 안 쓸 때는 1인칭에 망치만 보인다
    idle = {"type": "minecraft:composite", "models": [saw.ref("killer_fp_arm_right"), hammer_anim]}
    item = json.loads((ROOT / "items" / "killer_saw.json").read_text())
    first = item["model"]["cases"][0]["model"]
    first["on_false"] = {"type": "minecraft:select", "property": "minecraft:custom_model_data", "index": 0,
                         "cases": [{"when": k, "model": v} for k, v in motions.items()]
                         + [{"when": "hammer_hit", "model": idle}],
                         "fallback": idle}
    # 동작마다 아이템을 바꿔 끼우므로 손을 내렸다 올리는 교체 동작은 끈다
    item["hand_animation_on_swap"] = False
    first["on_true"]["fallback"] = saw.ref("killer_saw")
    item["model"]["fallback"] = saw.ref("killer_hammer_held")
    (ROOT / "items" / "killer_saw.json").write_text(json.dumps(item, indent=1) + "\n", encoding="utf-8")
    off = {"model": {"type": "minecraft:select", "property": "minecraft:display_context",
                     "cases": [{"when": ["firstperson_righthand", "firstperson_lefthand", "gui"],
                                "model": saw.ref("killer_empty")}],
                     "fallback": saw.ref("killer_saw_held")}}
    (ROOT / "items" / "killer_saw_off.json").write_text(json.dumps(off, indent=1) + "\n", encoding="utf-8")
    print("ok", tp)
