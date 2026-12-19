# -*- coding: utf-8 -*-
"""
本地演示通道（服务端驱动版）
生产后台(SSH 隧道 127.0.0.1:18090) -> http://127.0.0.1:8099
- /              演示控制台页面（iframe 内是真实后台 UI，同源可程序化操作）
- /api/login     代理登录，建立会话（服务端统一持有 cookie）
- /p/<path>      代理后端页面（重写根路径，保证 iframe 内同源可用）
- /proxy/<path>  代理后端接口
- /state         返回当前流程进度（页面 2s 轮询，刷新页面也不丢进度）
- /do/start /do/pause /do/publish  控制流程
流程在服务端线程中执行，浏览器只做展示；发布环节需手动触发。
仅监听 127.0.0.1。
"""
import http.cookiejar
import os
import http.server
import socketserver
import urllib.request
import urllib.error
import urllib.parse
import io
import threading
import time
import re
import json
from datetime import datetime

UPSTREAM = "http://127.0.0.1:18090"
LISTEN_PORT = 8099
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
USER = "sjdz"
PWD = "admin321"

COOKIE_FILE = "_demo_cookies.txt"
jar = http.cookiejar.MozillaCookieJar(COOKIE_FILE)
try:
    jar.load(ignore_discard=True, ignore_expires=True)
    print("[cookie] 已载入会话，无需重新登录", flush=True)
except Exception:
    pass


def save_cookies():
    try:
        jar.save(ignore_discard=True, ignore_expires=True)
    except Exception:
        pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


# 显式禁用系统代理：环境里存在 http_proxy（沙箱代理），会让 urllib 把
# 127.0.0.1:18090 的请求也发给代理，导致「目标计算机积极拒绝」。
opener = urllib.request.build_opener(
    urllib.request.HTTPCookieProcessor(jar), NoRedirect,
    urllib.request.ProxyHandler({}))

HOP = {"connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
       "te", "trailer", "transfer-encoding", "upgrade", "content-length",
       "content-encoding"}

# ---------------- 全局状态 ----------------
LOCK = threading.Lock()
STATE = {
    "running": False,
    "paused": False,
    "logged": False,
    "task": None,
    "phase": "未开始",
    "steps": ["—", "—", "—", "—", "—"],
    "video": "—",
    "publish": None,
    "log": [],
    "started_at": None,
    "finished": False,
}
STEP_NAMES = ["①选题", "②标题", "③正文", "④脚本", "⑤建议"]


def ev(name, kind, detail=None):
    with LOCK:
        STATE["log"].append({
            "t": datetime.now().strftime("%H:%M:%S"),
            "name": name, "kind": kind,
            "detail": ("" if detail is None else str(detail)),
        })
        if len(STATE["log"]) > 400:
            STATE["log"] = STATE["log"][-400:]
    print("[%s] %s" % (kind, name), flush=True)


def set_phase(p):
    with LOCK:
        STATE["phase"] = p


def set_step(i, v):
    with LOCK:
        STATE["steps"][i] = v


def upstream_do(method, path, headers, body):
    url = UPSTREAM + path
    req = urllib.request.Request(url, data=body, method=method)
    for k, v in (headers or {}).items():
        # 注意：Cookie 不剥离 —— 浏览器若已登录则优先用浏览器的会话；
        # 只有浏览器没带时才由 jar（服务端持久化会话）兜底。
        if k.lower() in ("host", "content-length", "accept-encoding", "origin",
                         "referer", "connection"):
            continue
        req.add_header(k, v)
    try:
        resp = opener.open(req, timeout=300)
        return resp.status, dict(resp.headers), resp.read()
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers), e.read()
    except Exception as e:
        return 502, {"Content-Type": "text/plain; charset=utf-8"}, \
            ("UPSTREAM_ERROR: %s" % e).encode("utf-8")


def api(path, method="GET", body=None):
    data = json.dumps(body, ensure_ascii=False).encode("utf-8") if body is not None else None
    hdrs = {"Content-Type": "application/json; charset=utf-8"} if data else {}
    t0 = time.time()
    code, hdr, rb = upstream_do(
        method, "/merchant/api/ai/pipeline" + path, hdrs, data)
    ms = int((time.time() - t0) * 1000)
    try:
        j = json.loads(rb.decode("utf-8"))
    except Exception:
        j = {"success": False, "message": rb[:200].decode("utf-8", "ignore")}
    j["__ms"] = ms
    return j


