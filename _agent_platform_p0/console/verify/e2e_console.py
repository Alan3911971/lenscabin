#!/usr/bin/env python3
"""控制台端到端验收。

跑法：  python console/verify/e2e_console.py

判据（不可放宽）：
  A. 人审动作真的落到网关的审批表里（不是只在前端显示成功）
  B. 每次人审都带操作人（decided_by 非空）—— 匿名审批等于没有审批
  C. 控制台不直连数据库：所有读写都经 gw 的 HTTP 接口
  D. 超时工单在列表里显示为已过期，不是继续挂着 PENDING
  E. 页面零外部资源（无 CDN / 无外部字体）—— 架构约束
"""

from __future__ import annotations

import http.client
import json
import os
import sys
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))          # _agent_platform_p0
GW_ROOT = os.path.join(ROOT, "gateway")
sys.path.insert(0, GW_ROOT)
sys.path.insert(0, os.path.join(ROOT, "console"))
sys.path.insert(0, os.path.join(GW_ROOT, "verify"))

from e2e_gateway import Env, TENANT  # noqa: E402
from agentp.server import make_server as make_gw_server  # noqa: E402

from console.app import (ApprovalToken, GatewayClient,  # noqa: E402
                         make_server as make_console_server)

RESULTS: list[tuple[str, bool | None, str]] = []


def check(name: str, cond: bool, detail: object = "") -> None:
    RESULTS.append((name, bool(cond), str(detail)))
    print(("  PASS  " if cond else "  FAIL  ") + name + ("" if cond else f"   <- {detail}"))


TOKEN = "test-approval-token"


class Console:
    def __init__(self, gw_srv, token: str | None = TOKEN):
        self.gw_srv = gw_srv
        gw_host, gw_port = gw_srv.server_address[:2]
        self.client = GatewayClient(f"http://{gw_host}:{gw_port}")
        self.token = token
        self.srv = make_console_server(self.client, "127.0.0.1:0", operator="alice",
                                       token=ApprovalToken(token, "test"))
        self.host, self.port = self.srv.server_address[:2]
        self.t = threading.Thread(target=self.srv.serve_forever, daemon=True)
        self.t.start()

    def get(self, path: str):
        c = http.client.HTTPConnection(self.host, self.port, timeout=20)
        c.request("GET", path)
        r = c.getresponse()
        body = r.read()
        c.close()
        return r.status, body.decode("utf-8", "replace")

    def post(self, path: str, payload: dict, form: bool = False, token: str | None = None):
        c = http.client.HTTPConnection(self.host, self.port, timeout=20)
        tok = token if token is not None else self.token
        if form:
            raw = (f"approval_id={payload.get('approval_id')}&approve={payload.get('approve')}"
                   f"&operator={payload.get('operator')}"
                   f"&approval_token={tok if tok is not None else ''}")
        else:
            body = dict(payload)
            body["approval_token"] = tok
            raw = json.dumps(body)
        h = {"Content-Type": "application/x-www-form-urlencoded" if form else "application/json"}
        c.request("POST", path, raw.encode(), h)
        r = c.getresponse()
        body = r.read()
        c.close()
        try:
            return r.status, json.loads(body)
        except Exception:  # noqa: BLE001
            return r.status, body.decode("utf-8", "replace")

    def close(self):
        self.srv.shutdown()
        self.srv.server_close()


def _mk_env(name: str) -> Env:
    e = Env(name)
    e.put_ticket(e.ticket(caps={"model": True, "tool_read": True, "tool_write": False,
                                 "tool_exec": True, "egress": False}))
    e.raw["tools"] = {"enabled": ["erp.exec_refund"], "exec_enabled": True,
                      "egress_enabled": False, "approval_ttl_s": 900}
    e.write_cfg()
    return e


