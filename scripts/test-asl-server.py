"""Run with python3 scripts/test-asl-server.py, including inside a guest."""

import http.client
from pathlib import Path
import runpy
import struct
import threading
import unittest


demo = runpy.run_path(str(Path(__file__).with_name("asl-server.py")))


class DemoServerTest(unittest.TestCase):
    def setUp(self):
        server = demo["ThreadingHTTPServer"](("127.0.0.1", 0), demo["DemoHandler"])
        self.addCleanup(server.server_close)
        worker = threading.Thread(target=server.serve_forever)
        worker.start()
        self.addCleanup(worker.join)
        self.addCleanup(server.shutdown)
        self.address = server.server_address

    def request(self, path, status=200, method="GET"):
        connection = http.client.HTTPConnection(*self.address, timeout=5)
        try:
            connection.request(method, path, headers={"If-Modified-Since": "Wed, 01 Jan 2031 00:00:00 GMT"})
            response = connection.getresponse()
            body = response.read()
            self.assertEqual(status, response.status)
            if status == 200:
                self.assertEqual("no-store", response.getheader("Cache-Control"))
                expected = int(response.getheader("Content-Length")) if method == "GET" else 0
                self.assertEqual(expected, len(body))
            return response.getheader("Content-Type"), body
        finally:
            connection.close()

    def test_browser_requests(self):
        for path in ("/", "/?demo=1", "/index.html"):
            mime, page = self.request(path)
            self.assertTrue(mime.startswith("text/html"))
            self.assertIn(b'link rel="icon" href="/favicon.ico"', page)
        mime, icon = self.request("/favicon.ico")
        self.assertEqual(mime, "image/x-icon")
        self.assertEqual((0, 1, 1, 16, 16, 0, 0, 1, 32, len(icon) - 22, 22),
                         struct.unpack("<HHHBBBBHHII", icon[:22]))
        self.assertEqual(22 + 40 + 16 * 16 * 4 + 16 * 4, len(icon))
        self.assertEqual(icon, self.request("/favicon.ico?v=2")[1])
        self.request("/favicon.ico", method="HEAD")
        self.request("/missing", 404)
        self.request("/../etc/passwd", 404)


if __name__ == "__main__":
    unittest.main()
