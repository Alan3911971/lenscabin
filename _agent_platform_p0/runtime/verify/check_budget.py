#!/usr/bin/env python3
"""rt 预算熔断自测（FakeGateway，不启网关、不连外网）。

跑法（在 _agent_platform_p0 目录下）：
    python runtime/verify/check_budget.py

为什么要独立这一份、而不是塞进 e2e_rt.py：
  e2e_rt 要起真实网关 + mock provider，为了测"预算"付出整套 HTTP 栈的启动成本，
  而且预算失败会混在链路失败里看不清。这里把 chat/invoke_tool 换成脚本，
  能把「第几轮、花了多少、为什么停」精确断言到数字。
  两者互补：**本文件证明熔断逻辑对；e2e_rt 证明接上真网关后没坏。**

覆盖的判据（含失败场景，不只测 happy path）：
  B1 正常任务不误杀，且 token_total 与预算账一致
  B2 token 超限 → FAILED + [BUDGET]，且**已产出的结论不丢**
  B3 token 超限发生在"工具调用轮" → 不把 JSON 当成结论输出
  B4 墙钟为 0 → 第一轮入口就停，**一次模型调用都不发起**（钱不白花）
  B5 续跑接上已用量 → 预算不重置，一次调用都不发起
  B6 工具很慢也计墙钟（不能只算模型时间）
  B7 budget 快照字段齐全（可观测）
  B8 三重熔断里的第一重（max_turns）行为没被改动
  B9 rt 的硬边界没被破坏（源码无 secret / 无 psycopg，e2e R6 不退化）
"""

from __future__ import annotations

import os
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))          # _agent_platform_p0
sys.path.insert(0, os.path.join(ROOT, "runtime"))

from rtp.loop import AgentLoop, RunBudget  # noqa: E402

TOOL_JSON = '{"tool":"erp.query_order","args":{"order_id":"SO20261001"}}'
FINAL = "订单 SO20261001 状态为 PAID。"

RESULTS: list[tuple[str, bool, str]] = []


def check(name: str, cond: bool, detail: object = "") -> None:
    RESULTS.append((name, bool(cond), str(detail)))
    print(("  PASS  " if cond else "  FAIL  ") + name + ("" if cond else f"   <- {detail}"))


class FakeGateway:
    """只实现 AgentLoop 用到的那三个方法。

    ★ script 里每项是 (content, actual_tokens)：actual 才是计费口径，
      这里刻意用 actual 驱动预算，模拟"上游报多少就扣多少"。
    """

    def __init__(self, script=None, tool_result="订单状态 PAID",
                 delay_model: float = 0.0, delay_tool: float = 0.0):
        self.script = list(script or [])
        self.tool_result = tool_result
        self.delay_model = delay_model
        self.delay_tool = delay_tool
        self.chat_calls = 0
        self.tool_calls = 0

    def bind_run(self, run_id, agent_code, agent_version=None):
        return {"scope": ["erp.query_order"], "run_id": run_id}

    def chat(self, request_id, run_id, body):
        if self.delay_model:
            time.sleep(self.delay_model)
        if not self.script:
            return {"content": "", "usage": {"actual": 0}, "model": "fake"}
        i = min(self.chat_calls, len(self.script) - 1)
        self.chat_calls += 1
        content, actual = self.script[i]
        return {"content": content, "usage": {"actual": actual}, "model": "fake"}

    def invoke_tool(self, tool, args, run_id, turn_id, approval_id=None):
        if self.delay_tool:
            time.sleep(self.delay_tool)
        self.tool_calls += 1
        return {"result": self.tool_result}