def do_login():
    body = urllib.parse.urlencode(
        {"username": USER, "password": PWD}).encode()
    code, hdr, rb = upstream_do(
        "POST", "/merchant/login",
        {"Content-Type": "application/x-www-form-urlencoded"}, body)
    ok = any(c.name == "JSESSIONID" for c in jar)
    if ok:
        save_cookies()
    return ok, code


def ensure_login():
    """保证代理侧持有登录会话（流程/预览页都依赖它）"""
    with LOCK:
        if STATE["logged"]:
            return True
    ok, _c = do_login()
    with LOCK:
        STATE["logged"] = ok
    if ok:
        print("[login] session ready", flush=True)
    return ok


def gate():
    while True:
        with LOCK:
            if not STATE["paused"]:
                return
        time.sleep(0.5)


def run_flow():
    try:
        with LOCK:
            STATE["running"] = True
            STATE["finished"] = False
            STATE["started_at"] = datetime.now().strftime("%H:%M:%S")

        # 1 登录
        set_phase("登录生产后台")
        ev("▶ 登录生产后台", "run")
        gate()
        ok, code = do_login()
        if not ok:
            raise RuntimeError("登录失败 code=%s" % code)
        with LOCK:
            STATE["logged"] = True
        ev("✔ 登录生产后台", "ok", "admin 登录成功，会话已建立（302→JSESSIONID）")

        # 2 创建
        set_phase("新建流水线任务")
        ev("▶ 新建流水线任务", "run")
        gate()
        j = api("/create", "POST", {
            "title": "新款防蓝光眼镜，面向长时间用电脑的办公人群，突出轻薄舒适与护眼，用于门店短视频种草",
            "mode": "STEP_REVIEW"})
        task = (j.get("data") or {}).get("taskId")
        if not task:
            raise RuntimeError("创建失败：" + json.dumps(j, ensure_ascii=False)[:300])
        with LOCK:
            STATE["task"] = task
        ev("✔ 新建流水线任务", "ok", "taskId=%s  %dms" % (task, j["__ms"]))

        # 3 步骤1
        set_phase("① 选题分析")
        set_step(0, "生成中")
        ev("▶ ① 选题分析（AI生成）", "run")
        gate()
        j = api("/%s/start" % task, "POST")
        d = j.get("data") or {}
        s1 = d.get("step1Status")
        set_step(0, "已完成" if s1 == "DONE" else str(s1))
        ev("✔ ① 选题分析", "ok" if s1 in ("DONE", "REVIEW") else "err",
           "step1Status=%s  %dms\n%s" % (s1, j["__ms"], (d.get("step1Output") or "")[:300]))

        # 4 步骤2
        set_phase("② 标题生成")
        set_step(1, "生成中")
        ev("▶ 审核① + ②标题生成", "run")
        gate()
        api("/%s/approve" % task, "POST", {})
        j = api("/%s/next" % task, "POST")
        d = j.get("data") or {}
        set_step(1, "已完成" if d.get("step2Status") == "DONE" else str(d.get("step2Status")))
        ev("✔ ② 标题生成", "ok", "step2Status=%s  %dms\n%s"
           % (d.get("step2Status"), j["__ms"], (d.get("step2Output") or "")[:260]))

        # 5 步骤3
        set_phase("③ 正文生成")
        set_step(2, "生成中")
        ev("▶ 审核② + ③正文生成", "run")
        gate()
        api("/%s/approve" % task, "POST", {})
        j = api("/%s/next" % task, "POST")
        d = j.get("data") or {}
        set_step(2, "已完成" if d.get("step3Status") == "DONE" else str(d.get("step3Status")))
        ev("✔ ③ 正文生成", "ok", "step3Status=%s  %dms\n%s"
           % (d.get("step3Status"), j["__ms"], (d.get("step3Output") or "")[:260]))

        # 6 人工改写
        set_phase("人工改写标题")
        ev("▶ 人工改写标题（EDITED）", "run")
        gate()
        j = api("/%s/step/2/edit" % task, "POST", {
            "content": "1. 眼睛干了一整天？戴上它瞬间舒服了\n2. 30秒讲清！防蓝光眼镜是真有用还是智商税？\n3. 轻到忘记戴！开箱防蓝光眼镜被重量惊到"})
        d = j.get("data") or {}
        ev("✔ 人工改写标题", "ok", "step2Status=%s（人工改写标记）\n%s"
           % (d.get("step2Status"), (d.get("step2Output") or "")[:180]))

        # 7 步骤4
        set_phase("④ 脚本生成")
        set_step(3, "生成中")
        ev("▶ 审核③ + ④脚本生成", "run")
        gate()
        api("/%s/approve" % task, "POST", {})
        j = api("/%s/next" % task, "POST")
        d = j.get("data") or {}
        set_step(3, "已完成" if d.get("step4Status") == "DONE" else str(d.get("step4Status")))
        ev("✔ ④ 脚本生成", "ok", "step4Status=%s  %dms\n%s"
           % (d.get("step4Status"), j["__ms"], (d.get("step4Output") or "")[:240]))

        # 8 步骤5
        set_phase("⑤ 发布建议")
        set_step(4, "生成中")
        ev("▶ 审核④ + ⑤发布建议", "run")
        gate()
        api("/%s/approve" % task, "POST", {})
        j = api("/%s/next" % task, "POST")
        d = j.get("data") or {}
        set_step(4, "已完成" if d.get("step5Status") == "DONE" else str(d.get("step5Status")))
        ev("✔ ⑤ 发布建议", "ok", "step5Status=%s  %dms\n%s"
           % (d.get("step5Status"), j["__ms"], (d.get("step5Output") or "")[:240]))

        # 9 最终审核
        set_phase("最终审核 → 自动出片")
        ev("▶ 最终审核 → 触发自动出片", "run")
        gate()
        j = api("/%s/approve" % task, "POST")
        d = j.get("data") or {}
        ev("✔ 最终审核", "ok", "status=%s  step=%s（进入视频生成）"
           % (d.get("status"), d.get("currentStep")))

        # 10 等视频
        set_phase("豆包出片中")
        ev("▶ 等待豆包出片", "run")
        done = False
        for i in range(1, 21):
            gate()
            time.sleep(20)
            j = api("/%s/video-status" % task, "GET")
            d = j.get("data") or {}
            st = d.get("status")
            with LOCK:
                STATE["video"] = "已就绪" if d.get("videoUrl") else "生成中 %d/%d" % (i, 20)
            ev("  第%d次轮询：status=%s 视频=%s" % (i, st, "已就绪" if d.get("videoUrl") else "生成中"), "info")
            if st == "COMPLETED" and d.get("videoUrl"):
                ev("✔ 视频生成完成", "ok", str(d.get("videoUrl"))[:120])
                done = True
                break
            if st == "FAILED":
                raise RuntimeError("视频生成失败")
        if not done:
            raise RuntimeError("视频超时未就绪")

        # 11 素材包
        set_phase("取人工发布素材包")
        j = api("/%s/publish-kit" % task, "GET")
        k = j.get("data") or {}
        ev("✔ 人工发布素材包", "ok",
           "标题：%s\n正文 %d 字  标签：%s\n视频：%s"
           % (str(k.get("title") or "")[:40], len(str(k.get("content") or "")),
              str(k.get("tags") or "")[:60], str(k.get("videoUrl") or "")[:70]))

        set_phase("已完成（待发布）")
        with LOCK:
            STATE["finished"] = True
            STATE["running"] = False
        ev("全流程完成。点「🚀 执行发布」验证发布环节（默认只发哔哩哔哩）。", "ok")
    except Exception as e:
        set_phase("出错：" + str(e)[:40])
        with LOCK:
            STATE["running"] = False
        ev("✖ 流程中断", "err", str(e))


