"""스킬 체크 원 그림(글꼴)을 만든다.

    python3 tools/make_skillcheck.py

원을 24칸(15도씩)으로 나눈다. 바늘은 1틱(0.05초)에 한 칸 움직여 1.2초에 한 바퀴 돈다.
- ring: 회색 원
- zone_NN: NN 칸에서 시작하는 성공 구간. 첫 칸(채운 부분)이 대성공, 뒤 3칸(테두리)이 성공.
- needle_NN: NN 칸을 가리키는 바늘
글자는 흰색이며, 게임에서 글자 색으로 물들인다.
"""
import json
import math
import pathlib

from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead"
SIZE = 128
CELLS = 24
STEP = 360 / CELLS
C = (SIZE - 1) / 2
R_OUT, R_IN = 60, 48

RING, ZONE, NEEDLE, BACK = 0xE000, 0xE100, 0xE200, 0xF000
HEIGHT, ASCENT = 24, 19


def polar(x, y):
    dx, dy = x - C, C - y
    r = math.hypot(dx, dy)
    a = math.degrees(math.atan2(dx, dy)) % 360
    return r, a


def in_arc(a, start, length):
    return (a - start) % 360 < length


def draw(test):
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    px = img.load()
    for y in range(SIZE):
        for x in range(SIZE):
            hits = 0
            for sx in (0.25, 0.75):
                for sy in (0.25, 0.75):
                    r, a = polar(x + sx - 0.5, y + sy - 0.5)
                    hits += 1 if test(r, a) else 0
            if hits:
                px[x, y] = (255, 255, 255, int(255 * hits / 4))
    # 마인크래프트는 글자 폭을 '오른쪽 끝의 보이는 점'까지로 잰다. 그림마다 폭이 달라지면
    # 겹쳐 그릴 때 어긋나므로, 오른쪽 위 모서리에 거의 투명한 점을 찍어 폭을 128로 고정한다.
    px[SIZE - 1, 0] = (255, 255, 255, 1)
    return img


def ring(r, a):
    return 52 <= r <= 56


def zone(start):
    great_start, good_start = start * STEP, (start + 1) * STEP
    def test(r, a):
        if in_arc(a, great_start, STEP) and R_IN <= r <= R_OUT:
            return True
        if in_arc(a, good_start, STEP * 3):
            edge = r_between(r, R_IN, R_IN + 2.5) or r_between(r, R_OUT - 2.5, R_OUT)
            end = R_IN <= r <= R_OUT and ((a - good_start) % 360 > STEP * 3 - 2.5)
            return edge or end
        return False
    return test


def r_between(r, lo, hi):
    return lo <= r <= hi


def needle(cell):
    angle = cell * STEP + STEP / 2
    def test(r, a):
        if not 18 <= r <= 63:
            return False
        diff = (a - angle + 180) % 360 - 180
        return abs(math.radians(diff) * r) <= 2.2
    return test


def save(img, name):
    path = ROOT / "textures" / "font" / "skill" / f"{name}.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path)


def provider(name, char):
    return {"type": "bitmap", "file": f"blockdead:font/skill/{name}.png",
            "ascent": ASCENT, "height": HEIGHT, "chars": [chr(char)]}


if __name__ == "__main__":
    providers = []
    save(draw(ring), "ring")
    providers.append(provider("ring", RING))
    for i in range(CELLS):
        save(draw(zone(i)), f"zone_{i:02d}")
        providers.append(provider(f"zone_{i:02d}", ZONE + i))
        save(draw(needle(i)), f"needle_{i:02d}")
        providers.append(provider(f"needle_{i:02d}", NEEDLE + i))
    # 글자 하나 폭(HEIGHT + 1)만큼 뒤로 가서 겹쳐 그린다.
    providers.append({"type": "space", "advances": {chr(BACK): -(HEIGHT + 1)}})
    font = ROOT / "font" / "skill.json"
    font.parent.mkdir(parents=True, exist_ok=True)
    font.write_text(json.dumps({"providers": providers}, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print("ok", len(providers))
