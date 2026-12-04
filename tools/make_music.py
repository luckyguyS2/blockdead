"""배경음악을 합성해 ogg 로 만든다 (numpy + scipy + ffmpeg). 저작권 걱정 없는 직접 만든 소리.

    python3 tools/make_music.py            # 리소스팩에 쓰고 sounds.json 에 더한다
    python3 tools/make_music.py preview    # 미리듣기 mp3 한 개도 만든다

곡 (모두 끊김 없이 반복되게 만든다):
  music.tr1   공포 반경 바깥쪽: 느린 심장, 낮은 울림              4.8초
  music.tr2   공포 반경 중간: 빨라진 심장, 떨리는 낮은 현악        4.8초
  music.tr3   공포 반경 안쪽: 아주 빠른 심장, 불협화음, 쇳소리     4.8초
  music.chase 추격: 150 BPM 북, 현악 반복음, 금관 찌르기           6.4초
  music.chase_start 추격 시작 순간의 '쾅'
  music.lobby 모닥불: 느린 화음과 뜯는 현                         32초
"""
import json
import pathlib
import subprocess
import sys
import tempfile

import numpy as np
from scipy import signal

RATE = 44100
ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead"
rng = np.random.default_rng(26)


def secs(n):
    return int(round(n * RATE))


def tt(n):
    return np.arange(n) / RATE


def lowpass(x, cutoff, order=2):
    b, a = signal.butter(order, min(cutoff, RATE / 2 - 100) / (RATE / 2), "low")
    return signal.lfilter(b, a, x)


def highpass(x, cutoff, order=2):
    b, a = signal.butter(order, cutoff / (RATE / 2), "high")
    return signal.lfilter(b, a, x)


def bandpass(x, low, high, order=2):
    b, a = signal.butter(order, [low / (RATE / 2), high / (RATE / 2)], "band")
    return signal.lfilter(b, a, x)


def env(n, attack, decay):
    k = tt(n)
    return np.minimum(1, k / max(attack, 1e-4)) * np.exp(-k / decay)


def adsr(n, attack, release):
    k = tt(n)
    e = np.minimum(1, k / max(attack, 1e-4))
    rel = secs(release)
    if rel > 0 and rel < n:
        e[-rel:] *= np.linspace(1, 0, rel)
    return e


def saw(freq, n, detune=0.0):
    k = tt(n)
    out = np.zeros(n)
    for d in (-detune, 0, detune):
        f = freq * (1 + d)
        out += 2 * ((k * f + rng.random()) % 1) - 1
    return out / 3


def note(name):
    names = {"C": 0, "C#": 1, "Db": 1, "D": 2, "D#": 3, "Eb": 3, "E": 4, "F": 5, "F#": 6, "Gb": 6,
             "G": 7, "G#": 8, "Ab": 8, "A": 9, "A#": 10, "Bb": 10, "B": 11}
    pitch, octave = name[:-1], int(name[-1])
    midi = 12 * (octave + 1) + names[pitch]
    return 440 * 2 ** ((midi - 69) / 12)


def place(out, sound, at):
    """at 초에 sound 를 더한다. 끝을 넘으면 앞으로 감아 반복이 매끄럽게 이어지게 한다."""
    start = secs(at) % len(out)
    for i in range(0, len(sound), len(out)):
        chunk = sound[i:i + len(out)]
        end = start + len(chunk)
        if end <= len(out):
            out[start:end] += chunk
        else:
            cut = len(out) - start
            out[start:] += chunk[:cut]
            out[:end - len(out)] += chunk[cut:]


def reverb(x, wet=0.3, size=1.0, loop=True):
    """간단한 슈뢰더 잔향. loop 면 꼬리를 앞으로 감는다."""
    pad = np.concatenate([x, np.zeros(secs(2.5 * size))])
    out = np.zeros_like(pad)
    for delay, gain in [(0.0297, 0.80), (0.0371, 0.78), (0.0411, 0.76), (0.0437, 0.74)]:
        d = secs(delay * size)
        a = np.zeros(d + 1)
        a[0] = 1
        a[d] = -gain
        out += signal.lfilter([1], a, pad)
    for delay, gain in [(0.005, 0.7), (0.0017, 0.7)]:
        d = secs(delay)
        b = np.zeros(d + 1)
        b[0] = -gain
        b[d] = 1
        a = np.zeros(d + 1)
        a[0] = 1
        a[d] = -gain
        out = signal.lfilter(b, a, out)
    out = lowpass(out, 5000) * wet / 4
    if loop:
        result = x.copy()
        place(result, out, 0)
        return result
    return np.concatenate([x, np.zeros(len(pad) - len(x))]) + out