def do_publish(platforms):
    task = STATE.get("task")
    if not task:
        return {"success": False, "message": "尚无任务"}
    with LOCK:
        STATE["phase"] = "发布中：" + ",".join(platforms)
    ev("▶ 执行发布（%s）" % ",".join(platforms), "run")
    j = api("/%s/publish" % task, "POST", {"platforms": platforms})
    d = j.get("data") or {}
    s = ("流水线 status=%s  publishStatus=%s\n目标平台：%s"
         % (d.get("status"), d.get("publishStatus"), d.get("publishPlatforms")))
    for t in (j.get("tasks") or []):
        s += "\n  [%s] %s  %s" % (t.get("platform"), t.get("status"),
                                  str(t.get("result") or "")[:110])
    with LOCK:
        STATE["publish"] = s
        STATE["phase"] = "发布完成（%s）" % d.get("publishStatus")
    ev(("✔ " if j.get("success") else "✖ ") + "发布返回",
       "ok" if j.get("success") else "err", s)
    return j


PASS_HDRS = ("accept-ranges", "content-range", "etag", "last-modified")


def pass_headers(hdr):
    """透传媒体播放必需的响应头（缺 Content-Range 会让 Chromium 报 Format error）"""
    out = {}
    for k, v in (hdr or {}).items():
        if k.lower() in PASS_HDRS:
            out[k] = v
    return out


