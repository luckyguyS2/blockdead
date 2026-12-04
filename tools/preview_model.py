"""모델 미리보기 (텍스처, 깊이 버퍼, 평행 투영).

    python3 tools/preview_model.py generator_done out.png [yaw도] [pitch도]
"""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image

PACK = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets"
VANILLA = {"block/black_concrete": (25, 25, 28), "block/redstone_lamp": (120, 80, 40),
           "block/redstone_lamp_on": (250, 210, 120), "block/red_concrete": (150, 30, 30),
           "block/lime_concrete": (90, 170, 30), "block/gray_concrete": (55, 58, 62),
           "block/iron_block": (215, 215, 215), "block/polished_blackstone": (52, 46, 56),
           "block/dark_oak_log": (60, 45, 28), "block/dark_oak_log_top": (80, 62, 40),
           "block/oak_planks": (162, 130, 78), "block/spruce_planks": (104, 78, 48),
           "block/smooth_stone": (158, 158, 158), "block/smooth_basalt": (72, 72, 78),
           "block/red_terracotta": (143, 61, 46)}


def texture(ref):
    ns, path = ref.split(":")
    file = PACK / ns / "textures" / f"{path}.png"
    if file.exists():
        return np.asarray(Image.open(file).convert("RGB"), dtype=np.float32)
    return np.full((16, 16, 3), VANILLA.get(path, (200, 0, 200)), dtype=np.float32)


def render(name, out, yaw=-35, pitch=28, size=520):
    model = json.loads((PACK / "blockdead" / "models" / "item" / f"{name}.json").read_text())
    texs = {k: texture(v) for k, v in model["textures"].items()}
    ya, pa = math.radians(yaw), math.radians(pitch)
    cy, sy, cp, sp = math.cos(ya), math.sin(ya), math.cos(pa), math.sin(pa)
    scale = size / 56
    img = np.zeros((size, size, 3), dtype=np.float32) + (32, 34, 42)
    depth = np.full((size, size), np.inf)
    light = {"up": 1.0, "down": 0.5, "north": 0.8, "south": 0.8, "east": 0.62, "west": 0.62}
    for e in model["elements"]:
        (x1, y1, z1), (x2, y2, z2) = e["from"], e["to"]
        quads = {
            "up": ((x1, y2, z1), (x2 - x1, 0, 0), (0, 0, z2 - z1)),
            "down": ((x1, y1, z1), (x2 - x1, 0, 0), (0, 0, z2 - z1)),
            "north": ((x1, y1, z1), (x2 - x1, 0, 0), (0, y2 - y1, 0)),
            "south": ((x1, y1, z2), (x2 - x1, 0, 0), (0, y2 - y1, 0)),
            "west": ((x1, y1, z1), (0, 0, z2 - z1), (0, y2 - y1, 0)),
            "east": ((x2, y1, z1), (0, 0, z2 - z1), (0, y2 - y1, 0)),
        }
        for face, (o, a, b) in quads.items():
            info = e["faces"].get(face)
            if not info:
                continue
            tex = texs[info["texture"][1:]]
            la, lb = np.linalg.norm(a), np.linalg.norm(b)
            na, nb = max(2, int(la * scale * 1.6)), max(2, int(lb * scale * 1.6))
            u, v = np.meshgrid(np.linspace(0, 1, na), np.linspace(0, 1, nb))
            px = o[0] + a[0] * u + b[0] * v - 16
            py = o[1] + a[1] * u + b[1] * v - 12
            pz = o[2] + a[2] * u + b[2] * v - 8
            rx = px * cy - pz * sy
            rz = px * sy + pz * cy
            ry = py * cp - rz * sp
            dz = rz * cp + py * sp
            sx = (size / 2 + rx * scale).astype(int)
            sy_ = (size * 0.58 - ry * scale).astype(int)
            th, tw = tex.shape[:2]
            tu = np.clip((u * tw).astype(int), 0, tw - 1)
            tv = np.clip(((1 - v) * th).astype(int), 0, th - 1)
            colors = tex[tv, tu] * light[face]
            ok = (sx >= 0) & (sx < size) & (sy_ >= 0) & (sy_ < size)
            for X, Y, Z, C in zip(sx[ok], sy_[ok], dz[ok], colors[ok]):
                if Z < depth[Y, X]:
                    depth[Y, X] = Z
                    img[Y, X] = C
    Image.fromarray(img.clip(0, 255).astype(np.uint8)).save(out)


if __name__ == "__main__":
    args = sys.argv[1:]
    render(args[0], args[1], *(float(a) for a in args[2:4]))
