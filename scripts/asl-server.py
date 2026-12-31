#!/usr/bin/env python3
"""Loopback-only ASL demo. Run with python3 asl-server.py; stop with Ctrl+C."""

import argparse
import struct
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


def terminal_icon():
    """A 16x16 Windows icon with a green terminal prompt on a dark background."""
    pixels = bytearray()
    for y in reversed(range(16)):  # DIB rows are stored bottom-up in BGRA order.
        for x in range(16):
            arrow = 4 <= y <= 10 and x == 6 - abs(y - 7)
            underline = y == 11 and 8 <= x <= 13
            pixels.extend(b"\x88\xe5\x63\xff" if arrow or underline else b"\x20\x14\x0b\xff")
    mask = bytes(16 * 4)
    dib = struct.pack("<IiiHHIIiiII", 40, 16, 32, 1, 32, 0, len(pixels), 0, 0, 0, 0)
    image = dib + pixels + mask
    return struct.pack("<HHHBBBBHHII", 0, 1, 1, 16, 16, 0, 0, 1, 32, len(image), 22) + image


PAGE = b"""<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>ASL Linux Server</title>
<link rel="icon" href="/favicon.ico" type="image/x-icon">
</head><body><h1>ASL Linux Server</h1></body></html>
"""
ICON = terminal_icon()


class DemoHandler(BaseHTTPRequestHandler):
    def do_HEAD(self):
        path = self.path.partition("?")[0]
        if path in ("/", "/index.html"):
            content_type, body = "text/html; charset=utf-8", PAGE
        elif path == "/favicon.ico":
            content_type, body = "image/x-icon", ICON
        else:
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        if self.command == "GET":
            self.wfile.write(body)

    do_GET = do_HEAD


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8080)
    port = parser.parse_args().port
    if not 1 <= port <= 65535:
        parser.error("Choose a port between 1 and 65535.")
    try:
        server = ThreadingHTTPServer(("127.0.0.1", port), DemoHandler)
    except OSError as error:
        parser.exit(1, f"Cannot listen on 127.0.0.1:{port}: {error}\nStop the old server or choose another --port.\n")
    with server:
        print(f"ASL Linux Server: http://127.0.0.1:{port}/", flush=True)
        print("Press Ctrl+C to stop.", flush=True)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            print("\nServer stopped.")


if __name__ == "__main__":
    main()
