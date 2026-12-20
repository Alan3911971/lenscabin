#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
大屏真机验证通道 —— 本地反向代理到生产，自动维护商家会话。

用途：解决"离线复刻页看起来像坏的"问题。浏览器访问本代理时，
所有请求(含 /merchant/api/board/stats 等数据接口与静态资源)都被转发到
生产 https://lenscabin.com，并注入已登录会话，因此用户看到的是
**与线上完全一致、带真实数据**的大屏，可直接点击各 tab 验证。

启动: python3 board_live_proxy.py [端口]
"""
import http.cookiejar
import re
import ssl
import sys
import threading
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8892
UPSTREAM = "https://lenscabin.com"
LOGIN_PATH = "/merchant/login"
LOGIN_USER = "sjdz"
LOGIN_PASS = "admin321"

# 会话容器: 共享 cookiejar
_jar = http.cookiejar.CookieJar()
_jar_lock = threading.Lock()
_ctx = ssl.create_default_context()
_ctx.check_hostname = False
_ctx.verify_mode = ssl.CERT_NONE

_opener = urllib.request.build_opener(
    urllib.request.HTTPCookieProcessor(_jar),
    urllib.request.HTTPSHandler(context=_ctx),
)
_opener.addheaders = [("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36")]

_login_state = {"ok": False, "msg": "未登录"}


def login():
    """建立生产会话; 失败则重试。"""
    data = urllib.parse.urlencode({"username": LOGIN_USER, "password": LOGIN_PASS}).encode()
    req = urllib.request.Request(UPSTREAM + LOGIN_PATH, data=data, method="POST")
    try:
        with _opener.open(req, timeout=20) as r:
            body = r.read().decode("utf-8", "ignore")
            code = r.getcode()
    except urllib.error.HTTPError as e:
        code = e.code
        body = e.read().decode("utf-8", "ignore")
    except Exception as e:
        _login_state["msg"] = "登录异常: %s" % e
        return False
    # 302 -> 跟随后到登录后落地页, 判定成功
    ok = code in (200, 302) and ("login" not in body[:2000].lower() or "dashboard" in body.lower())
    _login_state["ok"] = ok
    _login_state["msg"] = "HTTP %s len=%d" % (code, len(body))
    return ok


def ensure_login():
    with _jar_lock:
        if _login_state["ok"]:
            return True
        return login()


def _inject_autoclick(data, target, scroll_to=""):
    """在 HTML 末尾注入确定性自动点击脚本 + 顶部状态条。"""
    try:
        html = data.decode("utf-8")
    except Exception:
        return data
    tpl = """<script>
(function(){
function report(){
  var act=document.querySelector('.tab.active');
  var panels=[].slice.call(document.querySelectorAll('.tab-panel.active')).map(function(x){return x.id;});
  var t=document.querySelector('.tab-panel.active .panel-title');
  var box=document.createElement('div');
  box.id='__LC_STATE__';
  box.style.cssText='position:fixed;top:0;left:0;right:0;z-index:99999;background:#0b3b36;color:#7fffd4;font:13px/1.6 monospace;padding:7px 14px;text-align:center;border-bottom:1px solid #1a6b60';
  box.textContent='点击目标: %(TARGET)s | 当前高亮tab: '+(act?act.textContent.trim():'-')+' | 激活面板: '+panels.join(',')+' | 首个标题: '+(t?t.textContent.trim():'(无)');
  document.body.appendChild(box);
}
var tries=0;
function go(){
  tries++;
  var t=document.querySelector('.tab[data-tab="%(TARGET)s"]');
  if(t) t.click();
  setTimeout(function(){
    var act=document.querySelector('.tab.active');
    if(act && act.dataset.tab==='%(TARGET)s'){ report(); return; }
    if(tries<8){ setTimeout(go,300); } else { report(); }
  },150);
}
window.addEventListener('load',function(){ setTimeout(go,600); });
})();
</script>"""
    script = tpl % {"TARGET": target}
    if scroll_to:
        script += """<script>
