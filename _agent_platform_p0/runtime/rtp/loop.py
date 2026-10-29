"""Agent Loop 运行时（rt）。

它是什么：一个**只会通过网关说话的** Agent 运行时。
它做什么：把「用户任务 → 模型 → 可能调工具 → 模型 → 结论」这条链路跑起来。

★ 三条不可让步的边界（这是 rt 存在的全部理由）：
  1. **rt 永远拿不到第三方凭据**。它只知道 gw 的地址；凭据在网关的 vault 区，
     网关只给它"一次性调用句柄"。rt 的代码里没有、也不该有任何密钥。
  2. **rt 不能直连外部**。compose 里它只挂 `edge`（internal）网，
     没有 data（到不了 PG）、没有 front（到不了外网）。
     它能到达的只有 gw —— 而 gw 的出网要过 config 层白名单。
  3. **rt 不能自己扩权限**。工具集合来自控制面声明的 `dp_agent_def.tool_allowlist`，
     运行时只能在快照内调用（网关第 3 层）。
     ★ 这一条是本轮刚补上的：之前 `POST /internal/v1/tool/run` 允许调用方自带
     allowlist，等于让运行时给自己开权限。

**为什么还要一个 rt（而不是直接调 gw）**：
模型要调工具，就得有人把"模型输出 → 结构化工具调用 → 网关调用 → 结果回灌模型"
这段循环跑起来。这段循环里要处理人审挂起、回合切换、错误重试 ——
这些逻辑放在运行时侧，网关侧就只管"一次调用该不该放行"。

技术选型：标准库，零第三方依赖（与 gw/console 同一取向）。
"""

from __future__ import annotations

import json
import os
import time
import urllib.error
import urllib.request
import uuid
from dataclasses import dataclass, field


class GatewayError(Exception):
    def __init__(self, status: int, code: str, message: str, detail: dict | None = None):
        self.status = status
        self.code = code
        self.message = message
        self.detail = detail or {}
        super().__init__(f"{status} {code}: {message}")


class BudgetExceeded(Exception):
    """本 run 的预算/墙钟被打穿。

    ★ 单独一个异常类型，不要复用 GatewayError：前者是"上游说不"，后者是"我们自己说不"，
      调用方和日志要能一眼分开。混在一起会让"网关故障"和"任务太贵"看起来一样。
    """

    def __init__(self, kind: str, used: int, limit: int):
        self.kind = kind            # TOKENS | SECONDS
        self.used = used
        self.limit = limit
        super().__init__(f"{kind} 超限 {used} > {limit}")


@dataclass
class RunBudget:
    """一次 run 的预算账本 —— 三重熔断里原先缺的那两重。

    ★ 为什么必须按 run 累计，而不是给单次调用设上限：
      agent 每轮都把完整 messages 重发一遍，第 5 轮的输入 token 可能是第 1 轮的 5 倍。
      **任何"单次上限"都看不见总成本**：单次看着都很便宜，加起来才是账单。
      实测一次 4 轮任务约 2.8 万 token，带推理模型的隐藏 token 会翻倍到 5~6 万。

    ★ 为什么扣 `actual` 而不是 `est`：
      `est` 只是网关的预扣上限，真正计费的是上游 usage 报的实际值。
      推理模型的 `reasoning_tokens` 只出现在 actual 里（坑 104），拿 est 记账
      等于假装看不见最贵的那部分。

    ★ 墙钟为什么从本次 run 开始算、token 却要跨续跑延续：
      人审挂起可能要等几十分钟（approval_ttl_s=900），那段时间不是 agent 在干活，
      算进墙钟会把"等了半小时"误判成"跑得太久"。但 token 是真的花掉了，
      续跑必须接着上一次的已用量继续算，否则每挂起一次就等于重置一次预算。
    """

    max_tokens: int = 70_000
    max_seconds: float = 180.0
    used_tokens: int = 0
    started_at: float = field(default_factory=time.monotonic)

    def restore(self, used_tokens: int) -> None:
        """续跑：接上上一段已经花掉的量。"""
        self.used_tokens = max(0, int(used_tokens or 0))

    def elapsed(self) -> float:
        # ★ monotonic 而不是 time.time()：后者会被系统时钟调整（NTP 回拨）影响，
        #   回拨一次就可能让"已经超时"变成"还有富余"。
        return time.monotonic() - self.started_at

    def charge(self, usage: dict) -> int:
        """记一次模型调用的账，并立刻判定。返回本 run 累计已用。"""
        self.used_tokens += int((usage or {}).get("actual") or (usage or {}).get("est") or 0)
        self.check()
        return self.used_tokens

    def check(self) -> None:
        """纯判定，不累加。每轮入口和每次消耗后都该调一次。"""
        if self.used_tokens > self.max_tokens:
            raise BudgetExceeded("TOKENS", self.used_tokens, self.max_tokens)
        if self.elapsed() > self.max_seconds:
            raise BudgetExceeded("SECONDS", int(self.elapsed()), int(self.max_seconds))

    def snapshot(self) -> dict:
        """给 RunResult / 日志用的可观测快照。★ 超限时必须有它，
        否则事后只能看到一句 FAILED，看不出是"花了多少才停的"。"""
        return {"max_tokens": self.max_tokens,
                "used_tokens": self.used_tokens,
                "max_seconds": int(self.max_seconds),
                "elapsed_ms": int(self.elapsed() * 1000)}


