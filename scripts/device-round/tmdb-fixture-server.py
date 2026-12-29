#!/usr/bin/env python3
"""Small local TMDB-shaped fixture server for DEV emulator/device rounds (invented titles only).

Usage:
  tmdb-fixture-server.py [--host 127.0.0.1] [--port 0] [--catalog PATH]

Serves:
  /3/search/movie, /3/movie/{id}
  /3/search/tv, /3/tv/{id}, /3/tv/{id}/season/{n}
  /3/genre/movie/list, /3/genre/tv/list
  /t/p/{size}/{name}.png  (generated minimal valid PNG with deterministic colour)
"""
import argparse
import hashlib
import json
import os
import re
import struct
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse


def make_png(width: int, height: int, rgb: tuple[int, int, int], alpha: int = 255) -> bytes:
    def chunk(tag: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    row = b"\x00" + bytes([rgb[0], rgb[1], rgb[2], alpha]) * width
    raw = row * height
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")


def norm(s: str) -> str:
    return re.sub(r"[^a-z0-9]+", " ", s.lower()).strip()


def make_handler(catalog: dict):
    movies = {m["id"]: m for m in catalog.get("movies", [])}
    series = {s["id"]: s for s in catalog.get("series", [])}

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, fmt, *args):
            pass

        def _send_json(self, code: int, obj: dict):
            body = json.dumps(obj).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def _send_png(self, name: str, size: str):
            digest = hashlib.sha256(f"{size}/{name}".encode()).digest()
            rgb = (40 + digest[0] % 180, 40 + digest[1] % 180, 40 + digest[2] % 180)
            if "logo" in name:
                w, h = 240, 80
            elif "backdrop" in name or re.search(r"s\d+e\d+", name):
                w, h = 320, 180
            else:
                w, h = 200, 300
            data = make_png(w, h, rgb)
            self.send_response(200)
            self.send_header("Content-Type", "image/png")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self):
            parsed = urlparse(self.path)
            path = parsed.path
            qs = parse_qs(parsed.query)

            if path == "/3/search/movie":
                q = norm(qs.get("query", [""])[0])
                year = qs.get("year", [""])[0]
                hits = []
                for m in movies.values():
                    titles = (norm(m["title"]), norm(m.get("original_title", "")))
                    if q and not any(q in t or t in q for t in titles if t):
                        continue
                    if year and not m.get("release_date", "").startswith(year):
                        continue
                    hits.append(m)
                return self._send_json(200, {"page": 1, "total_pages": 1, "results": hits})

            if path == "/3/search/tv":
                q = norm(qs.get("query", [""])[0])
                year = qs.get("first_air_date_year", [""])[0]
                hits = []
                for s in series.values():
                    titles = (norm(s["name"]), norm(s.get("original_name", "")))
                    if q and not any(q in t or t in q for t in titles if t):
                        continue
                    if year and not s.get("first_air_date", "").startswith(year):
                        continue
                    hits.append({k: v for k, v in s.items() if k != "episode_details"})
                return self._send_json(200, {"page": 1, "total_pages": 1, "results": hits})

            m = re.fullmatch(r"/3/movie/(\d+)", path)
            if m:
                item = movies.get(int(m.group(1)))
                return self._send_json(200, item) if item else self._send_json(404, {"status_code": 34})

            m = re.fullmatch(r"/3/tv/(\d+)/season/(\d+)", path)
            if m:
                show = series.get(int(m.group(1)))
                eps = show.get("episode_details", {}).get(m.group(2)) if show else None
                return self._send_json(200, {"episodes": eps}) if eps is not None else self._send_json(404, {"status_code": 34})

            m = re.fullmatch(r"/3/tv/(\d+)", path)
            if m:
                show = series.get(int(m.group(1)))
                if not show:
                    return self._send_json(404, {"status_code": 34})
                return self._send_json(200, {k: v for k, v in show.items() if k != "episode_details"})

            if path == "/3/genre/movie/list":
                return self._send_json(200, {"genres": catalog.get("movie_genres", [])})
            if path == "/3/genre/tv/list":
                return self._send_json(200, {"genres": catalog.get("tv_genres", [])})

            m = re.fullmatch(r"/t/p/([^/]+)/([^/]+)", path)
            if m:
                return self._send_png(m.group(2), m.group(1))

            self._send_json(404, {"status_code": 34})

    return Handler


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    ap = argparse.ArgumentParser()
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=0)
    ap.add_argument("--catalog", default=os.path.join(here, "tmdb-fixtures", "catalog.json"))
    args = ap.parse_args()
    with open(args.catalog, encoding="utf-8") as f:
        catalog = json.load(f)
    server = ThreadingHTTPServer((args.host, args.port), make_handler(catalog))
    print(f"http://{args.host}:{server.server_address[1]}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
