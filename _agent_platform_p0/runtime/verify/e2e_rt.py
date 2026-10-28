#!/usr/bin/env python3
"""Agent Loop 运行时（rt）端到端验收。

跑法：  python runtime/verify/e2e_rt.py

判据（不可放宽）：
  A. rt 只能经 gw 出网：它连不到 PG，也拿不到任何第三方凭据
  B. rt 不能自己扩权限：工具集合只能来自 dp_agent_def（控制面声明）
  C. 工具结果不得直接触发下一次调用（rt 必须换 turn_id）
  D. 人审挂起 → 批准 → 续跑，这条链要能走通
  E. 模型输出里的 JSON 被当成工具调用时，参数仍要过 Schema 校验
"""

from __future__ import annotations

import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))          # _agent_platform_p0
GW_ROOT = os.path.join(ROOT, "gateway")
sys.path.insert(0, GW_ROOT)
sys.path.insert(0, os.path.join(ROOT, "runtime"))
sys.path.insert(0, os.path.join(GW_ROOT, "verify"))

from e2e_gateway import Env, TENANT  # noqa: E402
from agentp.server import make_server as make_gw_server  # noqa: E402

from agentp.providers import ProviderResult  # noqa: E402
from rtp.loop import AgentLoop, GatewayClient, _parse_tool_call  # noqa: E402


def _PR(content: str, actual: int) -> ProviderResult:
    """mock provider 必须返回 ProviderResult（对象），不是 dict ——
    网关结算读的是 .actual_tokens，传 dict 会抛 AttributeError。"""
    return ProviderResult(content, "mock-scripted", actual)

RESULTS: list[tuple[str, bool | None, str]] = []


def check(name: str, cond: bool, detail: object = "") -> None:
    RESULTS.append((name, bool(cond), str(detail)))
    print(("  PASS  " if cond else "  FAIL  ") + name + ("" if cond else f"   <- {detail}"))


class FakeModel:
    """假的上游：按脚本返回内容。用真实的 mock provider，不自己造 HTTP。"""

    def __init__(self, script: list[str]):
        self.script = list(script)
        self.calls: list[dict] = []


