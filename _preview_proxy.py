# -*- coding: utf-8 -*-
"""本地预览代理：把 _preview_delete.html 挂成页面，/merchant/** 转发到生产隧道(18090)。
目的：让静态预览页也能拿到真实数据（列表/详情/操作按钮），而不是空壳。
只读演示：不写生产数据。DELETE 接口尚未部署，点了会返回失败提示（符合现状）。
"""
import http.server, socketserver, urllib.request, urllib.parse, urllib.error
import http.cookiejar, io, os, re, sys

PORT = 8101
PROD = "http://127.0.0.1:18090"
PREVIEW_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "_preview_delete.html")
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) preview-proxy/1.0"

cj = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
opener.addheaders = [("User-Agent", UA)]


def login():
    try:
        h = opener.open(PROD + "/merchant/login", timeout=20).read().decode("utf-8", "ignore")
        # 注意：不要用带 ;jsessionid=xxx 的 action 提交——认证会绑到 URL 上的 session，
        # 而 cookie 里的 JSESSIONID 仍是未认证的那个，后续请求一律 302。
        # 直接 POST 到 /merchant/login，让认证落到 cookie 的 session 上。
        action = "/merchant/login"
        data = urllib.parse.urlencode({"username": "sjdz", "password": "admin321"}).encode()
        req = urllib.request.Request(PROD + action, data=data,
                                     headers={"User-Agent": UA,
                                              "Content-Type": "application/x-www-form-urlencoded"})
        try:
            r = opener.open(req, timeout=20)
            final_url = r.geturl()
        except urllib.error.HTTPError as e:
            final_url = e.geturl()
        ok = "login" not in final_url
        print("[login] ok=%s url=%s cookies=%d" % (ok, final_url, len(list(cj))), flush=True)
        return ok
    except Exception as e:
        print("[login] ERR", e, flush=True)
        return False


def cookie_header():
    return "; ".join("%s=%s" % (c.name, c.value) for c in cj)


class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        pass

    def _send(self, code, body, ctype="text/html; charset=utf-8"):
        if isinstance(body, str):
            body = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def _proxy(self, retry=True):
        path = self.path
        url = PROD + path
        body = None
        length = int(self.headers.get("Content-Length") or 0)
        if length:
            body = self.rfile.read(length)
        req = urllib.request.Request(url, data=body, method=self.command)
        for k in ("Content-Type", "Accept", "X-Requested-With", "Range", "If-Range"):
            if self.headers.get(k):
                req.add_header(k, self.headers.get(k))
        req.add_header("User-Agent", UA)
        # 不要手动塞 Cookie 头：会与 HTTPCookieProcessor 追加的重复，生产只取第一个导致判定未登录
        try:
            r = opener.open(req, timeout=30)
            data, code, ctype = r.read(), r.getcode(), r.headers.get("Content-Type", "application/json")
        except urllib.error.HTTPError as e:
            data, code = e.read(), e.code
            ctype = e.headers.get("Content-Type", "application/json")
            print("[proxy] HTTPError %s code=%s loc=%s cookies=%d" % (
                path[:50], code, e.headers.get("Location"), len(list(cj))), flush=True)
        except Exception as e:
            self._send(502, str(e), "text/plain; charset=utf-8")
            return
        # session 被并发登录顶掉时自动重登重试一次
        if code in (301, 302, 401, 403) and retry:
            print("[proxy] %s -> %d, relogin & retry" % (path[:60], code), flush=True)
            for c in list(cj):
                cj.clear(c.domain, c.path, c.name)
            if login():
                return self._proxy(retry=False)
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        # 视频必须透传分段信息，否则 Chromium 直接 Format error 播不了
        try:
            for hk in ("Content-Range", "Accept-Ranges", "Content-Disposition",
                       "ETag", "Last-Modified", "Content-Encoding"):
                hv = r.headers.get(hk)
                if hv:
                    self.send_header(hk, hv)
        except Exception:
            pass
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path.startswith("/preview") or self.path == "/":
            try:
                html = io.open(PREVIEW_FILE, encoding="utf-8").read()
                self._send(200, html)
            except Exception as e:
                self._send(500, "preview read err: %s" % e, "text/plain; charset=utf-8")
            return
        if self.path.startswith("/merchant/ai/pipeline") and "?" not in self.path:
            # 页面本体也用预览版，其余走代理
            if self.path == "/merchant/ai/pipeline":
                try:
                    html = io.open(PREVIEW_FILE, encoding="utf-8").read()
                    self._send(200, html)
                    return
                except Exception:
                    pass
        self._proxy()

    def do_POST(self):
        self._proxy()

    def do_DELETE(self):
        self._proxy()

    def do_PUT(self):
        self._proxy()


if __name__ == "__main__":
    if not os.path.exists(PREVIEW_FILE):
        print("preview file missing:", PREVIEW_FILE)
        sys.exit(1)
    if not login():
        print("login failed")
        sys.exit(1)
    socketserver.TCPServer.allow_reuse_address = True
    with socketserver.ThreadingTCPServer(("127.0.0.1", PORT), Handler) as httpd:
        print("serving on http://127.0.0.1:%d/preview" % PORT, flush=True)
        httpd.serve_forever()
