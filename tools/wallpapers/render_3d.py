#!/usr/bin/env python3
"""Renders the "Moving 3D" wallpapers, with the three.js scenes the app itself plays, and the "Quiet light" stills
(quiet.js), in headless Chrome.

Output (committed), in app/src/main/assets/wallpapers3d:
  <scene><tint>_dark.webp, _dark_thumb.webp   the picture each scene rests on, 1440x3200 and 270x600
  index.json                                  names, colours and the measured exposure of each

Usage: python3 tools/wallpapers/render_3d.py [--only silk,dunes]   (the others stay as they are)
Requires: Pillow, Google Chrome (or CHROME=<path>).
"""
import argparse
import base64
import io
import json
import os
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


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", default=OUT)
    parser.add_argument("--only", type=lambda s: s.split(","))
    args = parser.parse_args()
    out = args.output
    os.makedirs(out, exist_ok=True)
    index = {"width": W, "height": H, "tints": TINTS, "designs": []}
    if args.only:
        with open(os.path.join(out, "index.json")) as f:
            index["designs"] = [d for d in json.load(f)["designs"] if d["scene"] not in args.only]
    render({"stills": True, "only": args.only, "tints": TINTS, "width": W, "height": H}, out, index)
    with open(os.path.join(out, "index.json"), "w") as f:
        json.dump(index, f, indent=1, ensure_ascii=False)
        f.write("\n")


def render(job, out, index):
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
            folder = HERE if name in ("render_3d.html", "quiet.js") else OUT
            if name not in ("render_3d.html", "three.min.js", "scenes.js", "stage.js", "quiet.js"):
                return self.send_error(404)
            with open(os.path.join(folder, name), encoding="utf-8") as f:
                text = f.read()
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
