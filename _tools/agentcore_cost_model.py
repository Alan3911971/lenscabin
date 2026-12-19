# -*- coding: utf-8 -*-
"""
数字员工引擎（agentcore）单 run 成本静态模型 —— 不连生产、不查库，纯从源码常量推算。

为什么需要它：生产基线 SQL 在本会话拿不到（宿主安全层拦 SSH/凭据，浏览器被自签证书挡），
而「一次任务多少钱」不能一直悬着。本模型用代码里写死的常量 + 真实 prompt 文本推算，
等真实数据到位后用 _tools/agentcore_cost_baseline.sql 的结果校准即可。

用法：  python _tools/agentcore_cost_model.py
输出：  每 profile 的每轮输入/输出累计 token、成本，以及「预算记账值 vs 真实花费」的脱钩倍数。
"""
import io
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
BASE = os.path.join(ROOT, "mod-saas-core", "src", "main", "java", "com",
                    "lenscabin", "saas", "agentcore")
ENGINE = os.path.join(BASE, "AgentEngine.java")
SERVICE = os.path.join(BASE, "DigitalEmployeeService.java")
TOOLS_DIR = os.path.join(BASE, "tools")

# ── 引擎里写死的常量（AgentEngine.java / AgentBudget.java，2026-10-30 核实）──
PER_TURN_MAX_TOKENS = 1800      # 单轮输出上限
OBSERVATION_MAX_CHARS = 2000    # 工具结果截断字符数
REAL_MAX_TURNS = 4              # DigitalEmployeeService 实际：new AgentBudget(4, 150s, 30000)
REAL_TIMEOUT_MS = 150_000
BUDGET_MAX_TOKENS = 30_000      # AgentBudget.DEFAULT_MAX_TOKENS
TURN_INTERVAL_MS = 2500         # 轮间休眠

PRICE_PER_TOKEN = 0.0001        # quota.model.price 默认 0.0001 元/token

# 各 profile 实际装配的工具（DigitalEmployeeService.toolsFor）
PROFILE_TOOLS = {
    "MARKETING": ["SegmentAudienceTool", "DraftCampaignTool"],
    "OPERATIONS": ["SalesQueryTool", "InventoryQueryTool",
                   "MemberQueryTool", "CouponQueryTool"],
}


def _read(path):
    with io.open(path, encoding="utf-8", errors="ignore") as f:
        return f.read()


def _method_body(src, signature):
    i = src.find(signature)
    if i < 0:
        return ""
    j = src.find("{", i)
    if j < 0:
        return ""
    depth, k = 0, j
    while k < len(src):
        if src[k] == "{":
            depth += 1
        elif src[k] == "}":
            depth -= 1
            if depth == 0:
                return src[j + 1:k]
        k += 1
    return ""


def _branch(body, start_marker, end_markers):
    """取 switch 里某个 case 到下一个 case 之间的片段。"""
    i = body.find(start_marker)
    if i < 0:
        return ""
    seg = body[i:]
    cut = len(seg)
    for m in end_markers:
        j = seg.find(m, 1)
        if j > 0:
            cut = min(cut, j)
    return seg[:cut]


def _literal_chars(s):
    total = 0
    for m in re.finditer(r'"((?:[^"\\]|\\.)*)"', s, re.S):
        raw = m.group(1)
        raw = raw.replace("\\n", "\n").replace('\\"', '"').replace("\\\\", "\\")
        total += len(raw)
    return total


