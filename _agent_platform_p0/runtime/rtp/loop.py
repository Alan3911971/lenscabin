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
                 max_turns: int = 6, model_max_tokens: int = 512):
        self.gw = gw
        self.agent_code = agent_code
        self.agent_version = agent_version
        self.agent_type = agent_type
        self.source = source
        self.max_turns = max_turns
        self.model_max_tokens = model_max_tokens

    # ------------------------------------------------------------ 主流程
    def run(self, task: str, run_id: str | None = None,
            resume: dict | None = None) -> RunResult:
        run_id = run_id or ("run-" + uuid.uuid4().hex[:16])
        steps: list[Step] = []
        token_total = 0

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
            pending_call = {"tool": resume.get("tool"), "args": resume.get("args") or {}}
            approval_id = resume.get("approval_id")
        else:
            messages = [{"role": "user", "content": task}]
            turn = 0
            pending_call = None
            approval_id = None

        while turn < self.max_turns:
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
                token_total += int(usage.get("actual") or usage.get("est") or 0)
                content = (out.get("content") or "")
                steps.append(Step(turn, "MODEL", out.get("model") or "", "OK",
                                  int((time.time() - t0) * 1000)))

                # ---- 模型要调工具吗 ----
                call = _parse_tool_call(content)
                if call is None:
                    return RunResult(run_id, "SUCCEEDED", output=content, steps=steps,
                                     token_total=token_total)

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
            # 结果回灌：★ 网关已经把结果包成 <tool_result trust="external">，
            #   它是不可信输入，必须以 user 角色回灌，绝不能进 system 通道。
            if content:
                messages.append({"role": "assistant", "content": content})
            messages.append({"role": "user",
                             "content": res.get("result") or "(工具无返回)"})

        return RunResult(run_id, "FAILED", steps=steps,
                         error=f"超过最大回合数 {self.max_turns}", token_total=token_total)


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
