"""리소스팩 소리를 합성해 ogg 로 만든다 (numpy + ffmpeg).

    python3 tools/make_sounds.py
"""
import json
import pathlib
import subprocess
import tempfile

import numpy as np

RATE = 44100
ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead"
rng = np.random.default_rng(7)


def t(seconds):
    return np.arange(int(seconds * RATE)) / RATE


def lowpass(x, cutoff):
    a = np.exp(-2 * np.pi * cutoff / RATE)
    y = np.empty_like(x)
    acc = 0.0
    for i, v in enumerate(x):
        acc = (1 - a) * v + a * acc
        y[i] = acc
    return y


def highpass(x, cutoff):
    return x - lowpass(x, cutoff)


def env(n, attack, decay):
    tt = np.arange(n) / RATE
    return np.minimum(1, tt / max(attack, 1e-4)) * np.exp(-tt / decay)


def place(out, sound, at):
    start = int(at * RATE)
    end = min(len(out), start + len(sound))
    out[start:end] += sound[: end - start]


def normalize(x, peak=0.9):
    return x / (np.abs(x).max() + 1e-9) * peak if np.abs(x).max() > 0 else x


def engine_run():
    """수리 중 엔진: 낮은 폭발음이 초당 9번, 그 사이 밸브 딸깍임, 바닥 웅웅거림."""
    length = 1.0
    out = np.zeros(int(length * RATE))
    for i in range(9):
        n = int(0.11 * RATE)
        tt = np.arange(n) / RATE
        thump = np.sin(2 * np.pi * (55 + 25 * np.exp(-tt * 40)) * tt) * env(n, 0.002, 0.035)
        burst = lowpass(rng.normal(0, 1, n), 500) * env(n, 0.001, 0.02) * 2.5
        place(out, thump + burst, i / 9)
        clack = highpass(rng.normal(0, 1, int(0.02 * RATE)), 2500) * env(int(0.02 * RATE), 0.0005, 0.004) * 0.4
        place(out, clack, i / 9 + 0.055)
    rumble = lowpass(rng.normal(0, 1, len(out)), 120) * 3
    hum = np.sin(2 * np.pi * 37 * t(length)) * 0.15
    out = out + rumble + hum
    fade = int(0.01 * RATE)
    out[:fade] *= np.linspace(0, 1, fade)
    out[-fade:] *= np.linspace(1, 0, fade)
    return normalize(out, 0.8)


def gen_done():
    """완료: 쾅 하는 금속음 뒤 전기가 들어오며 웅 하고 올라가는 소리."""
    length = 2.6
    tt = t(length)
    out = np.zeros_like(tt)
    n = int(0.8 * RATE)
    k = np.arange(n) / RATE
    clunk = np.sin(2 * np.pi * 48 * k) * env(n, 0.002, 0.12) * 1.4
    ring = sum(np.sin(2 * np.pi * f * k) * a for f, a in [(310, 0.5), (523, 0.35), (811, 0.25), (1290, 0.15)])
    clunk += ring * env(n, 0.001, 0.25) * 0.6
    clunk += lowpass(rng.normal(0, 1, n), 900) * env(n, 0.001, 0.03) * 3
    place(out, clunk, 0)
    swell = np.clip((tt - 0.3) / 1.2, 0, 1)
    freq = 45 + 15 * swell
    phase = 2 * np.pi * np.cumsum(freq) / RATE
    hum = sum(np.sin(phase * h) / h for h in range(1, 8)) * swell * np.exp(-np.clip(tt - 1.8, 0, None) * 2.5)
    buzz = highpass(rng.normal(0, 1, len(tt)), 3000) * 0.05 * swell
    out += hum * 0.7 + buzz
    return normalize(out)


def skill_warn():
    """스킬 체크 경고: 맑은 '딩'."""
    k = t(0.7)
    tone = np.sin(2 * np.pi * 1568 * k) + 0.4 * np.sin(2 * np.pi * 3136 * k) + 0.15 * np.sin(2 * np.pi * 4704 * k)
    return normalize(tone * env(len(k), 0.002, 0.18), 0.7)


