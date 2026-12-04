"""맵의 환경음을 합성한다: 까마귀, 날아오르는 까마귀, 쇠 삐걱임, 바람.

    python3 tools/make_ambience.py
"""
import json
import pathlib
import sys

import numpy as np

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from make_music import RATE, ROOT, bandpass, env, highpass, lowpass, normalize, reverb, secs, tt, write  # noqa: E402

rng = np.random.default_rng(31)


def caw(pitch=1.0, length=0.32):
    """까마귀 '까악': 거친 톱니파가 빠르게 내려가고, 목 울림(포먼트) 두 개."""
    n = secs(length)
    k = tt(n)
    f0 = (520 + 260 * np.exp(-k * 9)) * pitch * (1 + 0.04 * np.sin(2 * np.pi * 31 * k))
    phase = np.cumsum(f0) / RATE
    buzz = 2 * (phase % 1) - 1 + rng.normal(0, 0.35, n)
    voice = bandpass(buzz, 900 * pitch, 1700 * pitch) * 1.0 + bandpass(buzz, 2300 * pitch, 3400 * pitch) * 0.6
    shape = np.minimum(1, k / 0.02) * np.clip(1 - (k - length * 0.55) / (length * 0.45), 0, 1)
    return voice * shape


def caws(count, pitch):
    out = np.zeros(secs(0.45 * count + 0.8))
    for i in range(count):
        c = caw(pitch * rng.uniform(0.95, 1.05), rng.uniform(0.26, 0.36))
        start = secs(i * rng.uniform(0.38, 0.5))
        out[start:start + len(c)] += c
    return normalize(reverb(out, wet=0.25, size=1.2, loop=False)[: len(out) + secs(0.6)], 0.85)


def flaps(count=10, rate=11):
    """날갯짓: 낮은 바람 덩어리가 빠르게 여러 번."""
    out = np.zeros(secs(count / rate + 0.4))
    for i in range(count):
        n = secs(0.07)
        f = lowpass(rng.normal(0, 1, n), 1200) * env(n, 0.005, 0.025) * (1 - i / count * 0.6)
        start = secs(i / rate * rng.uniform(0.9, 1.1))
        out[start:start + n] += f
    return out


def crow_fly():
    """놀라서 날아오르는 날갯짓 (울음은 어색해서 뺐다)."""
    a = flaps(14)
    b = flaps(8, 9)
    out = np.zeros(len(a) + secs(0.3) + len(b))
    out[:len(a)] += a
    out[len(a) + secs(0.1):len(a) + secs(0.1) + len(b)] += b * 0.6
    return normalize(reverb(out, wet=0.2, size=0.8, loop=False)[:len(out)], 0.9)


def creak(base=140, length=1.6):
    """쇠 삐걱임: 마찰이 붙었다 미끄러지는 펄스가 공명판을 울린다."""
    n = secs(length)
    k = tt(n)
    rate = base * (1 + 0.5 * np.sin(np.pi * k / length)) * rng.uniform(0.8, 1.2)
    phase = np.cumsum(rate) / RATE
    pulses = (np.diff(np.floor(phase), prepend=0) > 0).astype(float)
    pulses *= rng.uniform(0.5, 1.0, n)
    body = np.zeros(n)
    for f, q in [(410, 0.004), (980, 0.003), (1870, 0.002), (3100, 0.0015)]:
        f = f * rng.uniform(0.9, 1.1)
        r = np.exp(-1 / (q * RATE))
        from scipy import signal
        b, a = [1.0], [1, -2 * r * np.cos(2 * np.pi * f / RATE), r * r]
        body += signal.lfilter(b, a, pulses) * (1 - r)
    shape = np.sin(np.pi * np.clip(k / length, 0, 1)) ** 0.6
    return normalize(reverb(highpass(body * shape, 150), wet=0.35, size=1.4, loop=False), 0.8)


def wind(length=7.0):
    n = secs(length)
    k = tt(n)
    noise = rng.normal(0, 1, n)
    gust = np.sin(np.pi * k / length) ** 2 * (0.7 + 0.3 * np.sin(2 * np.pi * k / 2.3))
    low = lowpass(noise, 380) * 1.4
    whistle = bandpass(noise, 600, 900) * (0.25 + 0.25 * np.sin(2 * np.pi * k / 3.1 + 1))
    return normalize((low + whistle) * gust, 0.7)


if __name__ == "__main__":
    sounds = {
        "amb.crow": [("amb/crow1", lambda: caws(2, 1.0)), ("amb/crow2", lambda: caws(3, 0.92)),
                     ("amb/crow3", lambda: caws(1, 1.08))],
        "amb.crow_fly": [("amb/crow_fly1", crow_fly), ("amb/crow_fly2", crow_fly)],
        "amb.creak": [("amb/creak1", lambda: creak(130, 1.6)), ("amb/creak2", lambda: creak(90, 2.4)),
                      ("amb/creak3", lambda: creak(170, 1.1))],
        "amb.wind": [("amb/wind1", lambda: wind(7.0)), ("amb/wind2", lambda: wind(9.5))],
    }
    table = json.loads((ROOT / "sounds.json").read_text(encoding="utf-8"))
    for event, variants in sounds.items():
        entries = []
        for file, make in variants:
            write(ROOT / "sounds" / f"{file}.ogg", make())
            entries.append({"name": f"blockdead:{file}", "attenuation_distance": 48})
        table[event] = {"sounds": entries}
        print(event, len(entries))
    (ROOT / "sounds.json").write_text(json.dumps(table, indent=1) + "\n", encoding="utf-8")
