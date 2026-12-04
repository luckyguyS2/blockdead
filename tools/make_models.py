"""리소스팩 모델 생성기. 상자 목록을 Minecraft 모델 JSON 으로 바꾼다.

    python3 tools/make_models.py

모델 좌표는 픽셀(1블록 = 16). 모델의 앞면은 북쪽(-Z)이며, 게임에서는 맵 가운데를 보도록 돌려 놓는다.
텍스처는 모두 마인크래프트 기본 텍스처를 빌려 쓴다.
"""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack"
ASSETS = ROOT / "assets" / "blockdead"

T = {
    "blackstone": "minecraft:block/polished_blackstone",
    "copper": "minecraft:block/exposed_copper",
    "oxidized": "minecraft:block/oxidized_copper",
    "iron": "minecraft:block/iron_block",
    "lamp": "minecraft:block/redstone_lamp",
    "lamp_on": "minecraft:block/redstone_lamp_on",
    "gray": "minecraft:block/gray_concrete",
    "black": "minecraft:block/black_concrete",
    "red": "minecraft:block/red_terracotta",
    "red_light": "minecraft:block/red_concrete",
    "lime": "minecraft:block/lime_concrete",
    "yellow": "minecraft:block/yellow_concrete",
    "log": "minecraft:block/dark_oak_log",
    "log_top": "minecraft:block/dark_oak_log_top",
    "planks": "minecraft:block/oak_planks",
    "spruce": "minecraft:block/spruce_planks",
    "smooth": "minecraft:block/smooth_stone",
    "basalt": "minecraft:block/smooth_basalt",
    "rust": "blockdead:block/rust_paint",
    "engine_side": "blockdead:block/engine_side",
    "dark_steel": "blockdead:block/dark_steel",
    "chrome": "blockdead:block/chrome",
    "wood": "blockdead:block/wood",
    "fuel": "blockdead:block/fuel_tank",
    "bulb_on": "blockdead:block/bulb_on",
    "bulb_off": "blockdead:block/bulb_off",
    "panel": "blockdead:block/control_panel",
    "cable": "minecraft:block/black_concrete",
}


def box(frm, to, tex, faces=None):
    return {"from": frm, "to": to, "tex": tex, "faces": faces}


def uv(w, h):
    return [0, 0, min(16, max(0.5, w)), min(16, max(0.5, h))]


def element(b):
    (x1, y1, z1), (x2, y2, z2) = b["from"], b["to"]
    sx, sy, sz = x2 - x1, y2 - y1, z2 - z1
    sizes = {
        "north": (sx, sy), "south": (sx, sy),
        "east": (sz, sy), "west": (sz, sy),
        "up": (sx, sz), "down": (sx, sz),
    }
    faces = {}
    for name, (w, h) in sizes.items():
        tex = b["tex"]
        if b["faces"] and name in b["faces"]:
            tex = b["faces"][name]
        faces[name] = {"uv": uv(w, h), "texture": "#" + tex}
    return {"from": [x1, y1, z1], "to": [x2, y2, z2], "faces": faces}


def model(name, boxes):
    used = sorted({b["tex"] for b in boxes} | {t for b in boxes for t in (b["faces"] or {}).values()})
    for b in boxes:
        for c in b["from"] + b["to"]:
            assert -16 <= c <= 32, (name, b)
    textures = {k: T[k] for k in used}
    textures["particle"] = T[used[0]]
    data = {"textures": textures, "elements": [element(b) for b in boxes]}
    write(ASSETS / "models" / "item" / f"{name}.json", data)
    write(ASSETS / "items" / f"{name}.json",
          {"model": {"type": "minecraft:model", "model": f"blockdead:item/{name}"}})


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=1) + "\n", encoding="utf-8")