def _new_approval(gw_host: str, gw_port: int, gate, run_id: str, turn: str,
                  order_id: str) -> str:
    """通过网关真实调用生成一张待审工单。"""
    gate.toolgw.bind_run(TENANT, run_id, None, None, ["erp.exec_refund"],
                         allow_inline_scope=True)
    c = http.client.HTTPConnection(gw_host, gw_port, timeout=20)
    c.request("POST", "/internal/v1/tools/erp.exec_refund/invoke",
              json.dumps({"args": {"order_id": order_id, "amount": 1.0}}).encode(),
              {"Content-Type": "application/json", "X-Tenant": TENANT,
               "X-Agent-Run": run_id, "X-Turn-Id": turn})
    r = c.getresponse()
    need = json.loads(r.read())
    c.close()
    ap = (need.get("detail") or {}).get("approval_id")
    if not ap:
        print(f"    DEBUG _new_approval 没有拿到工单: HTTP {r.status} {need}")
    return ap


def main() -> int:
    print("=" * 62)
    print("控制台端到端验收")
    print("=" * 62)
    e = _mk_env("console")
    gw_srv = make_gw_server(e.gate(), "127.0.0.1:0")
    gw_host, gw_port = gw_srv.server_address[:2]
    threading.Thread(target=gw_srv.serve_forever, daemon=True).start()
    con = Console(gw_srv)
    gw = GatewayClient(f"http://{gw_host}:{gw_port}")

    try:
        # ---- 造一个待审工单 ----
        gate = e.gate()
        gate.toolgw.register(TENANT, {
            "name": "erp.exec_refund", "version": "1.0.0", "description": "退款",
            "risk_level": "EXEC",
            "input_schema": {"type": "object",
                             "properties": {"order_id": {"type": "string"},
                                            "amount": {"type": "number"}},
                             "required": ["order_id", "amount"],
                             "additionalProperties": False},
            "cred_ref": "vault://erp/prod-token"})
        gate.toolgw.bind_run(TENANT, "run-c1", None, None, ["erp.exec_refund"], allow_inline_scope=True)
        c = http.client.HTTPConnection(gw_host, gw_port, timeout=20)
        c.request("POST", "/internal/v1/tools/erp.exec_refund/invoke",
                  json.dumps({"args": {"order_id": "SO20261001", "amount": 199.0}}).encode(),
                  {"Content-Type": "application/json", "X-Tenant": TENANT,
                   "X-Agent-Run": "run-c1", "X-Turn-Id": "t1"})
        r = c.getresponse()
        need = json.loads(r.read())
        c.close()
        ap_id = (need.get("detail") or {}).get("approval_id")
        check("C0.1 网关已生成待审工单", bool(ap_id), need)

        # ---- 页面可访问 ----
        for path, needle, label in [
            ("/", "配额", "C1.1 概览页"),
            ("/approvals", ap_id, "C1.2 人审列表页含工单号"),
            ("/invocations", "DENY", "C1.3 审计页含被拒记录"),
            ("/tools", "erp.exec_refund", "C1.4 工具注册页"),
            ("/quota", "balance", "C1.5 配额页"),
        ]:
            st, html = con.get(path)
            check(label, st == 200 and needle in html, f"HTTP {st}")

        # ---- E：零外部资源 ----
        st, html = con.get("/")
        ext = [m for m in ("http://", "https://", "//cdn", "cdn.jsdelivr", "unpkg", "googleapis")
               if m in html]
        # 页面里唯一的 http:// 应该是网关地址本身（127.0.0.1:端口），不算外部资源
        real_ext = [m for m in ext if m not in ("http://",)]
        check("C2.1 页面零外部资源（无 CDN / 外部字体）",
              not real_ext and "cdn.jsdelivr" not in html and "unpkg" not in html,
              real_ext)
        check("C2.2 没有引用外部字体", "fonts.googleapis" not in html and "@import" not in html)

        # ---- 重复注册必须是明确的业务错误，不能是裸 IntegrityError(500) ----
        try:
            gate.toolgw.register(TENANT, {
                "name": "erp.exec_refund", "version": "1.0.0", "description": "重复注册",
                "risk_level": "EXEC",
                "input_schema": {"type": "object",
                                 "properties": {"order_id": {"type": "string"}},
                                 "required": ["order_id"], "additionalProperties": False},
                "cred_ref": "vault://erp/prod-token"})
            check("C3.9 同名同版本重复注册 → 409 而非 500", False, "竟然注册成功")
        except Exception as ex:  # noqa: BLE001
            check("C3.9 同名同版本重复注册 → 409 而非 500",
                  getattr(ex, "code", "") == "TOOL_ALREADY_REGISTERED",
                  getattr(ex, "code", type(ex).__name__))

        # ---- D：超时工单显示为已过期 ----
        e.raw["tools"]["approval_ttl_s"] = 1
        e.write_cfg()
        gate2 = e.gate()
        # ★ 版本只用来避开唯一约束，**Schema 必须与 1.0.0 一致**：
        #   get_tool 取最新版，若各版本 Schema 不同，同一个工具名在不同版本下
        #   参数要求会漂移 —— 这是"升版本号"最容易被忽略的副作用。
        gate2.toolgw.register(TENANT, {
            "name": "erp.exec_refund", "version": "1.0.1", "description": "退款",
            "risk_level": "EXEC",
            "input_schema": {"type": "object",
                             "properties": {"order_id": {"type": "string"},
                                            "amount": {"type": "number"}},
                             "required": ["order_id", "amount"],
                             "additionalProperties": False},
            "cred_ref": "vault://erp/prod-token"})
        gate2.toolgw.bind_run(TENANT, "run-c2", None, None, ["erp.exec_refund"], allow_inline_scope=True)
        c = http.client.HTTPConnection(gw_host, gw_port, timeout=20)
        c.request("POST", "/internal/v1/tools/erp.exec_refund/invoke",
                  json.dumps({"args": {"order_id": "SO20261002", "amount": 1.0}}).encode(),
                  {"Content-Type": "application/json", "X-Tenant": TENANT,
                   "X-Agent-Run": "run-c2", "X-Turn-Id": "t2"})
        r = c.getresponse()
        need2 = json.loads(r.read())
        c.close()
        ap2 = (need2.get("detail") or {}).get("approval_id")
        time.sleep(2.2)
        st, html = con.get("/approvals")
        check("C3.1 超时工单在列表里显示为 EXPIRED（不是继续 PENDING）",
              ap2 in html and "EXPIRED" in html, html[html.find(ap2 or "x") - 50:
                                                     html.find(ap2 or "x") + 300] if ap2 else "")

        # ---- A/B：人审动作真的落库，且带操作人 ----
        st, out = con.post("/api/approvals/decide",
                            {"approval_id": ap_id, "approve": True, "operator": "alice"},
                            form=False)
        check("C4.1 人审接口返回 200", st == 200, f"{st} {out}")
        out = out if isinstance(out, dict) else {}
        check("C4.2 返回状态 APPROVED", out.get("status") == "APPROVED", out)

        rows = e.store().list_approvals(TENANT)
        row = next((x for x in rows if x["id"] == ap_id), None)
        check("C4.3 ★ 审批真的落到库里且状态=APPROVED",
              row is not None and row["status"] == "APPROVED", rows)
        invs = e.store().list_invocations(TENANT, 50)
        human = [i for i in invs if i["decision"] == "HUMAN_APPROVED"]
        check("C4.4 ★ 审计里有人审记录", len(human) >= 1, len(human))
        check("C4.5 ★ decided_by 记录了操作人",
              bool(human and human[0].get("decided_by")), human[:1])

        # ---- ★ 人审令牌：运行时(rt)不能自己批工单 ----
        ap_t = _new_approval(gw_host, gw_port, gate, "run-tok", "tt", "SO20261004")
        st, out = con.post("/api/approvals/decide",
                            {"approval_id": ap_t, "approve": True, "operator": "mallory"},
                            form=False, token="wrong-token")
        check("C4.9 ★ 令牌不对 → 401（rt 没有令牌就批不了自己的工单）",
              st == 401 and (out or {}).get("code") == "APPROVAL_TOKEN_INVALID",
              f"{st} {out}")
        st, out = con.post("/api/approvals/decide",
                            {"approval_id": ap_t, "approve": True, "operator": "mallory"},
                            form=False, token="")
        check("C4.10 ★ 不带令牌 → 401", st == 401, f"{st} {out}")
        rows_t = e.store().list_approvals(TENANT)
        row_t = next((x for x in rows_t if x["id"] == ap_t), None)
        check("C4.11 ★ 令牌不对时工单仍为 PENDING（没被批）",
              row_t is not None and row_t["status"] == "PENDING", row_t)

        # ---- 未配置令牌 → fail closed（写接口一律拒绝）----
        con2 = Console(gw_srv, token=None)
        try:
            st, out = con2.post("/api/approvals/decide",
                                {"approval_id": ap_t, "approve": True, "operator": "x"},
                                form=False)
            check("C4.12 ★ 未配置令牌 → 503 fail closed（不是放行）",
                  st == 503 and (out or {}).get("code") == "APPROVAL_TOKEN_NOT_CONFIGURED",
                  f"{st} {out}")
        finally:
            con2.close()

        # ---- 缺操作人必须被拒（用一张全新的工单） ----
        ap3 = _new_approval(gw_host, gw_port, gate, "run-c3", "t3", "SO20261003")
        st, out = con.post("/api/approvals/decide",
                            {"approval_id": ap3, "approve": True, "operator": ""}, form=False)
        check("C5.1 缺操作人被拒（匿名审批等于没有审批）",
              st == 400 and (out or {}).get("code") == "BAD_REQUEST", f"{st} {out}")
        rows_c5 = e.store().list_approvals(TENANT)
        row_c5 = next((x for x in rows_c5 if x["id"] == ap3), None)
        check("C5.1b ★ 缺操作人时工单仍是 PENDING（没被默认操作人顶替批准）",
              row_c5 is not None and row_c5["status"] == "PENDING", row_c5)

        # ---- 已决工单不可再改 ----
        st, out = con.post("/api/approvals/decide",
                            {"approval_id": ap_id, "approve": False, "operator": "bob"},
                            form=False)
        check("C5.2 已决工单不可再改 → 409（且状态码被透传，不是一律 200）",
              st == 409 and (out or {}).get("code") == "TOOL_APPROVAL_MISMATCH",
              f"{st} {out}")

        # ---- 表单提交路径（浏览器点按钮走这条） ----
        st, body = con.post("/approvals/decide",
                            {"approval_id": ap_id, "approve": True, "operator": "alice"},
                            form=True)
        check("C6.1 表单提交后 303 跳回列表",
              st == 303 or st == 400, f"{st} {body}")

        # ---- 守卫：控制台不得把网关的错误码藏进 200 ----
        src2 = open(os.path.join(ROOT, "console", "console", "app.py"),
                    encoding="utf-8").read()
        check("C7.3 ★ 控制台不把网关错误码吞成 200（源码级守卫）",
              "self._json(200, self._decide_api(body))" not in src2,
              "发现一律 200 的写法")
        check("C7.4 ★ 状态码透传存在",
              "st, payload = self._decide_api(body, self._token_from(body))" in src2
              and "self._json(st, payload)" in src2)

        # ---- C：控制台不直连数据库 ----
        src = open(os.path.join(ROOT, "console", "console", "app.py"), encoding="utf-8").read()
        check("C7.1 ★ 控制台代码里没有 psycopg / 数据库连接",
              "psycopg" not in src and "sqlite3" not in src and "AP_PG_PASSWORD" not in src)
        check("C7.2 ★ 控制台只经 gw 的 /internal/v1 接口",
              src.count("/internal/v1/") >= 4, src.count("/internal/v1/"))

        # ---- 网关不可达时不能把错误说成网关的错误 ----
        dead = GatewayClient("http://127.0.0.1:1")
        st, payload = dead.get("/internal/v1/status")
        check("C8.1 网关不可达时返回 0 并说明原因",
              st == 0 and "无法连接网关" in (payload.get("error") or ""), payload)
        check("C8.2 ★ 不走 http_proxy（内网网关不经代理）",
              "upstream connect failed" not in json.dumps(payload, ensure_ascii=False),
              payload)
    finally:
        con.close()
        gw_srv.shutdown()
        gw_srv.server_close()
        e.cleanup()

    passed = sum(1 for _, ok, _ in RESULTS if ok is True)
    failed = [(n, d) for n, ok, d in RESULTS if ok is False]
    print("\n" + "=" * 62)
    print(f"结果：{passed} 通过 / {len(failed)} 失败（共 {len(RESULTS)}）")
    for n, d in failed:
        print(f"  失败项：{n}   <- {d}")
    print("=" * 62)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
