"""원작 같은 갈고리: 3.5칸 기둥, 앞으로 뻗은 팔, 사슬, 정육 갈고리, 판자 받침, 핏자국.
엔티티 다리(2단계에 위에서 내려오는 발톱)와 부서진 갈고리도 만든다.

모델 1칸(16) = 실제 2블록. 게임에서 크기 2배로 띄운다.
기준: 갈고리 블록(땅 위 둘째 칸) 가운데가 모델 (8, 8, 8). 땅은 y=-4. 앞(생존자가 매달리는 쪽)은 -z.

    python3 tools/make_hook.py
"""
import json
import pathlib

import numpy as np
from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead"
rng = np.random.default_rng(13)


def save(name, img):
    Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)).save(ROOT / "textures" / "item" / f"{name}.png")


def textures():
    # 비바람에 바랜 검은 나무: 세로 결
    wood = np.zeros((16, 16, 3)) + (58, 44, 34)
    for x in range(16):
        wood[:, x] *= rng.uniform(0.75, 1.15)
    wood += rng.normal(0, 6, (16, 16, 1))
    save("hook_wood", wood)
    # 녹슨 쇠: 갈색 얼룩
    rust = np.zeros((16, 16, 3)) + (96, 88, 84)
    spots = rng.random((16, 16)) < 0.35
    rust[spots] = (120, 62, 30)
    rust += rng.normal(0, 10, (16, 16, 1))
    save("hook_rust", rust)
    # 날 부분: 반들반들한 쇠, 끝에 피
    steel = np.zeros((16, 16, 3)) + (150, 150, 155) + rng.normal(0, 8, (16, 16, 1))
    steel[10:] = (110, 20, 18) + rng.normal(0, 8, (6, 16, 1))
    save("hook_steel", steel)
    # 사슬 고리
    chain = np.zeros((16, 16, 3)) + (40, 38, 36)
    for y in range(16):
        if y % 4 in (0, 1):
            chain[y, 4:12] = (105, 100, 95)
    save("hook_chain", chain + rng.normal(0, 5, (16, 16, 1)))
    # 판자
    plank = np.zeros((16, 16, 3)) + (78, 60, 44)
    plank[::4] *= 0.6
    save("hook_plank", plank + rng.normal(0, 7, (16, 16, 1)))
    # 피
    blood = np.zeros((16, 16, 3)) + (95, 8, 10) + rng.normal(0, 12, (16, 16, 1))
    save("hook_blood", blood)
    # 엔티티 다리: 검은 껍질과 붉은 핏줄
    leg = np.zeros((16, 16, 3)) + (18, 14, 16) + rng.normal(0, 5, (16, 16, 1))
    for _ in range(6):
        x = rng.integers(0, 16)
        leg[:, x] = (120, 10, 12)
    save("entity_leg", leg)
    # 가시: 누런 뼈색, 끝으로 갈수록 검게
    spike = np.zeros((16, 16, 3)) + (150, 135, 110) + rng.normal(0, 10, (16, 16, 1))
    spike *= np.linspace(1.0, 0.45, 16)[:, None, None]
    save("entity_spike", spike)


def box(a, b, tex, rot=None):
    sx, sy, sz = (min(16, abs(b[i] - a[i])) for i in range(3))
    uv = {"north": [0, 0, sx, sy], "south": [0, 0, sx, sy], "east": [0, 0, sz, sy], "west": [0, 0, sz, sy],
          "up": [0, 0, sx, sz], "down": [0, 0, sx, sz]}
    e = {"from": a, "to": b, "faces": {f: {"texture": f"#{tex}", "uv": [round(v, 3) for v in uv[f]]} for f in uv}}
    if rot:
        e["rotation"] = rot
    return e