window.addEventListener('load',function(){
  setTimeout(function(){
    var el=document.getElementById('%s');
    if(el){ var p=el.closest('.panel'); if(p) p.scrollIntoView({block:'center'}); else el.scrollIntoView({block:'center'}); }
  },1500);
});
</script>""" % scroll_to
    idx = html.lower().rfind("</body>")
    if idx >= 0:
        html = html[:idx] + script + html[idx:]
    else:
        html += script
    return html.encode("utf-8")


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        sys.stderr.write("[proxy] %s\n" % (fmt % args))

    def _proxy(self, method):
        if not ensure_login():
            self.send_response(502)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.end_headers()
            self.wfile.write(("代理未能建立生产会话: %s" % _login_state["msg"]).encode("utf-8"))
            return

        raw = self.path
        qs = ""
        if "?" in raw:
            raw, qs = raw.split("?", 1)
        target = UPSTREAM + raw + (("?" + qs) if qs else "")

        body = None
        n = int(self.headers.get("Content-Length") or 0)
        if n > 0:
            body = self.rfile.read(n)

        # 过滤 hop-by-hop 与需要重写的头
        # cookie 必须丢弃: localhost 的 cookie 跨端口共享, 浏览器会带上旧会话
        # 覆盖代理的生产会话; 会话统一由服务端 cookiejar 管理
        skip = {"host", "content-length", "connection", "accept-encoding",
                "referer", "origin", "if-none-match", "if-modified-since",
                "cookie"}
        headers = {}
        for k, v in self.headers.items():
            if k.lower() in skip:
                continue
            headers[k] = v
        headers["Referer"] = UPSTREAM + "/"
        headers["Origin"] = UPSTREAM

        req = urllib.request.Request(target, data=body, headers=headers, method=method)
        try:
            with _opener.open(req, timeout=45) as r:
                status = r.getcode()
                data = r.read()
                ctype = r.headers.get("Content-Type", "application/octet-stream")
                rh = r.headers
        except urllib.error.HTTPError as e:
            status = e.code
            data = e.read()
            ctype = e.headers.get("Content-Type", "text/html; charset=utf-8")
            rh = e.headers
        except Exception as e:
            self.send_response(502)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.end_headers()
            self.wfile.write(("代理错误: %s" % e).encode("utf-8"))
            return

        # Set-Cookie 不透传给浏览器: 会话由服务端 jar 统一维护,
        # 避免 localhost cookie 污染
        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Access-Control-Allow-Origin", "*")

        # ?lc_autoclick=<data-tab> 注入确定性自动点击 + 状态读回,
        # 避免坐标点击误差, 让浏览器自己点中精确 DOM 元素
        # ?lc_scroll=<element-id> 额外滚动定位到指定元素(截图取证用)
        if method == "GET" and "html" in (ctype or "").lower():
            m = re.search(r"lc_autoclick=([a-zA-Z0-9_-]+)", qs or "")
            ms = re.search(r"lc_scroll=([a-zA-Z0-9_-]+)", qs or "")
            if m or ms:
                data = _inject_autoclick(data, m.group(1) if m else "",
                                         ms.group(1) if ms else "")

        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        if method != "HEAD":
            self.wfile.write(data)

    def do_GET(self):
        self._proxy("GET")

    def do_POST(self):
        self._proxy("POST")

    def do_HEAD(self):
        self._proxy("HEAD")


if __name__ == "__main__":
    print("[proxy] 初始化生产会话 ...")
    ok = ensure_login()
    print("[proxy] 会话状态: %s (%s)" % ("OK" if ok else "FAIL", _login_state["msg"]))
    srv = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    print("[proxy] 监听 http://127.0.0.1:%d  →  %s" % (PORT, UPSTREAM))
    srv.serve_forever()
