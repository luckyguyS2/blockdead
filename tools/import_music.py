"""Suno 로 만든 곡을 리소스팩 소리로 바꾼다: 자르기, 크기 맞추기, 끊김 없는 반복 만들기.

    python3 tools/import_music.py 로비.mp3 추격.mp3 배경.mp3 엔드게임.mp3

각 곡은 앞뒤를 자르고, 끝과 처음을 겹쳐(크로스페이드) 반복해도 이음매가 들리지 않게 만든다.
출력 길이(틱)는 Music.java 의 LENGTH 와 맞춰야 한다 (마지막에 출력한다).
원곡 파일(mp3)은 저장소에 넣지 않는다. 곡은 Suno 무료 플랜으로 만든 비상업용이다.
"""
import json
import pathlib
import subprocess
import sys
import tempfile

import numpy as np

RATE = 44100
ROOT = pathlib.Path(__file__).resolve().parent.parent / "resourcepack" / "assets" / "blockdead"

# 소리 이름, 출력 파일, 쓸 구간(초), 겹치는 길이(초), 목표 크기(RMS dBFS)
PLAN = [
    ("music.lobby", "music/lobby", (0.3, 176.5), 5.0, -20.0),
    ("music.chase", "music/chase", (0.0, 127.6), 2.5, -17.0),
    ("music.ambient", "music/ambient", (0.9, 94.0), 6.0, -21.0),
    ("music.endgame", "music/endgame", (0.0, 135.0), 4.0, -17.0),
]


def decode(path):
    raw = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", str(path), "-f", "f32le", "-ac", "2", "-ar", str(RATE),
                          "-"], check=True, capture_output=True).stdout
    return np.frombuffer(raw, dtype=np.float32).reshape(-1, 2).astype(np.float64)


def encode(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(suffix=".raw") as raw:
        raw.write(data.astype(np.float32).tobytes())
        raw.flush()
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "f32le", "-ar", str(RATE), "-ac", "2",
                        "-i", raw.name, "-c:a", "libvorbis", "-q:a", "3", str(path)], check=True)


def seamless(x, fade):
    """끝 fade 초를 처음에 겹친다. 결과를 이어 붙이면 이음매가 없다."""
    n = int(fade * RATE)
    head, body, tail = x[:n], x[n:-n], x[-n:]
    curve = np.sin(np.linspace(0, np.pi / 2, n))[:, None]  # 같은 힘 크로스페이드
    blended = head * curve + tail * np.cos(np.linspace(0, np.pi / 2, n))[:, None]
    return np.concatenate([blended, body])


def level(x, target_db):
    rms = np.sqrt(np.mean(x ** 2)) + 1e-12
    x = x * (10 ** (target_db / 20) / rms)
    peak = np.abs(x).max()
    if peak > 0.95:  # 넘치는 곳만 부드럽게 눌러 준다
        x = np.tanh(x / 0.95) * 0.95
    return x


if __name__ == "__main__":
    files = sys.argv[1:]
    if len(files) != len(PLAN):
        sys.exit("곡 4개를 순서대로: 로비 추격 배경 엔드게임")
    table = json.loads((ROOT / "sounds.json").read_text(encoding="utf-8"))
    for path, (event, out, (start, end), fade, target) in zip(files, PLAN):
        audio = decode(path)
        part = audio[int(start * RATE):int(end * RATE)]
        loop = level(seamless(part, fade), target)
        encode(ROOT / "sounds" / f"{out}.ogg", loop)
        table[event] = {"sounds": [{"name": f"blockdead:{out}", "stream": True}]}
        seconds = len(loop) / RATE
        print(f"{event}: {seconds:.2f}초 = {int(seconds * 20)}틱")
    (ROOT / "sounds.json").write_text(json.dumps(table, indent=1) + "\n", encoding="utf-8")
