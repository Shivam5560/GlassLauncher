#!/usr/bin/env python3
"""Renders the "Moving 3D" wallpapers with the three.js scenes the app itself plays, in headless Chrome.

Output (committed), in app/src/main/assets/wallpapers3d:
  <scene><tint>_dark.webp, _dark_thumb.webp   the picture each scene rests on, 1440x3200 and 270x600
  index.json                                  names, colours and the measured exposure of each
  <scene><tint>_open.mp4, _loop.mp4           (--clips) the opening that ends on that picture, and the endless rest

Usage: python3 tools/wallpapers/render_3d.py            all stills and index.json
       python3 tools/wallpapers/render_3d.py --clips isle Blue
Requires: Pillow, Google Chrome (or CHROME=<path>), ffmpeg with libx265 for the clips.
"""
import argparse
import base64
import io
import json
import math
import os
import re
import subprocess
import sys
import tempfile
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "wallpapers3d")
CHROME = os.environ.get("CHROME", "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome")
W, H = 1440, 3200
TINTS = {
    "Blue": ["#061236", "#1d56c9", "#8fc0ff", "#7c6cff"],
    "Sage": ["#062420", "#1e7a66", "#a3e0c0", "#f0cd84"],
    "Graphite": ["#0e131b", "#4a5a70", "#c2cfdf", "#7fa8ea"],
}
OPEN_SECONDS = 4  # OPENING in player.js
# The slowest thing that turns: the boat's way round the island. Everything else is made to fit into it.
LOOP_FPS, LOOP_FRAMES = 30, round(2 * math.pi / 0.16 * 30)


def periodic(scenes):
    """The scenes with every motion t*k at the nearest speed that comes round exactly at the end of the loop, still
    passing through the resting picture (t = 9) at its start."""
    turn = 2 * math.pi / (LOOP_FRAMES / LOOP_FPS)
    return re.sub(r"\bt\*(\d*\.?\d+)", lambda m: f"({9 * float(m[1])}+(t-9)*{round(float(m[1]) / turn) * turn})", scenes)


def encoder(path, fps, kbps):
    """Half size, 8-bit HEVC: what the phone draws live as well. Two of its frames in three are only small changes."""
    return subprocess.Popen(
        ["ffmpeg", "-v", "error", "-y", "-f", "image2pipe", "-c:v", "png", "-framerate", str(fps), "-i", "-",
         "-vf", f"scale={W // 2}:{H // 2}:flags=lanczos:out_color_matrix=bt709:out_range=tv,format=yuv420p",
         "-c:v", "libx265", "-preset", "slow", "-crf", "21", "-maxrate", f"{kbps}k", "-bufsize", f"{kbps * 2}k",
         "-tag:v", "hvc1", "-x265-params", "log-level=error:colorprim=bt709:transfer=bt709:colormatrix=bt709",
         "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv",
         "-movflags", "+faststart", path], stdin=subprocess.PIPE)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--clips", nargs=2, metavar=("SCENE", "TINT"))
    parser.add_argument("--output", default=OUT)
    args = parser.parse_args()
    out = args.output
    os.makedirs(out, exist_ok=True)
    index_file = os.path.join(out, "index.json")
    index = {"width": W, "height": H, "tints": TINTS, "designs": []}
    passes, encoders = [], []
    if args.clips:
        scene, tint = args.clips
        with open(os.path.join(OUT, "index.json")) as f:
            index = json.load(f)
        design = next(d for d in index["designs"] if d["scene"] == scene)
        base = {"scene": scene, "tint": tint, "exposure": design["exposure"][tint]}
        stem = os.path.join(out, scene + tint.lower())
        passes.append({"clips": [{**base, "loop": False, "fps": 60, "frames": OPEN_SECONDS * 60}]})
        encoders.append(lambda: encoder(stem + "_open.mp4", 60, 5000))
        passes.append({"clips": [{**base, "loop": True, "fps": LOOP_FPS, "frames": LOOP_FRAMES}]})
        encoders.append(lambda: encoder(stem + "_loop.mp4", LOOP_FPS, 580))
    else:
        passes.append({"stills": True})
        encoders.append(lambda: None)
    for job, start in zip(passes, encoders):
        render({**job, "tints": TINTS, "width": W, "height": H}, out, index, start())
    if args.clips:
        design["clips"] = sorted(set(design.get("clips", [])) | {tint})
    with open(index_file, "w") as f:
        json.dump(index, f, indent=1, ensure_ascii=False)
        f.write("\n")


def render(job, out, index, video):
    done, failed = threading.Event(), []

    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"  # One connection for all frames: a new one for each made Chrome give up half-way.

        def log_message(self, *_): pass

        def answer(self, body, kind):
            self.send_response(200)
            self.send_header("Content-Type", kind)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            name = urlparse(self.path).path.lstrip("/")
            if name == "job":
                return self.answer(json.dumps(job).encode(), "application/json")
            folder = HERE if name == "render_3d.html" else OUT
            if name not in ("render_3d.html", "three.min.js", "scenes.js", "stage.js"):
                return self.send_error(404)
            with open(os.path.join(folder, name), encoding="utf-8") as f:
                text = f.read()
            if name == "scenes.js" and any(c["loop"] for c in job.get("clips", [])):
                text = periodic(text)
            self.answer(text.encode(), "text/html" if name.endswith("html") else "text/javascript")

        def do_POST(self):
            url, body = urlparse(self.path), self.rfile.read(int(self.headers["Content-Length"]))
            what = url.path.lstrip("/")
            if what == "still":
                still(os.path.join(out, parse_qs(url.query)["id"][0]), base64.b64decode(body.split(b",")[1]))
            elif what == "design":
                d = json.loads(body)
                found = d.pop("found")
                print(d["scene"], found, flush=True)
                index["designs"].append({**d, "exposure": {t: m["exposure"] for t, m in found.items()}})
            elif what == "frame":
                video.stdin.write(base64.b64decode(body.split(b",")[1]))
            elif what == "clip":
                video.stdin.close()
                if video.wait():
                    failed.append("ffmpeg failed")
            elif what in ("done", "error"):
                if what == "error":
                    failed.append(body.decode())
                done.set()
            self.answer(b"", "text/plain")

    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as profile:
        chrome = subprocess.Popen(
            [CHROME, "--headless=new", "--use-angle=metal" if sys.platform == "darwin" else "--use-gl=angle", "--ignore-gpu-blocklist",
             "--no-first-run", "--disable-background-timer-throttling", f"--user-data-dir={profile}",
             f"http://127.0.0.1:{server.server_port}/render_3d.html"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        try:
            if not done.wait(3600):
                failed.append("Chrome did not finish")
        finally:
            chrome.terminate()
            chrome.wait()
            server.shutdown()
    if failed:
        sys.exit("\n".join(failed))


def still(stem, png):
    img = Image.open(io.BytesIO(png)).convert("RGB").resize((W, H), Image.LANCZOS)
    img.save(stem + "_dark.webp", "WEBP", quality=90, method=6)
    img.resize((270, 600), Image.LANCZOS).save(stem + "_dark_thumb.webp", "WEBP", quality=80, method=6)
    print(os.path.basename(stem), os.path.getsize(stem + "_dark.webp") // 1024, "KB", flush=True)


if __name__ == "__main__":
    main()
