# -*- coding: utf-8 -*-
"""本地预览服务：静态目录 _build_v2 + /api/ 反代生产 8081。
用法: python _serve.py [port]
"""
import os, sys, json
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler
from urllib.request import Request, urlopen
from urllib.error import HTTPError

ROOT = r'D:\workspace-java\lenscabin-platform\_build_v2'
UP = 'https://lenscabin.com'


class H(SimpleHTTPRequestHandler):
    def __init__(self, *a, **kw):
        super().__init__(*a, directory=ROOT, **kw)

    def log_message(self, *a):
        pass

    def do_GET(self):
        if self.path.startswith('/api/'):
            return self._proxy()
        return super().do_GET()

    def do_POST(self):
        if self.path.startswith('/api/'):
            return self._proxy()
        self.send_error(405)

    def _proxy(self):
        try:
            req = Request(UP + self.path, method=self.command,
                          headers={'Accept': 'application/json'})
            if self.command == 'POST':
                n = int(self.headers.get('Content-Length') or 0)
                req.data = self.rfile.read(n) if n else b''
                req.add_header('Content-Type', self.headers.get('Content-Type', 'application/json'))
            with urlopen(req, timeout=25) as r:
                body = r.read()
                self.send_response(r.status)
                self.send_header('Content-Type', r.headers.get('Content-Type', 'application/json'))
                self.send_header('Content-Length', str(len(body)))
                self.send_header('Access-Control-Allow-Origin', '*')
                self.end_headers()
                self.wfile.write(body)
        except HTTPError as e:
            body = e.read()
            self.send_response(e.code)
            self.send_header('Content-Type', 'application/json')
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        except Exception as e:
            b = json.dumps({'code': -1, 'message': str(e)}, ensure_ascii=False).encode()
            self.send_response(502)
            self.send_header('Content-Type', 'application/json')
            self.send_header('Content-Length', str(len(b)))
            self.end_headers()
            self.wfile.write(b)


if __name__ == '__main__':
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8899
    print('serving %s on http://127.0.0.1:%d' % (ROOT, port), flush=True)
    ThreadingHTTPServer(('127.0.0.1', port), H).serve_forever()
