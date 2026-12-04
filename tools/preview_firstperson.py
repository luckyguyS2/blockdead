"""1인칭 손 모델 미리보기 (원근 투영, 요소 회전 포함). 실제 게임과 조금 다를 수 있다.

    python3 tools/preview_firstperson.py hands_work_a out.png
"""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image

PACK = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets"
W, H, FOV = 960, 540, 70
ORIGIN = np.array([0.56, -0.52, -0.72])


def tex(ref):
    ns, path = ref.split(":")
    return np.asarray(Image.open(PACK / ns / "textures" / f"{path}.png").convert("RGB"), dtype=np.float32)


def rotate(p, rot):
    if not rot:
        return p
    o = np.array(rot["origin"], dtype=float)
    a = math.radians(rot["angle"])
    c, s = math.cos(a), math.sin(a)
    q = p - o[:, None, None]
    x, y, z = q
    if rot["axis"] == "x":
        y, z = y * c - z * s, y * s + z * c
    elif rot["axis"] == "y":
        x, z = x * c + z * s, -x * s + z * c
    else:
        x, y = x * c - y * s, x * s + y * c
    return np.array([x, y, z]) + o[:, None, None]


def render(name, out):
    """name 은 쉼표로 여러 모델을 겹쳐 그릴 수 있다 (composite)."""
    f = (H / 2) / math.tan(math.radians(FOV / 2))
    img = np.zeros((H, W, 3), dtype=np.float32) + (120, 150, 200)
    img[H // 2:] = (90, 120, 60)
    depth = np.full((H, W), np.inf)
    for one in name.split(","):
        draw(one, img, depth, f)
    Image.fromarray(img.clip(0, 255).astype(np.uint8)).save(out)


def draw(name, img, depth, f):
    m = json.loads((PACK / "blockdead" / "models" / "item" / f"{name}.json").read_text())
    texs = {k: tex(v) for k, v in m["textures"].items() if v.startswith("blockdead:") or ":" in v}
    light = {"up": 1.0, "down": 0.55, "north": 0.75, "south": 0.9, "east": 0.7, "west": 0.7}
    for e in m["elements"]:
        (x1, y1, z1), (x2, y2, z2) = e["from"], e["to"]
        quads = {
            "up": ((x1, y2, z1), (x2 - x1, 0, 0), (0, 0, z2 - z1)), "down": ((x1, y1, z1), (x2 - x1, 0, 0), (0, 0, z2 - z1)),
            "north": ((x1, y1, z1), (x2 - x1, 0, 0), (0, y2 - y1, 0)), "south": ((x1, y1, z2), (x2 - x1, 0, 0), (0, y2 - y1, 0)),
            "west": ((x1, y1, z1), (0, 0, z2 - z1), (0, y2 - y1, 0)), "east": ((x2, y1, z1), (0, 0, z2 - z1), (0, y2 - y1, 0)),
        }
        for face, (o, a, b) in quads.items():
            t = texs[e["faces"][face]["texture"][1:]]
            u, v = np.meshgrid(np.linspace(0, 1, 160), np.linspace(0, 1, 160))
            p = np.array([o[i] + a[i] * u + b[i] * v for i in range(3)])
            p = rotate(p, e.get("rotation"))
            q = (p - 8) / 16
            disp = m.get("display", {}).get("firstperson_righthand", {})
            sc = np.array(disp.get("scale", [1, 1, 1]), dtype=float)[:, None, None]
            q = q * sc
            rx, ry, rz = (math.radians(a) for a in disp.get("rotation", [0, 0, 0]))
            for axis, ang in (("z", rz), ("y", ry), ("x", rx)):
                q = rotate(q, {"origin": [0, 0, 0], "axis": axis, "angle": math.degrees(ang)})
            tr = np.array(disp.get("translation", [0, 0, 0]), dtype=float)[:, None, None] / 16
            view = ORIGIN[:, None, None] + q + tr
            vz = -view[2]
            ok = vz > 0.05
            sx = (W / 2 + f * view[0] / np.where(ok, vz, 1)).astype(int)
            sy = (H / 2 - f * view[1] / np.where(ok, vz, 1)).astype(int)
            th, tw = t.shape[:2]
            col = t[np.clip(((1 - v) * th).astype(int), 0, th - 1), np.clip((u * tw).astype(int), 0, tw - 1)] * light[face]
            ok &= (sx >= 0) & (sx < W) & (sy >= 0) & (sy < H)
            for X, Y, Z, C in zip(sx[ok], sy[ok], vz[ok], col[ok]):
                if Z < depth[Y, X]:
                    depth[Y, X] = Z
                    img[Y, X] = C


if __name__ == "__main__":
    render(sys.argv[1], sys.argv[2])
