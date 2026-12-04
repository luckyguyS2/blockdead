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
    "rust": "minecraft:block/weathered_copper",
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
    """원작처럼 나무 받침 위에 낮고 길쭉한 녹슨 엔진, 위로 드러난 피스톤 4개,
    옆 플라이휠과 벨트, 뒤 배기관, 연료통, 앞쪽 전구 받침대.
    frame: None 정지, 0/1 수리 중 피스톤이 번갈아 오르내림.
    경기 중 발전기 블록은 보이지 않는 벽으로 바뀌므로 모델이 블록을 덮을 필요가 없다."""
    lamp = "lamp_on" if lit else "lamp"
    if frame is None:
        heights = [18.5] * 4
    else:
        hi, lo = 21, 17.5
        heights = [hi, lo, hi, lo] if frame == 0 else [lo, hi, lo, hi]
    parts = [
        box([-5, 0, 0], [21, 1.5, 2], "spruce"),                     # 나무 받침
        box([-5, 0, 14], [21, 1.5, 16], "spruce"),
        box([-5, 1.5, -1], [21, 2.5, 17], "planks"),
        box([-2, 2.5, 2], [15, 11, 14], "copper"),                   # 엔진 몸통
        box([-2.5, 2.5, 1.5], [15.5, 4, 14.5], "oxidized"),          # 기름받이
        box([0, 11, 3], [13, 14, 13], "rust"),                       # 실린더 블록
        box([0, 14, 4], [13, 15, 12], "iron"),                       # 헤드 가스킷
        box([15, 2.5, 4], [19, 9, 12], "rust"),                      # 변속기
        box([19, 1.5, 2.5], [21, 12.5, 13.5], "black"),              # 플라이휠
        box([19.2, 5, 6], [21.4, 9, 10], "iron"),
        box([16, 10.5, 7], [19, 12, 9], "black"),                    # 벨트
        box([-4, 3, 4], [-2, 9, 12], "gray"),                        # 라디에이터
        box([-4.3, 4, 5], [-4, 8, 11], "black"),
        box([2, 15, 11], [12, 19, 14.5], "red"),                     # 연료통
        box([3, 19, 12], [5, 20, 13.5], "black"),
        box([13, 11, 11], [15.5, 24, 13.5], "gray"),                 # 배기관
        box([12.5, 24, 10.5], [16, 25, 14], "black"),
        box([2, 5, 1], [11, 10, 1.6], "gray"),                       # 앞 제어판
        box([3, 8, 0.6], [5, 9.5, 1], lamp),
        box([6, 8, 0.6], [8, 9.5, 1], lamp),
        box([9, 6, 0.6], [10.5, 9.5, 1], "black"),                   # 시동 손잡이
        box([-1, 11, 0], [0, 22, 1], "iron"),                        # 전구 받침대
        box([-1, 22, 0], [8, 23, 1], "iron"),
        box([1, 20, -0.5], [3, 22, 1.5], lamp),                      # 전구들
        box([5, 20, -0.5], [7, 22, 1.5], lamp),
        box([-1.5, 23, -0.5], [0.5, 25, 1.5], lamp),
    ]
    for i, x in enumerate([1, 4, 7, 10]):
        parts.append(box([x, 15, 6], [x + 2.2, heights[i], 9], "iron"))      # 피스톤 막대
        parts.append(box([x - 0.3, heights[i], 5.7], [x + 2.5, heights[i] + 1, 9.3], "black"))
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