def hook_parts(broken=False):
    parts = [
        # 받침: 판자와 돌
        box([1, -4, 1], [15, -3.4, 15], "plank"),
        box([0, -4, 10], [3, -2.8, 13], "rust"),
        box([13, -4, 2], [16, -3, 5], "rust"),
        box([3, -3.39, 0], [9, -3.3, 6], "blood"),
        # 기둥 (갈고리 블록 한 칸 안)
        box([5, -3.4, 5], [11, 24, 11], "wood"),
        box([4.6, 1, 4.6], [11.4, 2, 11.4], "rust"),
        box([4.6, 13, 4.6], [11.4, 14, 11.4], "rust"),
        box([6, 8, 4.95], [8, 12, 5], "blood"),
        # 꼭대기 장식
        box([4.5, 24, 4.5], [11.5, 25, 11.5], "rust"),
    ]
    if broken:
        # 엔티티가 부숴 버린 갈고리: 팔은 부러져 아래로, 갈고리는 없다
        parts += [
            box([6, 20, 2], [10, 23, 11], "wood", {"origin": [8, 21.5, 11], "axis": "x", "angle": -45}),
            box([6.5, -3.4, -2], [9.5, -2.4, 2], "wood"),
            box([7, -3.4, -3], [8, -3, -1], "steel"),
        ]
        return parts
    parts += [
        # 앞으로 뻗은 팔과 받침대
        box([6, 21, -3], [10, 24, 11], "wood"),
        box([5.6, 20.6, -1.5], [10.4, 24.4, -0.5], "rust"),
        box([6.5, 14, 3.5], [9.5, 22, 5.5], "wood", {"origin": [8, 18, 4.5], "axis": "x", "angle": 45}),
        # 팔 끝을 오른쪽으로 넓혀 갈고리를 어깨 자리(오른쪽)에 단다
        box([10, 21.5, -3], [12, 23.5, 0], "wood"),
        # 사슬
        box([10.4, 17, -2.4], [11.6, 21.5, -1.6], "chain"),
        box([10.6, 14.5, -2.3], [11.4, 17, -1.7], "chain"),
        # 정육 갈고리: 자루, 아래 굽은 곳, 바깥(-z)으로 서는 뾰족한 끝 (원작처럼 끝이 밖을 본다)
        box([10.1, 11, -2.7], [11.9, 14.6, -1.3], "rust"),
        box([10.1, 9.2, -6.6], [11.9, 11, -1.3], "steel"),
        box([10.1, 11, -6.6], [11.9, 13.2, -5.2], "steel"),
        box([10.5, 13.2, -6.3], [11.5, 14.6, -5.5], "steel"),
        box([10.8, 14.6, -6.1], [11.2, 15.4, -5.7], "blood"),
    ]
    return parts


def entity_parts():
    """엔티티 다리 마디와 발톱. 게임에서 마디마다 따로 띄워 관절을 움직인다.
    둘 다 y 0~16 이 마디 길이 한 칸, 가운데(8,8,8)가 회전 중심. 게임에서 (굵기, 길이, 굵기)로 늘린다."""
    seg = [
        box([4, 0, 4], [12, 16, 12], "leg"),
        box([3, 0, 3], [13, 3, 13], "leg"),          # 관절 마디
        box([3.5, 13, 3.5], [12.5, 16, 12.5], "leg"),
        box([7, 4, 12], [9, 6, 15.5], "spike"),       # 등 가시
        box([7, 9, 12], [9, 10.5, 14.5], "spike"),
        box([12, 6, 7], [15, 7.5, 9], "spike"),
        box([1, 10, 7], [4, 11.5, 9], "spike"),
        box([3.9, 2, 6], [4, 14, 7], "blood"),        # 붉은 핏줄
        box([12, 3, 9], [12.1, 12, 10], "blood"),
    ]
    claw = [
        box([4.5, 0, 4.5], [11.5, 5, 11.5], "leg"),
        box([5.5, 5, 5.5], [10.5, 9, 10.5], "leg"),
        box([6.5, 9, 6.5], [9.5, 12.5, 9.5], "spike"),
        box([7.2, 12.5, 7.2], [8.8, 15, 8.8], "blood"),
        box([7.6, 15, 7.6], [8.4, 16, 8.4], "blood"),
        box([10.5, 6, 7.2], [13, 7.5, 8.8], "spike"),  # 갈고리 가시
        box([3, 3, 7.2], [4.5, 4.5, 8.8], "spike"),
    ]
    return seg, claw


def write(name, parts, textures_used):
    data = {"textures": {t: f"blockdead:item/{n}" for t, n in textures_used.items()} | {
        "particle": f"blockdead:item/{list(textures_used.values())[0]}"}, "elements": parts}
    (ROOT / "models" / "item" / f"{name}.json").write_text(json.dumps(data, indent=1) + "\n", encoding="utf-8")
    (ROOT / "items" / f"{name}.json").write_text(json.dumps(
        {"model": {"type": "minecraft:model", "model": f"blockdead:item/{name}"}}, indent=1) + "\n", encoding="utf-8")


if __name__ == "__main__":
    textures()
    tex = {"wood": "hook_wood", "rust": "hook_rust", "steel": "hook_steel", "chain": "hook_chain",
           "plank": "hook_plank", "blood": "hook_blood"}
    write("hook", hook_parts(), tex)
    write("hook_broken", hook_parts(broken=True), tex)
    seg, claw = entity_parts()
    ent = {"leg": "entity_leg", "spike": "entity_spike", "blood": "hook_blood"}
    write("entity_seg", seg, ent)
    write("entity_claw", claw, ent)
    print("ok")


def aura():
    """오라: 사람 몸 안에 숨는 작은 사람 모양. 빛나는 테두리만 벽 너머로 보인다."""
    img = np.zeros((16, 16, 3)) + 30
    save("aura", img)
    parts = [
        box([5, 0, 6], [11, 13, 10], "a"),     # 다리
        box([4.5, 13, 6], [11.5, 23, 10], "a"),  # 몸
        box([5, 23, 5], [11, 28.5, 11], "a"),  # 머리
    ]
    write("aura", parts, {"a": "aura"})


if __name__ == "__main__":
    aura()