def generator(lit, frame=None):
    """원작 발전기: 나무 받침 위 녹슨 엔진, 위쪽 피스톤 6개, 오른쪽 큰 플라이휠과 벨트,
    왼쪽 라디에이터, 뒤 연료통과 배기관, 앞 제어판, 위 전구 걸이.
    모델은 발전기 블록과 그 오른쪽 블록, 2칸을 차지한다 (x 0..32). 앞은 북쪽(-Z).
    frame: None 정지, 0/1 수리 중 피스톤이 번갈아 오르내림."""
    bulb = "bulb_on" if lit else "bulb_off"
    if frame is None:
        heights = [22.5] * 6
    else:
        hi, lo = 25, 21
        heights = [hi, lo] * 3 if frame == 0 else [lo, hi] * 3
    parts = [
        # 나무 받침 (썰매 3개 + 윗판)
        box([0, 0, -1], [32, 2, 2], "wood"),
        box([0, 0, 7], [32, 2, 10], "wood"),
        box([0, 0, 15], [32, 2, 18], "wood"),
        box([-1, 2, -2], [32, 3.5, 18], "wood"),
        # 엔진
        box([3, 3.5, 0], [25, 7, 16], "dark_steel"),                  # 기름받이
        box([4, 7, 0.5], [24, 18, 15.5], "rust", {"north": "engine_side", "south": "engine_side"}),
        box([5, 18, 2.5], [23, 21, 12.5], "dark_steel"),              # 실린더 블록
        box([5.5, 21, 3.5], [22.5, 22, 11.5], "chrome"),              # 헤드
        # 왼쪽 라디에이터
        box([0, 3.5, 1], [4, 17, 15], "dark_steel", {"west": "engine_side"}),
        box([0.5, 17, 6], [3, 19, 9], "chrome"),                      # 라디에이터 마개
        # 오른쪽 플라이휠과 벨트
        box([25, 3.5, 2], [27, 7, 14], "dark_steel"),
        box([27, 3.5, -0.5], [30, 20.5, 16.5], "dark_steel"),         # 휠
        box([30, 9, 5.5], [31.5, 15, 10.5], "chrome"),                # 허브
        box([24, 18, 7], [27.5, 20, 9.5], "cable"),                   # 벨트
        box([26, 7, 7], [27.5, 18, 9.5], "cable"),
        # 뒤 연료통과 배기관
        box([7, 22, 11], [19, 28, 17], "fuel"),
        box([9, 28, 13], [11.5, 29.5, 15], "dark_steel"),             # 마개
        box([21, 18, 13], [24, 31, 16], "dark_steel"),                # 배기관
        box([20.5, 31, 12.5], [24.5, 32, 16.5], "cable"),
        # 앞 제어판과 전선
        box([6, 9, -1.5], [16, 16, 0.5], "panel", {"north": "panel"}),
        box([17, 8, -1], [19, 15, 0.5], "cable"),
        box([1, 4, -0.5], [2, 15, 1], "cable"),
        # 위 전구 걸이: 기둥 2개, 가로대, 전구 3개
        box([1, 17, 0], [2.5, 31, 1.5], "dark_steel"),
        box([24.5, 7, 0], [26, 31, 1.5], "dark_steel"),
        box([1, 30, 0], [26, 31.5, 1.5], "dark_steel"),
        box([6, 27, -0.5], [9, 30, 2.5], bulb),
        box([12, 27, -0.5], [15, 30, 2.5], bulb),
        box([18, 27, -0.5], [21, 30, 2.5], bulb),
    ]
    for i, x in enumerate([6, 9, 12, 15, 18, 21]):
        top = heights[i]
        parts.append(box([x - 1, 22, 6], [x + 1, top, 9], "chrome"))       # 피스톤 막대
        parts.append(box([x - 1.4, top, 5.6], [x + 1.4, top + 1.2, 9.4], "dark_steel"))
    return parts


def exit_switch(opened):
    light = "lime" if opened else "red_light"
    handle = [box([7, 4, -5], [9, 7, -1], "iron")] if opened else [box([7, 9, -5], [9, 13, -1], "iron")]
    return [
        box([-0.5, 0, -0.5], [16.5, 16.5, 16.5], "blackstone"),      # 상자 (자석석을 덮는다)
        box([2, 3, -1], [14, 15, -0.5], "gray"),                     # 앞판
        box([6, 7, -1.5], [10, 10, -1], "black"),                    # 레버 축
        box([2, 16.5, 6], [5, 18.5, 10], light),                     # 위 표시등 3개
        box([6.5, 16.5, 6], [9.5, 18.5, 10], light),
        box([11, 16.5, 6], [14, 18.5, 10], light),
    ] + handle


HOOK = [
    box([-0.5, -16, -0.5], [16.5, 16.5, 16.5], "log", {"up": "log_top", "down": "log_top"}),  # 기둥 두 칸
    box([-1, -16, -1], [17, -13, 17], "blackstone"),
    box([6, 16.5, 6], [10, 26, 10], "iron"),                         # 위로 솟은 쇠갈고리
    box([6, 26, 2], [10, 29, 10], "iron"),
    box([6, 22, 1], [10, 26, 4], "iron"),
    box([7, 20, 1.5], [9, 22, 3.5], "red_light"),
]

PALLET = [
    box([-5, 0, 7], [21, 4, 9], "planks"),                           # 가로 널
    box([-5, 8, 7], [21, 12, 9], "planks"),
    box([-5, 16, 7], [21, 20, 9], "planks"),
    box([-4, 0, 9], [-1, 20, 10], "spruce"),                         # 세로 받침
    box([6.5, 0, 9], [9.5, 20, 10], "spruce"),
    box([17, 0, 9], [20, 20, 10], "spruce"),
]

LOCKER = [
    box([-0.5, 0, -0.5], [16.5, 32, 16.5], "smooth"),                # 몸통 두 칸 (철 블록을 덮는다)
    box([1, 1, -1], [15, 31, -0.5], "gray"),                         # 문
    box([4, 26, -1.5], [12, 27, -1], "black"),                       # 통풍구
    box([4, 24, -1.5], [12, 25, -1], "black"),
    box([4, 22, -1.5], [12, 23, -1], "black"),
    box([12, 13, -2], [13, 18, -1], "iron"),                         # 손잡이
]

if __name__ == "__main__":
    model("generator", generator(False))
    model("generator_done", generator(True))
    model("generator_run_a", generator(False, 0))
    model("generator_run_b", generator(False, 1))
    model("exit_switch", exit_switch(False))
    model("exit_switch_open", exit_switch(True))
    model("hook", HOOK)
    model("pallet", PALLET)
    model("locker", LOCKER)
    write(ROOT / "pack.mcmeta", {"pack": {
        "description": "블록 데드 리소스팩",
        "pack_format": 97,
        "min_format": 97,
        "max_format": 120,
    }})
    print("ok", sorted(p.name for p in (ASSETS / "items").iterdir()))