def main():
    if not os.path.isfile(ENGINE):
        print("找不到 AgentEngine.java: %s" % ENGINE)
        return 1
    src = _read(ENGINE)
    svc = _read(SERVICE) if os.path.isfile(SERVICE) else ""

    # ── 1. system prompt 模板（不含工具清单行、不含 systemExtra）──
    sys_body = _method_body(src, "private String buildSystemPrompt")
    sys_tpl_chars = _literal_chars(sys_body)
    tool_line_tpl = _literal_chars(
        sys_body[sys_body.find("for (AgentTool t : tools)"):]) \
        if "for (AgentTool t : tools)" in sys_body else 40

    # ── 2. 各工具的 name/description/argsExample ──
    tool_chars = {}
    if os.path.isdir(TOOLS_DIR):
        for fn in sorted(os.listdir(TOOLS_DIR)):
            if not fn.endswith(".java"):
                continue
            t = _read(os.path.join(TOOLS_DIR, fn))
            desc = _literal_chars(_method_body(t, "public String description()"))
            ex = _literal_chars(_method_body(t, "public String argsExample()"))
            nm = _literal_chars(_method_body(t, "public String name()"))
            tool_chars[fn[:-5]] = nm + desc + ex + tool_line_tpl

    # ── 3. systemExtra（人设 prompt，各 profile 不同，每轮重发）──
    extra_body = _method_body(svc, "private String systemExtraFor")
    profile_extra = {}
    for p in PROFILE_TOOLS:
        seg = _branch(extra_body, "case %s:" % p, ["case ", "default:"])
        profile_extra[p] = _literal_chars(seg)

    # ── 4. few-shot ──
    fs_body = _method_body(src, "private void seedFewShot")
    fs_default = _literal_chars(fs_body) \
        - _literal_chars(fs_body[fs_body.find("seedMarketingFewShot"):]
                         if "seedMarketingFewShot" in fs_body else "")
    fs_marketing = _literal_chars(_method_body(src, "private void seedMarketingFewShot"))

    goal_chars = 30
    obsv_chars = 1200            # 典型工具返回（多数查表类远小于 2000 上限）

    print("=" * 80)
    print("数字员工引擎 单 run 成本静态模型（源码常量 + 真实 prompt 推算，非生产实测）")
    print("=" * 80)
    print("引擎常量：PER_TURN_MAX_TOKENS=%d  OBSERVATION_MAX_CHARS=%d  TURN_INTERVAL_MS=%d"
          % (PER_TURN_MAX_TOKENS, OBSERVATION_MAX_CHARS, TURN_INTERVAL_MS))
    print("实际预算：new AgentBudget(%d 轮, %d ms, %d token)  ← DigitalEmployeeService:193"
          % (REAL_MAX_TURNS, REAL_TIMEOUT_MS, BUDGET_MAX_TOKENS))
    print()
    print("system 模板：%d 字符" % sys_tpl_chars)
    print("few-shot：DEFAULT %d 字符 / MARKETING %d 字符" % (fs_default, fs_marketing))
    print()

    def run_cost(profile, n_turns, reasoning_mult=1.0, reply_ratio=0.6):
        names = PROFILE_TOOLS[profile]
        tool_block = sum(tool_chars.get(n, 120) for n in names)
        sys_tokens = sys_tpl_chars + tool_block + profile_extra.get(profile, 0)
        fs_tokens = fs_marketing if profile == "MARKETING" else fs_default
        hist, total_in, total_out, rows = [], 0, 0, []
        for turn in range(1, n_turns + 1):
            reply_out = int(PER_TURN_MAX_TOKENS * reply_ratio)
            inp = sys_tokens + fs_tokens + sum(hist) + goal_chars
            if turn >= max(2, REAL_MAX_TURNS - 1):
                inp += 60                      # 【必须收尾】提示
            total_in += inp
            total_out += reply_out
            rows.append((turn, inp, reply_out, total_in + total_out))
            hist.append(reply_out)
            hist.append(obsv_chars)
        thinking = int(total_out * (reasoning_mult - 1.0))
        return rows, total_in, total_out, thinking, total_in + total_out + thinking

    for profile in ["MARKETING", "OPERATIONS"]:
        names = PROFILE_TOOLS[profile]
        tool_block = sum(tool_chars.get(n, 120) for n in names)
        print("-" * 80)
        print("【%s】工具 %d 个：%s" % (profile, len(names), "、".join(names)))
        print("  system = 模板 %d + 工具清单 %d + 人设 %d = %d 字符/轮（每轮全量重发）"
              % (sys_tpl_chars, tool_block, profile_extra.get(profile, 0),
                 sys_tpl_chars + tool_block + profile_extra.get(profile, 0)))
        for label, mult in [("非推理模型", 1.0), ("推理模型(thinking=输出×3)", 4.0)]:
            rows, tin, tout, th, total = run_cost(profile, REAL_MAX_TURNS, mult)
            print("  ── %s" % label)
            print("     轮次   本轮输入   本轮输出      累计")
            for turn, inp, out, cum in rows:
                print("      %2d   %8d   %8d   %9d" % (turn, inp, out, cum))
            billed = sum(int(PER_TURN_MAX_TOKENS * 0.6 * 2 / 4) for _ in rows)
            print("     合计 输入 %d + 输出 %d + thinking %d = %d token ≈ ¥%.2f"
                  % (tin, tout, th, total, total * PRICE_PER_TOKEN))
            print("     ★ 引擎预算记账值(budget.charge=reply.length()/4) ≈ %d，"
                  "仅真实花费的 %.0f%%" % (billed, 100.0 * billed / max(total, 1)))
            print("     → 账本记到上限 %d 时，实际已放行 ¥%.2f（熔断形同虚设）"
                  % (BUDGET_MAX_TOKENS,
                     total * PRICE_PER_TOKEN * BUDGET_MAX_TOKENS / max(billed, 1)))
        print()

    print("=" * 80)
    print("口径说明：")
    print("1. 下限估算：工具返回按 %d 字符、输出按上限 %d%% 估。真实值只会更高。" % (obsv_chars, 60))
    print("2. 校准方式：_tools/agentcore_cost_baseline.sql → lc_quota_consumption.model_tokens")
    print("   （它落的是上游真实 usage = prompt+completion+reasoning，可直接对照）。")
    print("3. 脱钩根因：AgentEngine:164  budget.charge(reply.length()/4)，")
    print("   不含输入、不含历史累积、不含 reasoning → 30k 的预算实际放行几十元。")
    print("4. 人设 prompt（systemExtra）每轮全量重发，是固定成本，压缩它对降本最直接。")
    print("=" * 80)
    return 0


if __name__ == "__main__":
    sys.exit(main())
