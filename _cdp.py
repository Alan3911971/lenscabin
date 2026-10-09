# -*- coding: utf-8 -*-
r"""
极简 CDP 客户端：agent-browser 守护进程卡死时的替代方案。
用法：先手动启动 chrome 开 CDP 端口（9222），再用本脚本驱动。
    chrome.exe --headless=new --remote-debugging-port=9222 --remote-allow-origins=* --user-data-dir=<tmp>
    python _cdp.py <url> <out.png>
依赖：websocket-client（装在 D:\tools\pyvenv\wb）
注意：必须带 --remote-allow-origins=*，否则 WebSocket 握手 403。
"""
import json, base64, time, urllib.request, urllib.parse, os

HOST = "127.0.0.1"
# 端口可用环境变量覆盖：同一台机器上 headless(9222) 与有头窗口(9223) 可并存
PORT = int(os.environ.get("CDP_PORT", "9222"))

# 本机直连，不走任何代理
opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
urllib.request.install_opener(opener)


def http_json(path, method="GET"):
    url = "http://%s:%d%s" % (HOST, PORT, path)
    req = urllib.request.Request(url, method=method)
    with urllib.request.urlopen(req, timeout=15) as r:
        return json.loads(r.read().decode("utf-8"))


class CDP:
    def __init__(self, ws_url, timeout=30):
        import websocket
        # Chrome 会校验 Origin，头部带 origin 会被 403；suppress_origin 去掉该头
        self.ws = websocket.create_connection(ws_url, timeout=timeout, suppress_origin=True)
        self.id = 0
        self.events = []          # 被动收到的事件（Network/Console 等）都存这里

    def send(self, method, params=None, wait=True):
        self.id += 1
        self.ws.send(json.dumps({"id": self.id, "method": method, "params": params or {}}))
        if not wait:
            return None
        while True:
            msg = json.loads(self.ws.recv())
            if msg.get("id") == self.id:
                if "error" in msg:
                    raise RuntimeError("%s -> %s" % (method, msg["error"]))
                return msg.get("result", {})
            self.events.append(msg)

    def drain(self, seconds=3.0):
        """把接下来 seconds 秒内推送的事件收进 self.events（不阻塞太久）"""
        end = time.time() + seconds
        while time.time() < end:
            self.ws.settimeout(max(0.2, end - time.time()))
            try:
                self.events.append(json.loads(self.ws.recv()))
            except Exception:
                break
        self.ws.settimeout(30)

    def enable(self):
        self.send("Page.enable")
        self.send("Runtime.enable")

    def bring_to_front(self):
        """把窗口/标签切到前台，让用户肉眼能看到操作"""
        try:
            self.send("Page.bringToFront")
        except Exception:
            pass

    def highlight(self, selector, color="#ef4444", ms=2200):
        """给元素加闪烁描边并滚动到视野中央，便于肉眼定位"""
        self.js("(function(){var e=document.querySelector(%s);if(!e)return null;"
                "e.scrollIntoView({block:'center',behavior:'smooth'});"
                "e.style.outline='3px solid %s';e.style.outlineOffset='3px';"
                "e.style.boxShadow='0 0 0 6px rgba(239,68,68,.25)';return true;})()"
                % (json.dumps(selector), color))
        time.sleep(ms / 1000.0)

    def clear_mark(self):
        self.js("(function(){var a=document.querySelectorAll('*');"
                "for(var i=0;i<a.length;i++){var s=a[i].style;"
                "if(s&&s.outline){s.outline='';s.outlineOffset='';s.boxShadow='';}}return 1;})()")

    def goto(self, url, wait_ms=2500):
        self.send("Page.navigate", {"url": url})
        time.sleep(wait_ms / 1000.0)

    def js(self, expr, await_promise=False):
        r = self.send("Runtime.evaluate", {
            "expression": expr, "returnByValue": True,
            "awaitPromise": await_promise, "userGesture": True
        })
        return r.get("result", {}).get("value")

    def rect(self, selector):
        """取元素中心坐标（CSS 像素），用于真实鼠标点击"""
        v = self.js("(function(){var e=document.querySelector(%s);if(!e)return null;"
                    "var r=e.getBoundingClientRect();return {x:r.left+r.width/2,y:r.top+r.height/2,"
                    "w:r.width,h:r.height};})()" % json.dumps(selector))
        return v

    def click(self, selector, wait_ms=1200):
        p = self.rect(selector)
        if not p:
            raise RuntimeError("找不到元素: " + selector)
        for t in ("mousePressed", "mouseReleased"):
            self.send("Input.dispatchMouseEvent", {
                "type": t, "x": p["x"], "y": p["y"], "button": "left",
                "clickCount": 1, "buttons": 1 if t == "mousePressed" else 0
            }, wait=False)
        time.sleep(wait_ms / 1000.0)
        return p

    def type_text(self, selector, text, wait_ms=500):
        """真实键盘输入：先真实点击聚焦并清空，再逐字符 dispatchKeyEvent（keyDown/char/keyUp）。
        不用 Input.insertText —— 它在某些页面上会把文本插入两次。"""
        self.click(selector, wait_ms=200)
        self.js("(function(){var e=document.querySelector(%s);if(e){e.focus();"
                "e.value='';e.dispatchEvent(new Event('input',{bubbles:true}));}})()" % json.dumps(selector))
        # 只发 char：keyDown+char 一起发会让每个字符被输入两次（实测变成 ssjjddzz）
        for ch in text:
            self.send("Input.dispatchKeyEvent", {"type": "char", "text": ch}, wait=False)
            time.sleep(0.03)
        time.sleep(wait_ms / 1000.0)

    def click_text(self, text, selector="*", wait_ms=1200):
        """按可见文本点击元素（页面上没 id/class 时用）"""
        idx = self.js("(function(){var a=Array.from(document.querySelectorAll(%s));"
                      "for(var i=0;i<a.length;i++){if((a[i].textContent||'').trim()===%s)return i;}"
                      "for(var i=0;i<a.length;i++){if((a[i].textContent||'').indexOf(%s)>=0)return i;}"
                      "return -1;})()" % (json.dumps(selector), json.dumps(text), json.dumps(text)))
        if idx is None or idx < 0:
            raise RuntimeError("找不到文本元素: " + text)
        p = self.js("(function(){var a=Array.from(document.querySelectorAll(%s));var e=a[%d];"
                    "e.scrollIntoView({block:'center'});var r=e.getBoundingClientRect();"
                    "return {x:r.left+r.width/2,y:r.top+r.height/2};})()" % (json.dumps(selector), idx))
        for t in ("mousePressed", "mouseReleased"):
            self.send("Input.dispatchMouseEvent", {
                "type": t, "x": p["x"], "y": p["y"], "button": "left",
                "clickCount": 1, "buttons": 1 if t == "mousePressed" else 0
            }, wait=False)
        time.sleep(wait_ms / 1000.0)
        return p

    def shot(self, path, full=False):
        r = self.send("Page.captureScreenshot", {"format": "png", "captureBeyondViewport": full})
        data = base64.b64decode(r["data"])
        with open(path, "wb") as f:
            f.write(data)
        return len(data)

    def close(self):
        try:
            self.ws.close()
        except Exception:
            pass


def open_tab(url=None, wait_ms=3000):
    """新建标签页并返回 CDP 连接。
    /json/new 的 url query 参数在新版 Chrome 上不生效，所以先建空白页再 Page.navigate。"""
    try:
        t = http_json("/json/new?about:blank", method="PUT")
    except Exception:
        t = http_json("/json/new", method="PUT")
    c = CDP(t["webSocketDebuggerUrl"])
    c.enable()
    if url:
        c.goto(url, wait_ms)
    return c, t.get("id")


def list_tabs():
    return http_json("/json/list")


if __name__ == "__main__":
    import sys
    url = sys.argv[1] if len(sys.argv) > 1 else "https://lenscabin.com/merchant/login"
    out = sys.argv[2] if len(sys.argv) > 2 else "_cdp_shot.png"
    c, tid = open_tab(url)
    time.sleep(3)
    print("URL   :", c.js("location.href"))
    print("TITLE :", c.js("document.title"))
    n = c.shot(out)
    print("截图  :", out, n, "字节")
    c.close()