def stereo(left, right=None, width=0.0):
    right = left if right is None else right
    mid = (left + right) / 2
    side = (left - right) / 2 * (1 + width)
    return np.stack([mid + side, mid - side], axis=1)


def wide(x, ms=12):
    """한 소리를 살짝 다른 시간으로 좌우에 놓아 넓게 들리게."""
    d = secs(ms / 1000)
    right = np.roll(x, d)
    return stereo(x, right)


def normalize(x, peak=0.85):
    m = np.abs(x).max()
    return x / m * peak if m > 0 else x


# ------------------------------------------------------------------ 악기

def heartbeat(strength=1.0):
    """'쿵-쿵' 한 번. 낮은 사인 두 번과 몸통 울림."""
    n = secs(0.5)
    k = tt(n)
    out = np.zeros(n)
    for at, amp in [(0.0, 1.0), (0.16, 0.7)]:
        m = secs(0.22)
        kk = tt(m)
        beat = np.sin(2 * np.pi * (48 + 30 * np.exp(-kk * 30)) * kk) * env(m, 0.004, 0.07)
        thud = lowpass(rng.normal(0, 1, m), 180) * env(m, 0.002, 0.03) * 1.2
        start = secs(at)
        out[start:start + m] += (beat + thud)[: n - start] * amp
    return out * strength


def drone(freqs, n, cutoff=300, wobble=0.15):
    out = np.zeros(n)
    for f in freqs:
        out += saw(f, n, detune=0.004)
    lfo = 1 + wobble * np.sin(2 * np.pi * 0.21 * tt(n) + rng.random() * 6)
    return lowpass(out, cutoff) * lfo


def taiko(size=1.0):
    n = secs(0.6)
    k = tt(n)
    body = np.sin(2 * np.pi * (70 * size + 60 * np.exp(-k * 25)) * k) * env(n, 0.002, 0.18)
    skin = lowpass(rng.normal(0, 1, n), 900) * env(n, 0.001, 0.025) * 1.5
    return body + skin


def hit_noise(decay=0.08, low=800, high=6000):
    n = secs(0.3)
    return bandpass(rng.normal(0, 1, n), low, high) * env(n, 0.001, decay)


def metal(freq=310):
    n = secs(1.2)
    k = tt(n)
    partials = [(1, 1), (2.76, 0.6), (5.40, 0.4), (8.93, 0.25), (13.3, 0.12)]
    out = sum(np.sin(2 * np.pi * freq * r * k + rng.random() * 6) * a * np.exp(-k * (2 + r)) for r, a in partials)
    return out * env(n, 0.001, 0.6)


def strings(freq, n, cutoff=2200, tremolo=0.0):
    tone = saw(freq, n, detune=0.006)
    tone = bandpass(tone, max(60, freq * 0.8), cutoff)
    if tremolo:
        tone *= 0.6 + 0.4 * np.abs(np.sin(np.pi * tremolo * tt(n)))
    return tone


def pluck(freq, seconds=2.5, bright=0.5):
    """카플러스-스트롱: 뜯는 현 (기타 비슷)."""
    n = secs(seconds)
    period = max(2, int(RATE / freq))
    buf = rng.uniform(-1, 1, period)
    out = np.zeros(n)
    for i in range(n):
        v = buf[i % period]
        out[i] = v
        buf[i % period] = 0.996 * (bright * v + (1 - bright) * buf[(i + 1) % period])
    return lowpass(out, 3500)


def pad(freqs, n, cutoff=900):
    out = np.zeros(n)
    for f in freqs:
        out += saw(f, n, detune=0.003) * 0.5 + np.sin(2 * np.pi * f * tt(n)) * 0.5
    return lowpass(out, cutoff) * adsr(n, 1.2, 1.5)


# ------------------------------------------------------------------ 곡

LOOP = 4.8  # 공포 반경 세 겹은 길이를 같게 해서 바꿔 끼워도 박자가 맞게


def terror(level):
    n = secs(LOOP)
    out = np.zeros(n)
    beats = {1: 6, 2: 8, 3: 12}[level]
    for i in range(beats):
        place(out, heartbeat(0.55 + 0.2 * level), i * LOOP / beats)
    base = note("D1")
    low = drone([base, base * 1.5], n, cutoff=180 + 80 * level, wobble=0.25) * (0.35 + 0.1 * level)
    out += low
    if level >= 2:
        cluster = strings(note("D2"), n, cutoff=900, tremolo=6) + strings(note("Eb2"), n, cutoff=900, tremolo=6.5)
        out += cluster * (0.10 if level == 2 else 0.16)
    if level >= 3:
        screech = strings(note("Ab4"), n, cutoff=5000, tremolo=11) + strings(note("D5"), n, cutoff=6000, tremolo=13)
        swell = 0.5 + 0.5 * np.sin(2 * np.pi * tt(n) / LOOP - np.pi / 2)
        out += highpass(screech, 900) * swell * 0.07
        for at in (0.0, 2.4):
            place(out, metal(270 if at == 0 else 255) * 0.25, at)
    mono = normalize(reverb(out, wet=0.35, size=1.3), 0.8 if level < 3 else 0.88)
    return wide(mono, 9)