def skill_great():
    """대성공: 빠르게 올라가는 두 음."""
    out = np.zeros(int(0.6 * RATE))
    for at, f in [(0, 1319), (0.07, 1976)]:
        k = t(0.45)
        tone = np.sin(2 * np.pi * f * k) + 0.3 * np.sin(2 * np.pi * 2 * f * k)
        place(out, tone * env(len(k), 0.002, 0.12), at)
    return normalize(out, 0.75)


def skill_good():
    """성공: 또렷한 '틱' 한 번과 짧은 울림."""
    k = t(0.35)
    tone = np.sin(2 * np.pi * 1046 * k) + 0.35 * np.sin(2 * np.pi * 2093 * k)
    click = highpass(rng.normal(0, 1, len(k)), 2500) * env(len(k), 0.0005, 0.006) * 0.8
    return normalize(tone * env(len(k), 0.002, 0.07) + click, 0.75)


def skill_fail():
    """실패: 발전기가 '펑' 하고 터지며 쇳소리와 지글거림."""
    length = 1.4
    n = int(length * RATE)
    k = np.arange(n) / RATE
    bang = lowpass(rng.normal(0, 1, n), 700) * env(n, 0.001, 0.12) * 4
    crack = highpass(rng.normal(0, 1, n), 1800) * env(n, 0.0005, 0.03)
    thump = np.sin(2 * np.pi * (40 + 60 * np.exp(-k * 30)) * k) * env(n, 0.001, 0.15) * 1.2
    ring = sum(np.sin(2 * np.pi * f * k) for f in (420, 663, 977)) * env(n, 0.003, 0.3) * 0.15
    sizzle = highpass(rng.normal(0, 1, n), 4000) * (rng.random(n) < 0.02) * env(n, 0.05, 0.4) * 2
    return normalize(bang + crack + thump + ring + sizzle)


def gen_kick():
    """살인마가 발전기를 부술 때: 둔탁한 쇠 부딪힘과 긁힘."""
    n = int(0.9 * RATE)
    k = np.arange(n) / RATE
    hit = lowpass(rng.normal(0, 1, n), 1500) * env(n, 0.001, 0.05) * 3
    clang = sum(np.sin(2 * np.pi * f * k) * a for f, a in [(180, 1), (397, 0.6), (611, 0.4), (1043, 0.2)])
    scrape = highpass(rng.normal(0, 1, n), 1200) * env(n, 0.05, 0.25) * 0.4
    return normalize(hit + clang * env(n, 0.001, 0.35) * 0.5 + scrape)


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(suffix=".raw") as raw:
        raw.write(data.astype(np.float32).tobytes())
        raw.flush()
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "f32le", "-ar", str(RATE), "-ac", "1",
                        "-i", raw.name, "-c:a", "libvorbis", "-q:a", "5", str(path)], check=True)


if __name__ == "__main__":
    sounds = {
        "gen.run": ("gen/run", engine_run, 20),
        "gen.done": ("gen/done", gen_done, 48),
        "gen.kick": ("gen/kick", gen_kick, 32),
        "skill.warn": ("skill/warn", skill_warn, 8),
        "skill.great": ("skill/great", skill_great, 8),
        "skill.good": ("skill/good", skill_good, 8),
        "skill.fail": ("skill/fail", skill_fail, 40),
        "silent": ("silent", lambda: np.zeros(int(0.05 * RATE)), 1),
    }
    table = {}
    for event, (file, make, distance) in sounds.items():
        write(ROOT / "sounds" / f"{file}.ogg", make())
        table[event] = {"sounds": [{"name": f"blockdead:{file}", "attenuation_distance": distance}]}
    (ROOT / "sounds.json").write_text(json.dumps(table, indent=1) + "\n", encoding="utf-8")
    print("ok", list(table))