class GatewayClient:
    """rt → gw 的唯一通道。★ 显式禁用代理（同 console 的理由，见坑 #68）。"""

    def __init__(self, base: str, tenant: str, timeout: float = 120.0):
        self.base = base.rstrip("/")
        self.tenant = tenant
        self.timeout = timeout
        self._opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

    def chat(self, request_id: str, run_id: str, body: dict) -> dict:
        return self._call("POST", "/internal/v1/chat",
                          {"X-Request-Id": request_id, "X-Agent-Run": run_id}, body)

    def bind_run(self, run_id: str, agent_code: str, agent_version: int | None = None) -> dict:
        b = {"run_id": run_id, "agent_code": agent_code}
        if agent_version is not None:
            b["agent_version"] = int(agent_version)
        return self._call("POST", "/internal/v1/tool/run", {}, b)

    def invoke_tool(self, tool: str, args: dict, run_id: str, turn_id: str,
                    approval_id: str | None = None) -> dict:
        body = {"args": args}
        if approval_id:
            body["approval_id"] = approval_id
        return self._call("POST", f"/internal/v1/tools/{tool}/invoke",
                          {"X-Agent-Run": run_id, "X-Turn-Id": turn_id}, body)

    def _call(self, method: str, path: str, headers: dict, body: dict | None = None) -> dict:
        h = {"Content-Type": "application/json", "X-Tenant": self.tenant}
        h.update(headers)
        data = json.dumps(body).encode("utf-8") if body is not None else None
        req = urllib.request.Request(self.base + path, data=data, method=method, headers=h)
        try:
            with self._opener.open(req, timeout=self.timeout) as r:
                raw = r.read()
                return json.loads(raw) if raw else {}
        except urllib.error.HTTPError as e:
            raw = e.read()
            try:
                obj = json.loads(raw)
            except Exception:  # noqa: BLE001
                raise GatewayError(e.code, "UNKNOWN", raw[:200].decode("utf-8", "replace")) from e
            raise GatewayError(e.code, obj.get("code", "UNKNOWN"),
                               obj.get("message", ""), obj.get("detail")) from e
        except Exception as e:  # noqa: BLE001
            raise GatewayError(0, "GATEWAY_UNREACHABLE",
                               f"无法连接网关 {self.base}: {type(e).__name__}: {e}") from e


@dataclass
class Step:
    seq: int
    kind: str            # MODEL | TOOL | HUMAN
    ref: str
    status: str          # OK | ERROR | DENIED | PENDING
    latency_ms: int = 0
    detail: dict = field(default_factory=dict)


@dataclass
class RunResult:
    run_id: str
    status: str                 # SUCCEEDED | FAILED | AWAITING_HUMAN
    output: str = ""
    steps: list = field(default_factory=list)
    approval_id: str | None = None
    approval_tool: str | None = None
    error: str | None = None
    token_total: int = 0
    # ★ 续跑需要的状态：挂起时的会话与回合位置。
    #   没有它，续跑就只能从头重跑 —— 而从头重跑会撞上网关的
    #   DUPLICATE_REQUEST（同一个 request_id 禁止重试），续跑链直接断掉。
    #   带状态续跑才是"接着上次往下走"。
    resume_state: dict = field(default_factory=dict)
    # ★ 本 run 的预算实况（max_tokens / used_tokens / max_seconds / elapsed_ms）。
    #   超限返回时它一定有值 —— 只报一句 FAILED 看不出"花了多少才停的"。
    budget: dict = field(default_factory=dict)


