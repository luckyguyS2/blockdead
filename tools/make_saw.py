"""전기톱 소리를 합성한다: 시동(2초간 올라감), 돌진(반복), 맞힘(갈아 버림), 부딪힘(쇠 쾅 + 엔진 털털).

    python3 tools/make_saw.py
"""
import json
import pathlib
import sys

import numpy as np

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from make_music import RATE, ROOT, bandpass, env, highpass, lowpass, metal, normalize, reverb, secs, tt, write  # noqa: E402

rng = np.random.default_rng(44)


def engine(rpm_curve, n, rough=0.35):
    """2행정 엔진: 회전수 곡선을 따라 폭발 펄스를 놓고, 배기음과 체인 소리를 더한다."""
    freq = rpm_curve / 60.0  # 초당 폭발 수
    phase = np.cumsum(freq) / RATE
    fire = (np.diff(np.floor(phase), prepend=0) > 0).astype(float)
    fire *= rng.uniform(0.6, 1.0, n)
    # 폭발 한 번의 모양: 짧은 감쇠 공명
    from scipy import signal
    pulse = np.zeros(n)
    for f, d, a in [(180, 0.012, 1.0), (620, 0.006, 3.0), (1450, 0.003, 4.0), (2600, 0.002, 3.0)]:
        r = np.exp(-1 / (d * RATE))
        b, c = [1.0], [1, -2 * r * np.cos(2 * np.pi * f / RATE), r * r]
        pulse += signal.lfilter(b, c, fire) * a * (1 - r) * 40
    buzz = 2 * (phase % 1) - 1
    exhaust = bandpass(buzz + rng.normal(0, rough, n), 300, 4000) * 4.0
    chain = highpass(rng.normal(0, 1, n), 3500) * 0.12 * np.clip((rpm_curve - 3000) / 6000, 0, 1)
    return pulse + exhaust + chain


def rev():
    n = secs(2.0)
    k = tt(n)
    rpm = 2200 + 7800 * (k / 2.0) ** 1.6 + 600 * np.sin(2 * np.pi * 3 * k) * (k < 1.2)
    out = engine(rpm, n) * np.minimum(1, k / 0.05)
    return normalize(out, 0.9)


def run():
    """돌진 중 반복음. 1.4초짜리를 1.25초마다 다시 틀어 앞뒤 0.15초가 겹치며 이어진다."""
    n = secs(1.4)
    rpm = 10500 + 250 * np.sin(2 * np.pi * 2 * tt(n))
    out = engine(rpm, n, rough=0.25)
    m = secs(0.15)
    edge = np.sin(np.linspace(0, np.pi / 2, m)) ** 2
    out[:m] *= edge
    out[-m:] *= edge[::-1]
    return normalize(out, 0.9)


def hit():
    n = secs(1.2)
    k = tt(n)
    rpm = 10500 - 4500 * np.exp(-((k - 0.3) / 0.25) ** 2)  # 살에 걸려 회전이 떨어졌다 올라감
    grind = engine(rpm, n, rough=0.6) * env(n, 0.005, 0.9)
    thud = np.sin(2 * np.pi * (60 + 50 * np.exp(-k * 20)) * k) * env(n, 0.002, 0.15) * 1.5
    wet = lowpass(rng.normal(0, 1, n), 700) * env(n, 0.01, 0.25) * 0.8
    return normalize(grind + thud + wet, 0.95)


def bump():
    n = secs(1.6)
    k = tt(n)
    clang = np.zeros(n)
    m = secs(1.2)
    clang[:m] = metal(240) * 1.2
    crash = lowpass(rng.normal(0, 1, n), 2500) * env(n, 0.001, 0.06) * 2
    rpm = np.maximum(1500, 9000 * np.exp(-k * 3))
    sputter = engine(rpm, n, rough=0.8) * env(n, 0.01, 0.6) * (rng.random(n) > 0.15) * 0.6
    return normalize(reverb(clang + crash + sputter, wet=0.25, size=1.0, loop=False)[:n], 0.95)


if __name__ == "__main__":
    table = json.loads((ROOT / "sounds.json").read_text(encoding="utf-8"))
    for event, file, make, distance in [("power.saw_rev", "power/saw_rev", rev, 48),
                                         ("power.saw_run", "power/saw_run", run, 48),
                                         ("power.saw_hit", "power/saw_hit", hit, 32),
                                         ("power.saw_bump", "power/saw_bump", bump, 32)]:
        write(ROOT / "sounds" / f"{file}.ogg", make())
        table[event] = {"sounds": [{"name": f"blockdead:{file}", "attenuation_distance": distance}]}
        print(event)
    (ROOT / "sounds.json").write_text(json.dumps(table, indent=1) + "\n", encoding="utf-8")