def rewrite_html(body: bytes) -> bytes:
    try:
        txt = body.decode("utf-8")
    except Exception:
        return body
    txt = re.sub(r'(href|src|action)=(["\'])/', r'\1=\2/p/', txt)
    txt = re.sub(r'(["\'])/(merchant|static|assets|css|js|favicon)', r'\1/p/\2', txt)
    txt = re.sub(r'url\((["\']?)/', r'url(\1/p/', txt)
    return txt.encode("utf-8")


class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        pass

    def _send(self, code, ctype, body, extra=None):
        if isinstance(body, str):
            body = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        try:
            self.wfile.write(body)
        except Exception:
            pass

    def _body(self):
        n = int(self.headers.get("Content-Length") or 0)
        return self.rfile.read(n) if n else None

    def do_GET(self):
        self.route("GET")

    def do_POST(self):
        self.route("POST")

    def route(self, method):
        p = self.path.split("?")[0]
        qs = ("?" + self.path.split("?", 1)[1]) if "?" in self.path else ""
        body = self._body()

        if p in ("/", "/index.html"):
            self._send(200, "text/html; charset=utf-8", PAGE)
            return

        if p == "/play":
            # 自动演示播放器：iframe 内嵌真实后台页面 + 叠加会动的鼠标指针
            with LOCK:
                logged = STATE["logged"]
            if not logged:
                ok, _c = do_login()
                with LOCK:
                    STATE["logged"] = ok
            try:
                with open(os.path.join(BASE_DIR, "demo_play.html"), "rb") as fh:
                    page = fh.read()
            except Exception as e:
                page = ("MISSING demo_play.html: %s" % e).encode("utf-8")
            self._send(200, "text/html; charset=utf-8", page)
            return

        if p == "/state":
            with LOCK:
                snap = json.dumps(STATE, ensure_ascii=False)
            self._send(200, "application/json; charset=utf-8", snap)
            return

        if p == "/videos":
            with LOCK:
                logged = STATE["logged"]
            if not logged:
                ok, _c = do_login()
                with LOCK:
                    STATE["logged"] = ok
            j = api("/list", "GET")
            rows = j.get("data") or []
            out = []
            for r in rows:
                vu = r.get("videoUrl") or ""
                if not vu:
                    continue
                out.append({
                    "taskId": r.get("taskId"),
                    "title": (r.get("title") or "")[:60],
                    "status": r.get("status"),
                    "publishStatus": r.get("publishStatus") or "-",
                    "videoUrl": vu,
                    "createdAt": str(r.get("createdAt") or "")[:19],
                })
            self._send(200, "application/json; charset=utf-8",
                       json.dumps({"ok": True, "list": out}, ensure_ascii=False))
            return

        if p == "/do/review":
            try:
                b = json.loads((body or b"{}").decode("utf-8"))
            except Exception:
                b = {}
            tid, act = b.get("taskId"), b.get("action")
            plats = b.get("platforms") or ["哔哩哔哩"]
            if not tid:
                self._send(200, "application/json; charset=utf-8",
                           json.dumps({"ok": False, "message": "缺少 taskId"}))
                return
            if act == "reject":
                j = api("/%s/reject" % tid, "POST",
                        {"reviewNote": b.get("note") or "人工审核未通过（视频审核台）"})
                msg = "驳回 %s → %s" % (tid, (j.get("data") or {}).get("status"))
                kind = "ok" if j.get("success") else "err"
                ev("审核驳回 " + tid, kind, json.dumps(j.get("data") or {}, ensure_ascii=False)[:200])
            else:
                j = api("/%s/publish" % tid, "POST", {"platforms": plats})
                d = j.get("data") or {}
                msg = "通过并发布 %s → publishStatus=%s" % (tid, d.get("publishStatus"))
                for t in (j.get("tasks") or []):
                    msg += "\n  [%s] %s %s" % (t.get("platform"), t.get("status"),
                                               str(t.get("result") or "")[:90])
                kind = "ok" if j.get("success") else "err"
                ev("审核通过并发布 " + tid + " → " + ",".join(plats), kind, msg)
            self._send(200, "application/json; charset=utf-8",
                       json.dumps({"ok": j.get("success", False), "message": msg},
                                  ensure_ascii=False))
            return

        if p == "/do/start":
            with LOCK:
                running = STATE["running"]
                logged = STATE["logged"]
            if not running:
                if not logged:
                    threading.Thread(target=run_flow, daemon=True).start()
                    started = True
                else:
                    started = False
            else:
                started = False
            self._send(200, "application/json; charset=utf-8",
                       json.dumps({"started": started}))
            return

        if p == "/do/pause":
            with LOCK:
                STATE["paused"] = not STATE["paused"]
                pv = STATE["paused"]
            self._send(200, "application/json; charset=utf-8",
                       json.dumps({"paused": pv}))
            return

        if p == "/do/publish":
            pl = ["哔哩哔哩"]
            try:
                if body:
                    pl = json.loads(body.decode("utf-8")).get("platforms") or pl
            except Exception:
                pass
            r = do_publish(pl)
            self._send(200, "application/json; charset=utf-8",
                       json.dumps({"ok": True}, ensure_ascii=False))
            return

        if p == "/preview":
            ensure_login()
            try:
                html = io.open("_preview_video.html", encoding="utf-8").read()
            except Exception as e:
                html = "预览文件缺失：%s" % e
            self._send(200, "text/html; charset=utf-8", html)
            return

        if p.startswith("/merchant/"):
            # 原样代理：预览页与生产模板完全同构，页面内 /merchant/* 资源与接口直连
            code, hdr, rb = upstream_do(method, p + qs, self.headers, body)
            self._send(code, hdr.get("Content-Type", "application/octet-stream"),
                       rb, pass_headers(hdr))
            return

        if p.startswith("/proxy/"):
            up = "/" + p[len("/proxy/"):] + qs
            code, hdr, rb = upstream_do(method, up, self.headers, body)
            self._send(code, hdr.get("Content-Type", "application/json; charset=utf-8"), rb)
            return

        if p.startswith("/p/"):
            # 生产页面代理：先确保持有登录态（用户只给一次账号，服务端统一代持）
            ensure_login()
            up = "/" + p[len("/p/"):] + qs
            code, hdr, rb = upstream_do(method, up, self.headers, body)
            ctype = hdr.get("Content-Type", "text/html; charset=utf-8")
            if "text/html" in ctype:
                rb = rewrite_html(rb)
            loc = hdr.get("Location")
            extra = pass_headers(hdr)
            if loc and loc.startswith("/"):
                extra["Location"] = "/p" + loc
            self._send(code, ctype, rb, extra)
            return

        self._send(404, "text/plain; charset=utf-8", "not found")