class AgentLoop:
    """一次 Agent 运行。

    流程：
      1. bind_run：让网关冻结本次运行的工具快照（第 3 层）
      2. 循环：调模型 → 模型要调工具则调工具 → 结果回灌 → 再调模型
      3. 遇到人审：挂起（AWAITING_HUMAN），把 approval_id **和会话状态**交出去，不执行
      4. resume：带着 approval_id + 会话状态**从挂起点继续**，不重跑已完成的模型调用

    ★ 回合（turn）的意义：网关的链式防护要求"同一回合内工具结果不得直接触发
      下一次调用"。rt 每一次工具调用都用**新的 turn_id**，
      这正是规范 03 §7.4 说的"回到运行时由策略重新裁决"。
    """

    def __init__(self, gw: GatewayClient, agent_code: str, agent_version: int | None = None,
                 agent_type: str = "DEFAULT", source: str = "API",
                 max_turns: int = 6, model_max_tokens: int = 512,
                 max_tokens_per_run: int = 70_000, max_seconds_per_run: float = 180.0):
        self.gw = gw
        self.agent_code = agent_code
        self.agent_version = agent_version
        self.agent_type = agent_type
        self.source = source
        self.max_turns = max_turns
        self.model_max_tokens = model_max_tokens
        # ★ 三重熔断：轮数（max_turns）+ token 预算 + 墙钟。缺一不算有熔断。
        #   默认 7 万 token / 180s 的取法：4 轮实测 2.8 万、带推理 token 5~6 万，
        #   留一点余量避免误杀正常任务 —— 它的职责是**拦住事故**（死循环/上下文失控），
        #   不是替你做降本；要更紧就用 AP_MAX_TOKENS_PER_RUN 往下调。
        self.max_tokens_per_run = int(max_tokens_per_run)
        self.max_seconds_per_run = float(max_seconds_per_run)

    # ------------------------------------------------------------ 主流程
    def run(self, task: str, run_id: str | None = None,
            resume: dict | None = None) -> RunResult:
        run_id = run_id or ("run-" + uuid.uuid4().hex[:16])
        steps: list[Step] = []
        token_total = 0
        # ★ 预算在这里创建，不是每轮创建 —— 按 run 累计才有意义。
        budget = RunBudget(max_tokens=self.max_tokens_per_run,
                           max_seconds=self.max_seconds_per_run)

        # 第 3 层：先让网关冻结本次工具快照
        try:
            snap = self.gw.bind_run(run_id, self.agent_code, self.agent_version)
        except GatewayError as e:
            return RunResult(run_id, "FAILED", error=f"绑定工具快照失败：{e.message}",
                             steps=steps)

        # ---- 续跑：从挂起点接着走，不重跑已完成的模型调用 ----
        resume = resume or {}
        if resume.get("messages"):
            messages = list(resume["messages"])
            turn = int(resume.get("turn") or 0)
            token_total = int(resume.get("token_total") or 0)
            # ★ 续跑不重置 token 预算：人审等待期间花的 token 是真花掉的。
            #   不接上的话，"挂起 → 续跑"每循环一次就白送一份预算。
            budget.restore(token_total)
            pending_call = {"tool": resume.get("tool"), "args": resume.get("args") or {}}
            approval_id = resume.get("approval_id")
        else:
            messages = [{"role": "user", "content": task}]
            turn = 0
            pending_call = None
            approval_id = None

        while turn < self.max_turns:
            # ★ 每轮入口先看墙钟：上一轮的工具调用可能刚吃掉几十秒，
            #   这时候再发起一次模型调用，大概率拿不到结果、钱还照花。
            try:
                budget.check()
            except BudgetExceeded as e:
                return self._budget_result(run_id, steps, e, budget)
            turn += 1
            content = ""

            if pending_call is not None:
                # 续跑：不再调模型，直接重放那次被挂起的工具调用
                call = pending_call
                pending_call = None
            else:
                # ---- 模型 ----
                t0 = time.time()
                try:
                    out = self.gw.chat(f"{run_id}-m{turn}", run_id, {
                        "agent_type": self.agent_type, "source": self.source,
                        "messages": messages, "max_tokens": self.model_max_tokens})
                except GatewayError as e:
                    steps.append(Step(turn, "MODEL", "", "ERROR",
                                      int((time.time() - t0) * 1000), {"code": e.code}))
                    return RunResult(run_id, "FAILED", steps=steps, error=e.message,
                                     token_total=token_total)
                usage = out.get("usage") or {}
                content = (out.get("content") or "")
                steps.append(Step(turn, "MODEL", out.get("model") or "", "OK",
                                  int((time.time() - t0) * 1000)))
                # ★ 先记 step 再判预算：这次调用确实成功了、钱也确实花了。
                #   轨迹要如实反映"花完这笔之后才被告知超限"，不能伪造失败。
                try:
                    token_total = budget.charge(usage)
                except BudgetExceeded as e:
                    # 已经拿到实质回答就带出来，别让人花了钱只看到一句"超预算"。
                    # 若这一轮本来是工具调用（JSON），它不算结论，不给。
                    partial = content if _parse_tool_call(content) is None else ""
                    return self._budget_result(run_id, steps, e, budget, output=partial)

                # ---- 模型要调工具吗 ----
                call = _parse_tool_call(content)
                if call is None:
                    return RunResult(run_id, "SUCCEEDED", output=content, steps=steps,
                                     token_total=token_total, budget=budget.snapshot())

            tool, args = call["tool"], call["args"]
            # ★ 每一次工具调用都用新的 turn_id —— 这是"回到运行时重新裁决"的落点。
            turn_id = f"{run_id}-t{turn}"

            t1 = time.time()
            try:
                res = self.gw.invoke_tool(tool, args, run_id, turn_id, approval_id)
            except GatewayError as e:
                if e.code == "TOOL_NEED_HUMAN":
                    # ★ 人审：挂起，不执行，也不重试。
                    ap = (e.detail or {}).get("approval_id")
                    steps.append(Step(turn, "HUMAN", ap or "", "PENDING", 0,
                                      {"tool": tool}))
                    return RunResult(
                        run_id, "AWAITING_HUMAN", steps=steps,
                        approval_id=ap, approval_tool=tool,
                        token_total=token_total,
                        resume_state={"messages": messages, "turn": turn,
                                      "tool": tool, "args": args,
                                      "token_total": token_total})
                steps.append(Step(turn, "TOOL", tool, "DENIED",
                                  int((time.time() - t1) * 1000),
                                  {"code": e.code, "message": e.message}))
                return RunResult(run_id, "FAILED", steps=steps, error=f"{e.code}: {e.message}",
                                 token_total=token_total)
            approval_id = None

            steps.append(Step(turn, "TOOL", tool, "OK", int((time.time() - t1) * 1000)))
            # ★ 工具也可能很慢（一次外部查询几十秒）。花在执行上的时间同样计墙钟，
            #   不能只算模型时间 —— 否则"6 轮工具慢"照样能把一次 run 拖到几分钟。
            try:
                budget.check()
            except BudgetExceeded as e:
                return self._budget_result(run_id, steps, e, budget)
            # 结果回灌：★ 网关已经把结果包成 <tool_result trust="external">，
            #   它是不可信输入，必须以 user 角色回灌，绝不能进 system 通道。
            if content:
                messages.append({"role": "assistant", "content": content})
            messages.append({"role": "user",
                             "content": res.get("result") or "(工具无返回)"})

        return RunResult(run_id, "FAILED", steps=steps,
                         error=f"超过最大回合数 {self.max_turns}", token_total=token_total,
                         budget=budget.snapshot())

    # ------------------------------------------------------------ 熔断出口
    @staticmethod
    def _budget_result(run_id: str, steps: list, exc: BudgetExceeded,
                       budget: RunBudget, output: str = "") -> RunResult:
        """预算打穿时的统一返回。

        ★ 三条硬要求：
          1. **不能静默成功**：status 必须是 FAILED，`error` 带 `[BUDGET]` 前缀，
             让上层/日志能一眼分清"任务失败"和"任务太贵被叫停"。
          2. **必须带实耗**：token_total 用真实已用量（不是上限），
             budget 快照带 elapsed_ms —— 否则事后无法判断该调预算还是调任务。
          3. **不吞已有产出**：模型已经给出的实质回答通过 output 带出去。
        """
        return RunResult(
            run_id, "FAILED", output=output, steps=steps,
            error=(f"[BUDGET] {exc}；本 run 已用 {budget.used_tokens} token / "
                   f"{int(budget.elapsed())}s（上限 {budget.max_tokens} token / "
                   f"{int(budget.max_seconds)}s）"),
            token_total=budget.used_tokens, budget=budget.snapshot())