def chase():
    bpm = 150
    beat = 60 / bpm
    bars = 4
    n = secs(bars * 4 * beat)
    left = np.zeros(n)
    right = np.zeros(n)
    # 북: 쿵 . 쿵쿵 . 쿵 . . (한 마디 8분음표 8칸)
    pattern = [1, 0, 1, 1, 0, 1, 0, 0.6]
    for bar in range(bars):
        for i, hit in enumerate(pattern):
            if hit:
                d = taiko(1.0 if i % 4 == 0 else 1.3) * hit
                at = (bar * 8 + i) * beat / 2
                place(left, d, at)
                place(right, d, at + 0.004)
        for i in (2, 6):  # 스네어 비슷한 잡음
            at = (bar * 8 + i) * beat / 2
            place(left, hit_noise(0.09, 1200, 7000) * 0.35, at)
            place(right, hit_noise(0.09, 1200, 7000) * 0.35, at)
    # 현악 반복음 (16분음표): 프리지안의 반음 긴장
    riff = ["D3", "Eb3", "D3", "F3", "D3", "Eb3", "C3", "D3"] * 2
    sixteenth = beat / 4
    for bar in range(bars):
        shift = 1.0 if bar < 2 else (2 ** (1 / 12) if bar == 2 else 2 ** (3 / 12))
        for i, name in enumerate(riff):
            m = secs(sixteenth * 0.95)
            s = strings(note(name) * shift, m, cutoff=3000) * adsr(m, 0.005, 0.03)
            at = bar * 4 * beat + i * sixteenth
            place(left if i % 2 == 0 else right, s * 0.32, at)
            place(right if i % 2 == 0 else left, s * 0.18, at + 0.01)
    # 금관 찌르기: 마디 첫 박 낮은 삼전음
    for bar in range(bars):
        m = secs(beat * 1.6)
        chord = (saw(note("D2"), m, 0.004) + saw(note("Ab2"), m, 0.004) + saw(note("D3"), m, 0.004))
        open_ = np.exp(-tt(m) * 3)  # 처음엔 밝다가 어두워진다
        brass = (lowpass(chord, 1600) * open_ + lowpass(chord, 700) * (1 - open_)) * adsr(m, 0.02, 0.4) * env(m, 0.01, 0.9)
        place(left, brass * 0.5, bar * 4 * beat)
        place(right, brass * 0.5, bar * 4 * beat + 0.006)
    # 낮은 울림 깔기
    base = drone([note("D1"), note("D2")], n, cutoff=160, wobble=0.1) * 0.35
    left += base
    right += base
    # 마지막 마디 끝에 올라가는 잡음
    m = secs(beat * 2)
    riser = bandpass(rng.normal(0, 1, m), 1500, 6000) * np.linspace(0, 1, m) ** 2 * 0.18
    place(left, riser, n / RATE - beat * 2)
    place(right, riser, n / RATE - beat * 2)
    left = reverb(left, wet=0.25, size=0.9)
    right = reverb(right, wet=0.25, size=0.95)
    st = np.stack([left, right], axis=1)
    return normalize(st, 0.9)


def chase_start():
    n = secs(2.2)
    k = tt(n)
    swell = highpass(rng.normal(0, 1, n), 500) * np.minimum(1, k / 0.35) ** 3 * (k < 0.35) * 0.6
    out = swell.copy()
    boom = np.zeros(n)
    m = secs(1.8)
    kk = tt(m)
    hit = (np.sin(2 * np.pi * (45 + 80 * np.exp(-kk * 18)) * kk) * env(m, 0.002, 0.5)
           + lowpass(rng.normal(0, 1, m), 400) * env(m, 0.001, 0.08) * 1.5
           + np.pad(metal(190), (0, max(0, m - secs(1.2))))[:m] * 0.4)
    place(boom, hit, 0.35)
    out += boom
    out = reverb(out, wet=0.45, size=1.5, loop=False)[:n]
    return wide(normalize(out, 0.9), 14)