class TS(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


PAGE = r"""<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>创作流水线 · 生产后台实时操作演示</title>
<style>
*{box-sizing:border-box}
body{margin:0;font-family:-apple-system,"Microsoft YaHei",Segoe UI,sans-serif;background:#f5f6f8;color:#1f2329}
.top{background:#fff;border-bottom:1px solid #e3e6eb;padding:10px 16px;display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.top h1{font-size:15px;margin:0;font-weight:600}
.dot{width:9px;height:9px;border-radius:50%;background:#c9cdd4;display:inline-block}
.dot.on{background:#18a058;box-shadow:0 0 0 3px rgba(24,160,88,.15)}
.dot.run{background:#f0a020;box-shadow:0 0 0 3px rgba(240,160,32,.15)}
.dot.err{background:#d03050;box-shadow:0 0 0 3px rgba(208,48,80,.15)}
.bar{display:flex;gap:7px;flex-wrap:wrap;align-items:center}
button{font-size:12px;padding:6px 12px;border:1px solid #d0d5dd;border-radius:6px;background:#fff;cursor:pointer;color:#1f2329}
button:hover{border-color:#3b7ddd;color:#3b7ddd}
button.pri{background:#3b7ddd;border-color:#3b7ddd;color:#fff}
button.pri:hover{background:#2f6bc4;color:#fff}
button:disabled{opacity:.45;cursor:not-allowed}
.meta{font-size:11px;color:#8a919f;margin-left:auto}
.phase{font-size:12px;color:#3b7ddd;font-weight:600;background:#eef4fd;padding:3px 9px;border-radius:5px}
.wrap{display:flex;gap:10px;padding:10px;height:calc(100vh - 106px)}
.left{flex:1 1 60%;display:flex;flex-direction:column;background:#fff;border:1px solid #e3e6eb;border-radius:8px;overflow:hidden}
.right{flex:1 1 40%;display:flex;flex-direction:column;background:#fff;border:1px solid #e3e6eb;border-radius:8px;overflow:hidden}
.hd{padding:8px 12px;font-size:12px;font-weight:600;border-bottom:1px solid #eef0f3;background:#fafbfc;color:#4a5058;display:flex;gap:8px;align-items:center}
.hd .tag{font-weight:400;color:#8a919f;font-size:11px;margin-left:auto}
iframe{flex:1;border:0;width:100%;background:#fff}
.log{flex:1;overflow:auto;padding:8px 12px;font-size:12px;line-height:1.65}
.ev{border-left:2px solid #e3e6eb;padding:3px 0 3px 10px;margin-bottom:6px}
.ev.ok{border-color:#18a058}.ev.run{border-color:#f0a020}
.ev.err{border-color:#d03050}.ev.info{border-color:#3b7ddd}
.ev .t{color:#8a919f;font-size:11px;margin-right:6px}
.ev .n{font-weight:600}
.ev pre{margin:4px 0 0;padding:7px 9px;background:#f7f8fa;border-radius:5px;white-space:pre-wrap;word-break:break-all;font-size:11px;color:#4a5058;max-height:160px;overflow:auto}
.pf{display:grid;grid-template-columns:repeat(5,1fr);gap:6px;padding:8px 12px;border-bottom:1px solid #eef0f3;font-size:11px}
.pf div{background:#f7f8fa;border-radius:5px;padding:5px 4px;text-align:center;color:#8a919f}
.pf div b{display:block;color:#1f2329;font-size:12px;margin-top:2px}
.pf div.done{background:#eaf7ef}.pf div.done b{color:#18a058}
.pf div.fail{background:#fdecef}.pf div.fail b{color:#d03050}
.pf div.run{background:#fdf6e9}.pf div.run b{color:#f0a020}
#review{padding:10px 12px}
.rvtop{font-size:12px;color:#4a5058;background:#f7f8fa;border-radius:6px;padding:8px 10px;margin-bottom:10px;line-height:1.6}
.vc{border:1px solid #e3e6eb;border-radius:8px;padding:10px;margin-bottom:10px;background:#fff}
.vc video{width:100%;max-height:230px;background:#000;border-radius:6px}
.vc .ti{font-size:12px;font-weight:600;margin:8px 0 4px}
.vc .mi{font-size:11px;color:#8a919f;margin-bottom:8px;line-height:1.6}
.vc .ac{display:flex;gap:7px;align-items:center;flex-wrap:wrap}
.vc select{font-size:12px;padding:5px 7px;border:1px solid #d0d5dd;border-radius:5px}
.bt-ok{background:#18a058;border-color:#18a058;color:#fff}
.bt-ok:hover{background:#0f8a4a;color:#fff;border-color:#0f8a4a}
.bt-no{background:#fff;border-color:#d03050;color:#d03050}
.bt-no:hover{background:#d03050;color:#fff}
.res{font-size:11px;margin-top:7px;padding:7px 9px;background:#f7f8fa;border-radius:5px;white-space:pre-wrap;color:#4a5058}
</style>
</head>
<body>
<div class="top">
  <span class="dot" id="dot"></span>
  <h1>创作流水线 · 生产后台实时操作演示</h1>
  <span class="phase" id="phase">未开始</span>
  <div class="bar">
    <button class="pri" id="btnStart">▶ 开始全流程</button>
    <button id="btnPause">⏸ 暂停</button>
    <button id="btnReload">🔄 刷新后台画面</button>
    <button id="btnPub" disabled>🚀 执行发布</button>
    <button id="btnReview">🎬 视频审核</button>
  </div>
  <span class="meta" id="meta">127.0.0.1:8099 → 隧道18090 → 121.229.160.2:8090</span>
</div>
<div class="wrap">
  <div class="left">
    <div class="hd">生产后台真实画面 <span class="tag" id="frTag">/merchant/ai/pipeline</span></div>
    <iframe id="fr" src="/p/merchant/ai/pipeline"></iframe>
  </div>
  <div class="right">
    <div class="hd">操作步骤 · 实时日志 <span class="tag" id="taskTag">—</span></div>
    <div class="pf" id="pf"></div>
    <div class="log" id="log"></div>
    <div id="review" style="display:none;overflow:auto;flex:1"></div>
  </div>
</div>
<script>
const NAMES=["①选题","②标题","③正文","④脚本","⑤建议"];
let lastLen=0, lastTask=null, lastPhase="";
const $=id=>document.getElementById(id), fr=()=>$("fr");

function ui(fn){ try{ return fn(fr().contentWindow); }catch(e){ return null; } }
function uiTab(){
  try{ const w=fr().contentWindow,d=w.document;
    const b=d.getElementById("tabbtn-pipeline"); if(b) b.click();
    setTimeout(()=>{ try{ w.loadPipeline && w.loadPipeline(); }catch(e){} },700);
  }catch(e){}
}
function uiOpenTask(t){
  try{ const w=fr().contentWindow;
    if(typeof w.plOpenTask==="function") w.plOpenTask(t);
  }catch(e){}
}
function gotoPipe(){ return new Promise(r=>{ fr().src="/p/merchant/ai/pipeline"; fr().onload=()=>setTimeout(()=>{uiTab();r();},1500); }); }

async function render(){
  let s;
  try{ s = await (await fetch("/state")).json(); }catch(e){ return; }
  $("phase").textContent = s.phase + (s.video&&s.video!=="—" ? " · 视频:"+s.video : "");
  $("dot").className = "dot" + (s.running?" run":(s.finished?" on":(s.log.some(x=>x.kind==="err")?" err":"")));
  $("taskTag").textContent = s.task || "—";
  $("btnPub").disabled = !(s.task && s.finished);

  let h="";
  for(let i=0;i<5;i++){
    const v=s.steps[i]||"—";
    const cls = v==="已完成"?"done":(String(v).includes("生成中")?"run":((v==="—"||!v)?"":"fail"));
    h += `<div class="${cls}">${NAMES[i]}<b>${v}</b></div>`;
  }
  $("pf").innerHTML=h;

  if(s.log.length!==lastLen){
    const atBottom = $("log").scrollHeight - $("log").scrollTop - $("log").clientHeight < 60;
    if(s.log.length<lastLen) $("log").innerHTML="";
    for(let i=lastLen;i<s.log.length;i++){
      const e=s.log[i];
      const el=document.createElement("div");
      el.className="ev "+e.kind;
      el.innerHTML=`<span class="t">${e.t}</span><span class="n">${e.name}</span>`+
        (e.detail?`<pre>${e.detail.replace(/</g,"&lt;")}</pre>`:"");
      $("log").appendChild(el);
    }
    lastLen=s.log.length;
    if(atBottom) $("log").scrollTop=1e9;
  }
  if(s.task && s.task!==lastTask){ lastTask=s.task; setTimeout(()=>{ uiTab(); uiOpenTask(s.task); },1500); }
  if(s.phase!==lastPhase){ lastPhase=s.phase; setTimeout(()=>uiTab(),800); }
  if(s.publish){
    const el=document.createElement("div");
    el.className="ev "+(s.publish.includes("FAILED")?"err":"ok");
    el.innerHTML=`<span class="n">发布结果</span><pre>${s.publish.replace(/</g,"&lt;")}</pre>`;
    if(!document.getElementById("pubres")){ el.id="pubres"; $("log").appendChild(el); }
  }
}
$("btnStart").onclick=async()=>{ await fetch("/do/start",{method:"POST"}); };
$("btnPause").onclick=async()=>{ const r=await (await fetch("/do/pause",{method:"POST"})).json();
  $("btnPause").textContent = r.paused?"▶ 继续":"⏸ 暂停"; };
$("btnReload").onclick=()=>{ gotoPipe().then(()=>{ if(lastTask) setTimeout(()=>uiOpenTask(lastTask),1200); }); };
$("btnPub").onclick=async()=>{ $("btnPub").disabled=true;
  await fetch("/do/publish",{method:"POST",headers:{"Content-Type":"application/json"},
    body:JSON.stringify({platforms:["哔哩哔哩"]})});
  setTimeout(()=>{ $("btnPub").disabled=false; },8000); };

let reviewMode=false;
$("btnReview").onclick=()=>{
  reviewMode=!reviewMode;
  $("review").style.display=reviewMode?"block":"none";
  $("log").style.display=reviewMode?"none":"block";
  $("pf").style.display=reviewMode?"none":"grid";
  $("btnReview").textContent=reviewMode?"📋 流程日志":"🎬 视频审核";
  if(reviewMode) loadVideos();
};
async function loadVideos(){
  $("review").innerHTML='<div class="rvtop">加载中…</div>';
  const r=await (await fetch("/videos")).json();
  const list=r.list||[];
  const today=list.filter(v=>String(v.createdAt).slice(0,10)==="2026-10-08").length;
  let h=`<div class="rvtop"><b>共 ${list.length} 条带视频任务</b>，其中今天(10-08)生成 <b>${today}</b> 条。<br>
    播放确认后点「通过并发布」或「驳回」：通过=调真实发布接口；驳回=写审核意见并退回。</div>`;
  list.forEach(v=>{
    h+=`<div class="vc">
      <video src="/p${v.videoUrl}" controls preload="metadata"></video>
      <div class="ti">${(v.title||"（无标题）").replace(/</g,"&lt;")}</div>
      <div class="mi">taskId：${v.taskId} ｜ 状态：${v.status} ｜ 发布：${v.publishStatus} ｜ 生成：${v.createdAt}</div>
      <div class="ac">
        <select class="sel"><option>哔哩哔哩</option><option>头条号</option><option>小红书</option><option>抖音</option><option>快手</option></select>
        <button class="bt-ok" onclick="reviewAct('${v.taskId}','approve',this)">✓ 通过并发布</button>
        <button class="bt-no" onclick="reviewAct('${v.taskId}','reject',this)">✗ 驳回</button>
      </div>
      <div class="res" style="display:none"></div>
    </div>`;
  });
  $("review").innerHTML=h;
}
window.reviewAct=async function(tid,act,btn){
  const card=btn.closest(".vc"), plat=card.querySelector(".sel").value, res=card.querySelector(".res");
  if(act==="approve" && !confirm("确认审核通过并真实发布到 "+plat+" ？")) return;
  btn.disabled=true; res.style.display="block"; res.textContent="提交中…";
  const r=await (await fetch("/do/review",{method:"POST",headers:{"Content-Type":"application/json"},
    body:JSON.stringify({taskId:tid,action:act,platforms:[plat],note:"视频审核台：人工驳回"})})).json();
  res.textContent=(r.ok?"✔ ":"✖ ")+(r.message||"");
  btn.disabled=false;
  setTimeout(()=>uiTab(),1200);
};

render(); setInterval(render, 2000);
setTimeout(()=>{ if(!lastTask) fetch("/do/start",{method:"POST"}); }, 1500);
</script>
</body>
</html>
"""

if __name__ == "__main__":
    with TS(("127.0.0.1", LISTEN_PORT), Handler) as httpd:
        print("demo server on http://127.0.0.1:%d" % LISTEN_PORT, flush=True)
        httpd.serve_forever()
