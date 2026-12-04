"""리소스팩 검사: 모델 좌표(-16..32), uv(0..16), 쓰는 텍스처가 실제로 있는지, sounds.json 의 파일이 있는지.
문제가 있으면 실패해서 빌드가 멈춘다.

    python3 tools/check_pack.py
"""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets"
problems = []
for f in (ROOT / "blockdead" / "models").rglob("*.json"):
    m = json.loads(f.read_text(encoding="utf-8"))
    for e in m.get("elements", []):
        for v in e["from"] + e["to"]:
            if v < -16 or v > 32:
                problems.append(f"{f.name}: 좌표 {v} 가 -16..32 밖")
        size = [abs(e["to"][i] - e["from"][i]) for i in range(3)]
        lo = [min(e["from"][i], e["to"][i]) for i in range(3)]
        for name, face in e.get("faces", {}).items():
            if "uv" not in face:
                axes = {"north": (0, 1), "south": (0, 1), "east": (2, 1), "west": (2, 1), "up": (0, 2), "down": (0, 2)}[name]
                if any(lo[a] < 0 or lo[a] + size[a] > 16 for a in axes):
                    problems.append(f"{f.name}: {name} 면에 uv 가 없는데 좌표가 0..16 밖 (옆 텍스처를 읽음)")
            for u in face.get("uv", []):
                if u < 0 or u > 16:
                    problems.append(f"{f.name}: uv {u} 가 0..16 밖")
    for key, ref in m.get("textures", {}).items():
        if ref.startswith("#") or not ref.startswith("blockdead:"):
            continue
        path = ROOT / "blockdead" / "textures" / (ref.split(":", 1)[1] + ".png")
        if not path.exists():
            problems.append(f"{f.name}: 텍스처 {ref} 없음")
sounds = json.loads((ROOT / "blockdead" / "sounds.json").read_text(encoding="utf-8"))
for event, entry in sounds.items():
    for s in entry["sounds"]:
        name = s["name"] if isinstance(s, dict) else s
        path = ROOT / "blockdead" / "sounds" / (name.split(":", 1)[1] + ".ogg")
        if not path.exists():
            problems.append(f"소리 {event}: {path.name} 없음")
for p in problems:
    print("문제:", p)
sys.exit(1 if problems else 0)
