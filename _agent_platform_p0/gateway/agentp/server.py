"""HTTP 面。

只有一个业务出口：POST /internal/v1/chat。
没有"顺便加个 /v1/models 直连"这种后门——一旦存在，运行时就会绕过闸门去调它，
这正是本项目 gen-copy 直连外部模型绕开计费的事故形态。
"""

from __future__ import annotations

import json
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from .errors import ApiError
from .gate import GateService


class Handler(BaseHTTPRequestHandler):
    server_version = "agentp-gw/0.1"
    protocol_version = "HTTP/1.1"

    # gate 由 make_server 注入到类属性
    gate: GateService = None  # type: ignore[assignment]

    def log_message(self, fmt: str, *args) -> None:  # noqa: A003
        # 不打印请求行到 stderr；结构化日志由 _log 统一输出
        pass

    # ------------------------------------------------------------ 工具
    def _json(self, status: int, payload: dict) -> None:
        raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def _body(self) -> dict:
        n = int(self.headers.get("Content-Length") or 0)
        if n <= 0:
            return {}
        if n > 8 * 1024 * 1024:
            raise ApiError("BAD_REQUEST", "请求体超过 8MB")
        raw = self.rfile.read(n)
        try:
            obj = json.loads(raw)
        except Exception as e:  # noqa: BLE001
            raise ApiError("BAD_REQUEST", f"请求体不是合法 JSON: {type(e).__name__}") from e
        if not isinstance(obj, dict):
            raise ApiError("BAD_REQUEST", "请求体必须是 JSON 对象")
        return obj

    # ------------------------------------------------------------ 路由
    def _toolgw(self):
        return self.gate.toolgw

    def do_GET(self) -> None:  # noqa: N802
        try:
            if self.path.startswith("/internal/v1/tool/"):
                self._tool_get()
                return
            if self.path == "/healthz":
                st = self.gate.status()
                ok = st["bucket"] is not None
                self._json(200 if ok else 503, {"ok": ok, "tenant": st["tenant"],
                                                "ticket": st["ticket"]})
                return
            if self.path == "/internal/v1/status":
                self._json(200, self.gate.status())
                return
            if self.path == "/internal/v1/quota":
                st = self.gate.status()
                self._json(200, {"tenant": st["tenant"], "bucket": st["bucket"],
                                 "ticket": st["ticket"]})
                return
            self._json(404, {"code": "NOT_FOUND", "message": "未知路径"})
        except ApiError as e:
            self._json(e.http_status, e.to_payload())
        except Exception as e:  # noqa: BLE001
            self._json(500, {"code": "INTERNAL", "message": type(e).__name__})

    # ------------------------------------------------------------ 工具网关
    def _tenant(self) -> str:
        return (self.headers.get("X-Tenant") or "").strip() or self.gate.config.tenant

    def _tool_get(self) -> None:
        gw = self._toolgw()
        tenant = self._tenant()
        path = self.path.split("?", 1)[0]
        qs = self.path.split("?", 1)[1] if "?" in self.path else ""
        if path == "/internal/v1/tool/registry":
            self._json(200, {"tools": gw.store.list_tools(tenant)})
            return
        if path == "/internal/v1/tool/invocations":
            self._json(200, {"invocations": gw.store.list_invocations(tenant, 100)})
            return
        if path == "/internal/v1/tool/approvals":
            status = None
            for kv in qs.split("&"):
                if kv.startswith("status="):
                    status = kv.split("=", 1)[1]
            # ★ 列表前先结算超时：审批超时的语义是"拒绝"，而不是"继续挂着等".
            #   不结算的话控制台会一直显示 PENDING，而实际这张工单早已失效。
            gw.store.expire_approvals(tenant, _now_iso())
            self._json(200, {"approvals": gw.store.list_approvals(tenant, status)})
            return
        if path == "/internal/v1/tool/scope":
            run_id = ""
            for kv in qs.split("&"):
                if kv.startswith("run_id="):
                    run_id = kv.split("=", 1)[1]
            if not run_id:
                raise ApiError("BAD_REQUEST", "缺少 run_id")
            self._json(200, {"run_id": run_id, "scope": gw.store.run_scope(run_id)})
            return
        self._json(404, {"code": "NOT_FOUND", "message": "未知路径"})

    def do_POST(self) -> None:  # noqa: N802
        try:
            if self.path.startswith("/internal/v1/tool"):
                self._tool_post()
                return
            if self.path != "/internal/v1/chat":
                self._json(404, {"code": "NOT_FOUND", "message": "未知路径"})
                return
            tenant = (self.headers.get("X-Tenant") or "").strip()
            if not tenant:
                # 单租户数据面：缺 header 时落到实例绑定的租户。
                # 显式给了别的租户则拒绝（见 gate.chat）。
                tenant = self.gate.config.tenant
            request_id = (self.headers.get("X-Request-Id") or "").strip()
            run_id = (self.headers.get("X-Agent-Run") or "").strip() or None
            body = self._body()
            out = self.gate.chat(tenant, request_id, run_id, body)
            self._json(200, out)
        except ApiError as e:
            self._json(e.http_status, e.to_payload())
        except BrokenPipeError:
            pass
        except Exception as e:  # noqa: BLE001
            # 不把堆栈暴露给调用方；错误类型进日志（生产由 observability 脱敏）
            print(f"[gw] 未预期异常: {type(e).__name__}: {e}", file=sys.stderr)
            self._json(500, {"code": "INTERNAL", "message": "内部错误"})


    def _tool_post(self) -> None:
        gw = self._toolgw()
        tenant = self._tenant()
        body = self._body()
        path = self.path.split("?", 1)[0]

        if path == "/internal/v1/tool/register":
            self._json(200, gw.register(tenant, body))
            return

        if path == "/internal/v1/tool/agent":
            # 注册 Agent 定义（控制面职责）。这里给的是**声明**，
            # 不是运行时临时申请 —— 见 bind_run 的注释。
            code = str(body.get("code") or "")
            if not code:
                raise ApiError("BAD_REQUEST", "缺少 code")
            gw.store.upsert_agent_def(
                tenant, code, int(body.get("version") or 1),
                str(body.get("display_name") or code),
                [str(x) for x in (body.get("tool_allowlist") or [])])
            self._json(200, {"code": code, "version": int(body.get("version") or 1),
                             "tool_allowlist": body.get("tool_allowlist") or []})
            return

        if path == "/internal/v1/tool/run":
            # ★ 不传 allow_inline_scope=True：HTTP 面一律以 dp_agent_def 为准。
            #   让调用方自带 allowlist 等于让它给自己扩权限（规范 03 §4 第 3 层）。
            self._json(200, gw.bind_run(
                tenant, str(body.get("run_id") or ""), body.get("agent_code"),
                body.get("agent_version"), body.get("tool_allowlist")))
            return

        if path == "/internal/v1/tool/approve":
            self._json(200, gw.decide(
                tenant, str(body.get("approval_id") or ""), bool(body.get("approve")),
                str(body.get("user_id") or self.headers.get("X-User-Id") or "")))
            return

        # POST /internal/v1/tools/{name}/invoke —— 契约见 01 文档 5.2
        prefix = "/internal/v1/tools/"
        if path.startswith(prefix) and path.endswith("/invoke"):
            name = path[len(prefix):-len("/invoke")]
            if not name:
                raise ApiError("BAD_REQUEST", "缺少工具名")
            out = gw.invoke(
                tenant,
                (self.headers.get("X-Agent-Run") or "").strip() or None,
                (self.headers.get("X-Turn-Id") or "").strip(),
                name,
                body.get("args") or {},
                approval_id=body.get("approval_id"),
                role=(self.headers.get("X-Role") or "").strip() or None,
            )
            self._json(200, out)
            return

        self._json(404, {"code": "NOT_FOUND", "message": "未知路径"})


def make_server(gate: GateService, listen: str) -> ThreadingHTTPServer:
    host, port = _split_listen(listen)

    class Srv(ThreadingHTTPServer):
        daemon_threads = True
        # 默认 listen backlog 只有 5，并发验收时会大量 ConnectionRefused，
        # 现场批量调用也会撞上同一个问题
        request_queue_size = 512
        allow_reuse_address = True

    # 每个 server 绑定自己的 Handler 子类：Handler.gate 是类属性，
    # 直接改基类会让同进程里的多个实例互相串台（测试里踩过）。
    # 注意不能在 class 体里写 `gate = gate`——类体不构成闭包，会 NameError。
    class Bound(Handler):
        pass

    Bound.gate = gate
    return Srv((host, port), Bound)


def _split_listen(listen: str) -> tuple[str, int]:
    if listen.startswith(":"):
        return "0.0.0.0", int(listen[1:])
    host, _, port = listen.rpartition(":")
    return host or "0.0.0.0", int(port)


def _now_iso() -> str:
    import datetime as _dt

    return _dt.datetime.now(tz=_dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