def lobby():
    bpm = 60
    beat = 60 / bpm
    n = secs(32)
    left = np.zeros(n)
    right = np.zeros(n)
    # D 단조: Dm(add9) - Bb - F/A - C (각 8박)
    chords = [["D3", "A3", "E4", "F4"], ["Bb2", "F3", "D4", "A4"], ["A2", "F3", "C4", "A4"], ["C3", "G3", "E4", "G4"]]
    for i, ch in enumerate(chords):
        m = secs(8 * beat + 1.5)
        p = pad([note(x) for x in ch], m, cutoff=600) * 0.11
        place(left, p, i * 8 * beat)
        place(right, p * 0.9, i * 8 * beat + 0.015)
    # 뜯는 현: 화음을 천천히 하나씩 짚는다. 마지막 마디는 쉬어 숨을 둔다.
    arps = [["D4", "A4", "F4", "E5", "D5", "A4"], ["Bb3", "F4", "D5", "C5", "A4", "F4"],
            ["A3", "C5", "F4", "A4", "G4", "F4"], ["C4", "G4", "E5", "D5", "G4"]]
    for i, arp in enumerate(arps):
        for j, name in enumerate(arp):
            at = i * 8 * beat + j * 1.25 + (0.05 if j % 2 else 0)
            s = pluck(note(name), 3.2, bright=0.45) * (0.75 if j else 0.9)
            place(left if j % 2 else right, s, at)
            place(right if j % 2 else left, s * 0.5, at + 0.02)
    # 아주 낮은 바람 소리
    wind = lowpass(rng.normal(0, 1, n), 350) * (0.5 + 0.5 * np.sin(2 * np.pi * tt(n) / 16)) * 0.08
    left += wind
    right += np.roll(wind, secs(0.7))
    left = reverb(left, wet=0.5, size=1.6)
    right = reverb(right, wet=0.5, size=1.7)
    return normalize(np.stack([left, right], axis=1), 0.75)


# ------------------------------------------------------------------ 쓰기

def write(path, data, fmt="ogg"):
    path.parent.mkdir(parents=True, exist_ok=True)
    channels = 1 if data.ndim == 1 else data.shape[1]
    with tempfile.NamedTemporaryFile(suffix=".raw") as raw:
        raw.write(data.astype(np.float32).tobytes())
        raw.flush()
        codec = ["-c:a", "libvorbis", "-q:a", "5"] if fmt == "ogg" else ["-c:a", "libmp3lame", "-q:a", "2"]
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "f32le", "-ar", str(RATE), "-ac", str(channels),
                        "-i", raw.name, *codec, str(path)], check=True)


TRACKS = {
    "music.tr1": ("music/terror1", lambda: terror(1), False),
    "music.tr2": ("music/terror2", lambda: terror(2), False),
    "music.tr3": ("music/terror3", lambda: terror(3), False),
    "music.chase_start": ("music/chase_start", chase_start, False),
    # 로비와 추격은 Suno 곡으로 바꿨다 (tools/import_music.py). 합성 버전은 미리듣기에만 쓴다.
}
PREVIEW_ONLY = {"music.chase": chase, "music.lobby": lobby}

if __name__ == "__main__":
    made = {}
    for event, (file, make, stream) in TRACKS.items():
        data = make()
        made[event] = data
        write(ROOT / "sounds" / f"{file}.ogg", data)
        print(event, round(len(data) / RATE, 2), "초")
    table = json.loads((ROOT / "sounds.json").read_text(encoding="utf-8"))
    for event, (file, _, stream) in TRACKS.items():
        entry = {"name": f"blockdead:{file}"}
        if stream:
            entry["stream"] = True
        table[event] = {"sounds": [entry]}
    (ROOT / "sounds.json").write_text(json.dumps(table, indent=1) + "\n", encoding="utf-8")
    if len(sys.argv) > 1 and sys.argv[1] == "preview":
        for event, make in PREVIEW_ONLY.items():
            made[event] = make()
        def st(x):
            return x if x.ndim == 2 else np.stack([x, x], axis=1)
        gap = np.zeros((secs(0.8), 2))
        parts = [st(made["music.lobby"])[: secs(20)], gap]
        for lvl in ("music.tr1", "music.tr2", "music.tr3"):
            parts += [np.concatenate([st(made[lvl])] * 2), gap]
        parts += [st(made["music.chase_start"]), np.concatenate([st(made["music.chase"])] * 3)]
        out = pathlib.Path(sys.argv[2] if len(sys.argv) > 2 else "preview.mp3")
        write(out, np.concatenate(parts), fmt="mp3")
        print("미리듣기:", out)