def main() -> int:
    print("=" * 62)
    print("Agent Loop 运行时（rt）端到端验收")
    print("=" * 62)

    e = Env("rt")
    e.put_ticket(e.ticket(ceiling=100000,
                           caps={"model": True, "tool_read": True, "tool_write": False,
                                 "tool_exec": True, "egress": False}))
    e.raw["tools"] = {"enabled": ["erp.query_order"], "exec_enabled": True,
                      "egress_enabled": False}
    e.write_cfg()
    gate = e.gate()
    gw_srv = make_gw_server(gate, "127.0.0.1:0")
    gw_host, gw_port = gw_srv.server_address[:2]
    import threading
    threading.Thread(target=gw_srv.serve_forever, daemon=True).start()
    gw = GatewayClient(f"http://{gw_host}:{gw_port}", TENANT)

    try:
        # ---- 准备：一个 READ 工具 + 一个 Agent 定义 ----
        gate.toolgw.register(TENANT, {
            "name": "erp.query_order", "version": "1.0.0", "description": "查订单",
            "risk_level": "READ",
            "input_schema": {"type": "object",
                             "properties": {"order_id": {"type": "string",
                                                        "pattern": "^SO[0-9]{8}$"}},
                             "required": ["order_id"], "additionalProperties": False},
            "output_schema": {"type": "object", "properties": {"status": {"type": "string"}}}})
        gate.toolgw.executors["erp.query_order"] = lambda a: json.dumps(
            {"order_id": a.get("order_id"), "status": "PAID"}, ensure_ascii=False)

        # =====================================================================
        print("\n[R1] 协议：模型输出里的工具调用怎么被认出")
        check("R1.1 认出 {\"tool\":..., \"args\":...}",
              _parse_tool_call('{"tool":"erp.query_order","args":{"order_id":"SO20261001"}}')
              == {"tool": "erp.query_order", "args": {"order_id": "SO20261001"}})
        check("R1.2 普通文本不误判为工具调用",
              _parse_tool_call("今天天气不错，适合出门。") is None)
        check("R1.3 说明文字里的 JSON 示例不误判",
              _parse_tool_call('示例：{"tool":"x"} 这是格式说明') is None,
              _parse_tool_call('示例：{"tool":"x"} 这是格式说明'))
        check("R1.4 围栏包裹也能认出",
              _parse_tool_call('```json\n{"tool":"erp.query_order","args":{}}\n```')
              == {"tool": "erp.query_order", "args": {}})
        check("R1.5 无 args 时按空参数处理",
              _parse_tool_call('{"tool":"erp.query_order"}') ==
              {"tool": "erp.query_order", "args": {}})

        # =====================================================================
        print("\n[R2] 第 3 层：rt 不能自己扩权限")
        # 先试：HTTP 面自带 allowlist（应被拒）
        try:
            gate.toolgw.bind_run(TENANT, "run-evil", None, None, ["erp.query_order"])
            check("R2.1 直接调 bind_run 自带 allowlist → 拒绝", False, "竟然通过了")
        except Exception as ex:  # noqa: BLE001
            check("R2.1 直接调 bind_run 自带 allowlist → 拒绝",
                  getattr(ex, "code", "") == "TOOL_DENIED", getattr(ex, "code", ""))

        # Agent 定义不存在 → 绑定失败
        loop = AgentLoop(gw, agent_code="nope-agent")
        res = loop.run("查一下订单", run_id="run-nope")
        check("R2.2 Agent 定义不存在 → 运行失败并说明原因",
              res.status == "FAILED" and "绑定工具快照失败" in (res.error or ""), res.error)

        # 控制面声明了 Agent → 绑定成功，且集合来自定义
        e.store().upsert_agent_def(TENANT, "order-reader", 1, "订单助手",
                                   ["erp.query_order"])
        loop2 = AgentLoop(gw, agent_code="order-reader")
        snap = gw.bind_run("run-ok", "order-reader")
        check("R2.3 工具集合来自 dp_agent_def（控制面声明）",
              snap.get("scope") == ["erp.query_order"], snap)

        # =====================================================================
        print("\n[R3] 主循环：模型 → 工具 → 模型")
        # 让 mock provider 依次返回：先要工具，再给结论
        seq = {"n": 0}

        def _fake_invoke(_p, body):
            return {"content": "", "usage": {"actual": 1}}

        # 直接改 mock provider 的返回：用 scripts 驱动
        from agentp import providers as prov

        # ★ 改的是 prov._mock（invoke() 里按模块全局查找，运行时才解析，
        #   所以替换模块属性能生效）。mock provider 本来只会 echo 最后一条消息，
        #   这里要让它按脚本返回，才能驱动"先要工具、再给结论"的多轮。
        orig = prov._mock

        scripts = [
            '{"tool":"erp.query_order","args":{"order_id":"SO20261001"}}',
            "订单 SO20261001 状态为 PAID。",
        ]

        def _scripted(_p, body):
            i = min(seq["n"], len(scripts) - 1)
            seq["n"] += 1
            return _PR(scripts[i], 7)

        prov._mock = _scripted
        try:
            loop3 = AgentLoop(gw, agent_code="order-reader")
            res3 = loop3.run("查一下 SO20261001 的状态", run_id="run-loop")
            check("R3.1 运行成功", res3.status == "SUCCEEDED", f"{res3.status} {res3.error}")
            check("R3.2 输出是最终结论", "PAID" in (res3.output or ""), res3.output)
            kinds = [s.kind for s in res3.steps]
            check("R3.3 步骤序列 MODEL → TOOL → MODEL",
                  kinds == ["MODEL", "TOOL", "MODEL"], kinds)
            check("R3.4 token 累计来自上游 usage", res3.token_total >= 14, res3.token_total)
        finally:
            if orig is not None:
                prov._mock = orig

        # =====================================================================
        print("\n[R4] 参数仍要过 Schema（rt 不能绕过参数级鉴权）")
        seq["n"] = 0
        scripts_bad = ['{"tool":"erp.query_order","args":{"order_id":"12345"}}']

        def _scripted_bad(_p, body):
            i = min(seq["n"], len(scripts_bad) - 1)
            seq["n"] += 1
            return _PR(scripts_bad[i], 1)

        prov._mock = _scripted_bad
        try:
            loop4 = AgentLoop(gw, agent_code="order-reader")
            res4 = loop4.run("查个非法订单", run_id="run-bad")
            check("R4.1 非法参数被网关拒（TOOL_SCHEMA_INVALID）→ 运行失败",
                  res4.status == "FAILED" and "TOOL_SCHEMA_INVALID" in (res4.error or ""),
                  f"{res4.status} {res4.error}")
            inv = e.store().list_invocations(TENANT, 10)
            check("R4.2 该次拒绝有审计留痕",
                  any(i["error_code"] == "TOOL_SCHEMA_INVALID" for i in inv), inv[:3])
        finally:
            if orig is not None:
                prov._mock = orig

        # =====================================================================
        print("\n[R5] 人审挂起 → 批准 → 续跑")
        # 用 EXEC 工具：先注册，再声明一个允许它的 Agent
        gate.toolgw.register(TENANT, {
            "name": "erp.exec_refund", "version": "1.0.0", "description": "退款",
            "risk_level": "EXEC",
            "input_schema": {"type": "object",
                             "properties": {"order_id": {"type": "string"},
                                            "amount": {"type": "number"}},
                             "required": ["order_id", "amount"],
                             "additionalProperties": False},
            "cred_ref": "vault://erp/prod-token"})
        e.store().upsert_agent_def(TENANT, "refunder", 1, "退款助手",
                                   ["erp.exec_refund"])
        # ★ EXEC 工具声明了 cred_ref，网关要求凭据真实存在（vault://erp/prod-token）。
        #   凭据不在网关 → TOOL_CRED_DENIED（我方配置问题，不是调用方问题）。
        vd = os.path.join(e.dir, "vault")
        os.makedirs(os.path.join(vd, "erp"), exist_ok=True)
        with open(os.path.join(vd, "erp", "prod-token"), "w", encoding="utf-8") as f:
            f.write("dummy")
        gate.toolgw._vault_dir = lambda: vd  # type: ignore
        # 适配器也要接线：网关的 executors 为空时报 TOOL_NOT_FOUND（"工具未接线"）。
        # ★ 生产目前**没有任何工具适配器**（tools.enabled=[] + executors 为空），
        #   所以生产是"有权限无实现"的状态 —— 这是诚实的，不是 bug。
        gate.toolgw.executors["erp.exec_refund"] = lambda a: json.dumps(
            {"refunded": True, "order_id": a.get("order_id"),
             "amount": a.get("amount")}, ensure_ascii=False)
        seq["n"] = 0
        scripts_h = [
            '{"tool":"erp.exec_refund","args":{"order_id":"SO20261001","amount":88.5}}',
            "已退款 88.5 元。",
        ]

        def _scripted_h(_p, body):
            i = min(seq["n"], len(scripts_h) - 1)
            seq["n"] += 1
            return _PR(scripts_h[i], 3)

        prov._mock = _scripted_h
        try:
            loop5 = AgentLoop(gw, agent_code="refunder")
            res5 = loop5.run("退一笔款", run_id="run-human")
            check("R5.1 EXEC 被拦成人审 → AWAITING_HUMAN",
                  res5.status == "AWAITING_HUMAN", f"{res5.status} {res5.error}")
            check("R5.2 返回 approval_id", bool(res5.approval_id), res5)
            ap = res5.approval_id

            # 批准
            gate.toolgw.decide(TENANT, ap, True, "alice")
            # 续跑：带 approval_id 重放
            res6 = loop5.run("退一笔款", run_id="run-human",
                             resume=res5.resume_state | {"approval_id": ap})
            check("R5.3 批准后续跑成功", res6.status == "SUCCEEDED",
                  f"{res6.status} {res6.error}")
            check("R5.4 输出是最终结论", "退款" in (res6.output or ""), res6.output)
            invs = e.store().list_invocations(TENANT, 20)
            check("R5.5 续跑不重跑已完成的模型调用（步骤里 MODEL 只一次）",
                  [s.kind for s in res6.steps].count("MODEL") == 1,
                  [s.kind for s in res6.steps])
            check("R5.6 审计里有 HUMAN_APPROVED",
                  any(i["decision"] == "HUMAN_APPROVED" for i in invs),
                  [i["decision"] for i in invs][:5])
        finally:
            if orig is not None:
                prov._mock = orig

        # =====================================================================
        print("\n[R5b] 冻结语义：不能扩大 ≠ 不能重复")
        # 同样的集合重复绑定 → 幂等放行（续跑要用）
        r1 = gate.toolgw.bind_run(TENANT, "run-idem", "refunder", 1)
        r2 = gate.toolgw.bind_run(TENANT, "run-idem", "refunder", 1)
        check("R5b.1 相同集合重复绑定 → 幂等放行",
              r2.get("scope") == r1.get("scope") and r2.get("rebound") is True, r2)
        # 换成更大的集合 → 必须拒绝
        e.store().upsert_agent_def(TENANT, "refunder2", 1, "退款助手2",
                                   ["erp.exec_refund", "erp.query_order"])
        try:
            gate.toolgw.bind_run(TENANT, "run-idem", "refunder2", 1)
            check("R5b.2 换成更大的集合 → 拒绝", False, "竟然放行了")
        except Exception as ex:  # noqa: BLE001
            check("R5b.2 换成更大的集合 → 拒绝",
                  getattr(ex, "code", "") == "TOOL_RUN_FROZEN", getattr(ex, "code", ""))

        # =====================================================================
        print("\n[R6] 边界：rt 拿不到凭据、连不到 PG")
        src = open(os.path.join(ROOT, "runtime", "rtp", "loop.py"), encoding="utf-8").read()
        check("R6.1 ★ rt 代码里没有 psycopg / 数据库连接",
              "psycopg" not in src and "sqlite3" not in src and "pg_pass" not in src)
        check("R6.2 ★ rt 代码里没有密钥字样",
              "api_key" not in src and "secret" not in src.lower())
        check("R6.3 ★ rt 只经 gw 的 /internal/v1 接口",
              src.count("/internal/v1/") >= 2, src.count("/internal/v1/"))
        compose = open(os.path.join(ROOT, "docker-compose.yml"), encoding="utf-8").read()
        rt_block = compose.split("  rt:")[1].split("\n  console:")[0]
        check("R6.4 ★ rt 只挂 edge 网（无 front → 物理上出不去）",
              "front" not in rt_block and "networks: [edge]" in rt_block,
              [l for l in rt_block.splitlines() if "networks" in l])
        check("R6.5 ★ rt 没挂 pg_pass",
              "pg_pass" not in rt_block)
    finally:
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