def main() -> int:
    print("=" * 62)
    print("rt 预算熔断自测（per-run token 预算 + 墙钟）")
    print("=" * 62)

    # ---------------------------------------------------------------- B1
    print("\n[B1] 正常任务：不误杀，账要对得上")
    gw = FakeGateway([(TOOL_JSON, 7), (FINAL, 7)])
    r = AgentLoop(gw, agent_code="a").run("查订单", run_id="r1")
    check("B1.1 两轮跑完 SUCCEEDED", r.status == "SUCCEEDED", f"{r.status} {r.error}")
    check("B1.2 输出是最终结论", r.output == FINAL, r.output)
    check("B1.3 token_total = 14", r.token_total == 14, r.token_total)
    check("B1.4 预算账与实际消耗一致（没有各算一套）",
          r.budget.get("used_tokens") == r.token_total == 14, r.budget)
    check("B1.5 未触发熔断时 error 为空", not r.error, r.error)

    # ---------------------------------------------------------------- B2
    print("\n[B2] token 超限（第 2 轮越过 10）")
    gw = FakeGateway([(TOOL_JSON, 7), (FINAL, 7)])
    r = AgentLoop(gw, agent_code="a", max_tokens_per_run=10).run("查订单", run_id="r2")
    check("B2.1 状态 FAILED（绝不静默成功）", r.status == "FAILED", r.status)
    check("B2.2 error 带 [BUDGET] 前缀", (r.error or "").startswith("[BUDGET]"), r.error)
    check("B2.3 说明是 TOKENS 超限", "TOKENS" in (r.error or ""), r.error)
    check("B2.4 token_total 是真实已用 14（不是上限 10）",
          r.token_total == 14, r.token_total)
    check("B2.5 已经产出的结论不丢", r.output == FINAL, r.output)
    check("B2.6 快照记下实耗", r.budget.get("used_tokens") == 14, r.budget)

    # ---------------------------------------------------------------- B3
    print("\n[B3] 超限发生在工具调用轮：不能把 JSON 当结论交出去")
    gw = FakeGateway([(TOOL_JSON, 999)])
    r = AgentLoop(gw, agent_code="a", max_tokens_per_run=10).run("查订单", run_id="r3")
    check("B3.1 状态 FAILED", r.status == "FAILED", r.status)
    check("B3.2 output 为空（工具调用 JSON 不是结论）", r.output == "", repr(r.output))
    check("B3.3 一次工具都没执行（模型输出被判定超限后立即停）",
          gw.tool_calls == 0, gw.tool_calls)

    # ---------------------------------------------------------------- B4
    print("\n[B4] 墙钟为 0：入口即停，一次模型调用都不发起")
    gw = FakeGateway([(FINAL, 1)])
    r = AgentLoop(gw, agent_code="a", max_seconds_per_run=0).run("查订单", run_id="r4")
    check("B4.1 状态 FAILED", r.status == "FAILED", r.status)
    check("B4.2 说明是 SECONDS 超限", "SECONDS" in (r.error or ""), r.error)
    check("B4.3 没有发起任何模型调用（钱不白花）", gw.chat_calls == 0, gw.chat_calls)

    # ---------------------------------------------------------------- B5
    print("\n[B5] 续跑：预算接上已用量，不重置")
    gw = FakeGateway([(FINAL, 5)])
    resume = {"messages": [{"role": "user", "content": "查订单"}],
              "turn": 1, "token_total": 100,
              "tool": "erp.query_order", "args": {"order_id": "SO20261001"}}
    r = AgentLoop(gw, agent_code="a", max_tokens_per_run=50).run(
        "查订单", run_id="r5", resume=resume)
    check("B5.1 挂起前已用 100 > 上限 50 → 立即 FAILED", r.status == "FAILED", r.status)
    check("B5.2 说明是 TOKENS 超限", "TOKENS" in (r.error or ""), r.error)
    check("B5.3 续跑没有再调模型", gw.chat_calls == 0, gw.chat_calls)
    check("B5.4 也没有重放工具（先判预算再干活）", gw.tool_calls == 0, gw.tool_calls)
    check("B5.5 实耗沿用挂起时的 100", r.token_total == 100, r.token_total)

    # ---------------------------------------------------------------- B6
    print("\n[B6] 工具慢也算墙钟（不能只算模型时间）")
    gw = FakeGateway([(TOOL_JSON, 1), (FINAL, 1)], delay_tool=0.25)
    r = AgentLoop(gw, agent_code="a", max_seconds_per_run=0.1).run("查订单", run_id="r6")
    check("B6.1 工具执行超墙钟 → FAILED", r.status == "FAILED", r.status)
    check("B6.2 说明是 SECONDS 超限", "SECONDS" in (r.error or ""), r.error)
    check("B6.3 轨迹里那次工具是 OK（真跑成功了，不许伪造失败）",
          [s.kind + ":" + s.status for s in r.steps] == ["MODEL:OK", "TOOL:OK"],
          [s.kind + ":" + s.status for s in r.steps])

    # ---------------------------------------------------------------- B7
    print("\n[B7] 快照字段齐全（事后能判断该调预算还是调任务）")
    keys = set((r.budget or {}).keys())
    check("B7.1 四个字段都在",
          keys == {"max_tokens", "used_tokens", "max_seconds", "elapsed_ms"}, keys)
    check("B7.2 elapsed_ms 是正数", (r.budget or {}).get("elapsed_ms", 0) > 0, r.budget)

    # ---------------------------------------------------------------- B8
    print("\n[B8] 第一重熔断（max_turns）没被改动")
    gw = FakeGateway([(TOOL_JSON, 1)])          # 永远要工具，永不收敛
    r = AgentLoop(gw, agent_code="a", max_turns=3).run("查订单", run_id="r8")
    check("B8.1 三轮后停在最大回合数", r.status == "FAILED"
          and "超过最大回合数" in (r.error or ""), r.error)
    check("B8.2 快照仍在（超轮数也要能看见花了多少）", bool(r.budget), r.budget)

    # ---------------------------------------------------------------- B9
    print("\n[B9] rt 硬边界没被破坏（e2e_rt R6 不退化）")
    src = open(os.path.join(ROOT, "runtime", "rtp", "loop.py"), encoding="utf-8").read()
    check("B9.1 源码仍无 psycopg / sqlite3", "psycopg" not in src and "sqlite3" not in src)
    check("B9.2 源码仍无 secret 字样", "secret" not in src.lower())
    check("B9.3 仍只经网关 /internal/v1 说话", src.count("/internal/v1/") >= 2,
          src.count("/internal/v1/"))
    check("B9.4 默认值与平台口径一致（70000 / 180s）",
          RunBudget().max_tokens == 70_000 and RunBudget().max_seconds == 180.0,
          (RunBudget().max_tokens, RunBudget().max_seconds))

    passed = sum(1 for _, ok, _ in RESULTS if ok)
    failed = [(n, d) for n, ok, d in RESULTS if not ok]
    print("\n" + "=" * 62)
    print(f"结果：{passed} 通过 / {len(failed)} 失败（共 {len(RESULTS)}）")
    for n, d in failed:
        print(f"  失败项：{n}   <- {d}")
    print("=" * 62)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