def _parse_tool_call(content: str) -> dict | None:
    """从模型输出里认出结构化工具调用。

    协议（P1 定）：模型输出**整体**是一个 JSON 对象，含 `tool` 字段即视为工具调用：
      {"tool": "erp.query_order", "args": {...}}
    也接受被 ```json 围栏包起来的同样内容。

    ★★ 关键：**必须是整段输出**，不能是输出里的一段。
      早期实现是"找出第一个 `{` 再配平括号"，结果模型随口一句
      `示例：{"tool":"x"} 这是格式说明` 会被当成真的工具调用 ——
      那等于让模型输出里的**任何一段 JSON 都能触发执行**。
      宁可少调一次工具，也不要把一段含 JSON 的散文当成指令去执行：
      判据收紧到"整段就是一个工具调用对象"，多一句话就当普通回答。
    """
    if not content:
        return None
    text = content.strip()
    # 允许围栏
    if text.startswith("```"):
        text = text.strip("`")
        if text.lower().startswith("json"):
            text = text[4:]
        text = text.strip()
    if not (text.startswith("{") and text.endswith("}")):
        return None
    try:
        obj = json.loads(text)
    except Exception:  # noqa: BLE001
        return None
    if not isinstance(obj, dict):
        return None
    tool = obj.get("tool")
    if not isinstance(tool, str) or not tool:
        return None
    args = obj.get("args")
    if not isinstance(args, dict):
        args = {}
    return {"tool": tool, "args": args}
