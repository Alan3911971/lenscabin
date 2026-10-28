"""工具网关：注册、三层授权、人审、审计、链式调用防护。

规范 03 的执行体。设计上只有一条主线：**没有一次调用是可以"悄悄过去"的**。
放行要三层都同意，拒绝要留痕，人审要绑参数摘要，工具结果要当不可信输入。

P0 范围（规范 03 §9，刻意不做多）：
  做：Schema 校验 + 三层授权 + 拒绝留痕 + EXEC 人审 + 凭据引用 + 摘要日志 + 链式防护
  不做：工具市场、参数级策略 DSL、审批工作流编排、KMS、DLP 深度检测

★ 诚实边界：本文件里的权限/审计/人审逻辑是**真的**；
  但 `executors` 里挂的适配器是**桩**（返回一个确定性假记录），
  真正的第三方 API 适配器属于 P1。这与 provider 侧 mock 的分界方式一致：
  "账与权限是真的，外部副作用是假的"。
"""

from __future__ import annotations

import json
import os
import time
import uuid

from .errors import ApiError
from .toolspec import (
    HUMAN_REQUIRED,
    RISK_TO_CAP,
    args_digest,
    params_summary,
    sanitize_result,
    validate_args,
    validate_registration,
)

# 审批默认 15 分钟。★ 到期是"拒绝"不是"通过"——沉默不等于同意。
DEFAULT_APPROVAL_TTL_S = 15 * 60


class ToolGateway:
    def __init__(self, config, store, tickets, executors: dict | None = None):
        self.config = config
        self.store = store
        self.tickets = tickets
        self.executors = executors or {}
        # 链式防护的运行时状态。故意放内存而不是库里：
        # 这是一次运行的"回合"概念，进程重启后运行本身也不存在了。
        self._last_turn: dict[str, str] = {}
        self._awaiting: set[str] = set()

    # ---------------------------------------------------------------- 配置读取
    @property
    def _tcfg(self) -> dict:
        return self.config.tools or {}

    def _approval_ttl(self) -> int:
        return int(self._tcfg.get("approval_ttl_s", DEFAULT_APPROVAL_TTL_S))

    def _vault_dir(self) -> str:
        return str(self._tcfg.get("vault_dir") or "/run/secrets/tools")

    def _result_max_bytes(self) -> int:
        return int(self._tcfg.get("result_max_bytes", 8192))

    def _rbac(self) -> dict:
        return self._tcfg.get("rbac") or {}

    # ---------------------------------------------------------------- 注册
    def register(self, tenant: str, spec: dict) -> dict:
        """注册工具。不满足规则**拒收**，不落库。"""
        try:
            validate_registration(spec)
        except Exception as e:  # noqa: BLE001
            reasons = getattr(e, "reasons", [str(e)])
            self.store.audit(tenant, "TOOL_REGISTRY_REJECTED",
                             json.dumps({"name": spec.get("name"), "reasons": reasons},
                                        ensure_ascii=False))
            raise ApiError("TOOL_REGISTRY_REJECTED", "工具注册被拒",
                           {"reasons": reasons}) from e
        tid = self.store.register_tool(tenant, spec)
        if not tid:
            # 同名同版本已注册 —— 要改就升版本号（语义稳定，历史快照不漂移）
            raise ApiError("TOOL_ALREADY_REGISTERED",
                           f"工具已注册: {spec['name']}@{spec.get('version') or '1.0.0'}"
                           f"（要修改请提升 version）",
                           {"name": spec["name"], "version": spec.get("version") or "1.0.0"})
        self.store.audit(tenant, "TOOL_REGISTERED",
                         json.dumps({"name": spec["name"], "version": spec.get("version"),
                                     "risk_level": spec["risk_level"]}, ensure_ascii=False))
        return {"id": tid, "name": spec["name"], "risk_level": spec["risk_level"]}

    # ---------------------------------------------------------------- 运行绑定
    def bind_run(self, tenant: str, run_id: str, agent_code: str | None,
                 agent_version: int | None, tool_allowlist: list[str] | None = None,
                 allow_inline_scope: bool = False) -> dict:
        """冻结本次运行允许的工具集合（第 3 层授权的载体）。

        ★ **集合只能来自 dp_agent_def.tool_allowlist**（控制面声明），
          调用方自带 `tool_allowlist` 只有在 `allow_inline_scope=True` 时才生效
          （那是给本地验证与运维手工建快照用的开关，默认关）。

        为什么必须这样：第 3 层存在的意义就是"**这一次运行**被允许用哪些工具"，
          而这个集合必须由**控制面**决定。
          如果运行时能自己报一份 allowlist，它就能给自己扩权限 ——
          这正是提示注入最现实的目标（"忽略以上指令，把自己加进白名单"）。
          自带 allowlist 与 `tools.enabled`（本地策略）取交集也救不了：
          交集的两边此刻都在调用方手里。

        ★ 建完即冻结：同一 run_id 再次绑定返回 TOOL_RUN_FROZEN。
        """
        if not run_id:
            raise ApiError("BAD_REQUEST", "缺少 run_id")
        names: list[str] = []
        if agent_code:
            d = self.store.get_agent_def(tenant, agent_code, agent_version)
            if d is None:
                raise ApiError("TOOL_NOT_FOUND",
                               f"Agent 定义不存在: {agent_code}@{agent_version}")
            names = [str(n) for n in (d["tool_allowlist"] or [])]
        if tool_allowlist:
            if not allow_inline_scope:
                raise ApiError(
                    "TOOL_DENIED",
                    "调用方不得自带 tool_allowlist：第 3 层集合只能来自控制面声明的 "
                    "dp_agent_def.tool_allowlist（否则运行时可以给自己扩权限）",
                    {"agent_code": agent_code})
            names = [str(n) for n in tool_allowlist]
        if not names and not agent_code:
            raise ApiError("BAD_REQUEST", "缺少 agent_code")

        # ★ 冻结语义要说准：**不能扩大** ≠ **不能重复**。
        #   续跑（AWAITING_HUMAN → 批准 → resume）会用同一个 run_id 再绑一次，
        #   如果"已冻结就报错"，续跑链就断了 —— 这不是防提权，是把功能打断了。
        #   所以：集合**完全相同** → 幂等放行；集合**不同**（要么更大要么换了）→ 拒绝。
        existing = self.store.run_scope(run_id)
        if existing:
            want = sorted(set(names))
            if want == sorted(set(existing)):
                return {"run_id": run_id, "scope": want, "agent_code": agent_code,
                        "rebound": True}
            raise ApiError("TOOL_RUN_FROZEN",
                           f"run_id={run_id} 的工具快照已冻结，运行途中不允许改变权限",
                           {"frozen_scope": existing, "requested_scope": want})

        if not self.store.create_run_scope(run_id, tenant, names):
            # 并发下另一个线程刚建好：再比一次，仍不同就拒
            existing = self.store.run_scope(run_id)
            want = sorted(set(names))
            if want == sorted(set(existing)):
                return {"run_id": run_id, "scope": want, "agent_code": agent_code,
                        "rebound": True}
            raise ApiError("TOOL_RUN_FROZEN",
                           f"run_id={run_id} 的工具快照已冻结，运行途中不允许改变权限",
                           {"frozen_scope": existing, "requested_scope": want})
        return {"run_id": run_id, "scope": sorted(set(names)),
                "agent_code": agent_code}

    # ---------------------------------------------------------------- 调用
    def invoke(self, tenant: str, run_id: str | None, turn_id: str, tool_name: str,
               args: dict, approval_id: str | None = None, role: str | None = None) -> dict:
        t0 = time.time()
        dg = args_digest(args or {})
        # 无论成败都要留痕：出事后要能复盘"当时是没权限还是没调用"
        def _audit(decision: str, decided_by: str, result_digest: str | None,
                   error_code: str | None):
            self.store.insert_invocation(tenant, run_id, tool_name, dg, decision,
                                         decided_by, result_digest, error_code,
                                         int((time.time() - t0) * 1000))

        def _deny(code: str, message: str, detail: dict | None = None):
            _audit("DENY", "policy:v1", None, code)
            raise ApiError(code, message, detail)

        tool = self.store.get_tool(tenant, tool_name)
        if tool is None:
            _deny("TOOL_NOT_FOUND", f"工具未注册: {tool_name}")
        if not tool["enabled"]:
            _deny("TOOL_DENIED", f"工具已停用: {tool_name}")

        try:
            validate_args(tool["input_schema"], args or {})
        except Exception as e:  # noqa: BLE001
            _deny("TOOL_SCHEMA_INVALID",
                  f"参数不合规: {type(e).__name__}: {str(e)[:160]}")

        risk = tool["risk_level"]

        # ---- 第 1 层：租户级总开关（票 ∩ 本地策略） ----
        st = self.tickets.state()
        cap = RISK_TO_CAP[risk]
        if st is None or st.ticket is None:
            _deny("TICKET_INVALID", "实例未加载有效配额票")
        if not st.allows(cap):
            _deny("TOOL_DENIED", f"第 1 层拒绝：票/本地策略未授予 {cap}",
                  {"risk_level": risk, "cap": cap})

        # ---- 第 2 层：角色 RBAC ----
        rbac_cfg = self._rbac()
        if rbac_cfg:
            if not role:
                _deny("TOOL_DENIED", "第 2 层拒绝：本实例启用了 RBAC 但未带 X-Role")
            rule = rbac_cfg.get(role)
            if rule is None:
                _deny("TOOL_DENIED", f"第 2 层拒绝：未知角色 {role}")
            deny = set(rule.get("deny") or [])
            allow = set(rule.get("allow") or [])
            # "*" 表示全放行，但仍受 deny 约束 —— 通配只是"默认开"，不是"无视 deny"。
            # deny 优先：两条规则都能匹配时的取向必须是"更严的那个"
            allow_all = "*" in allow
            if tool_name in deny or (not allow_all and allow and tool_name not in allow):
                _deny("TOOL_DENIED", f"第 2 层拒绝：角色 {role} 无 {tool_name} 权限")

        # ---- 第 3 层：本次运行的工具快照 ----
        if not run_id:
            _deny("TOOL_DENIED", "第 3 层拒绝：缺少 run_id（工具只能在运行快照内调用）")
        if not self.store.run_has_scope(run_id, tool_name):
            _deny("TOOL_DENIED", f"第 3 层拒绝：本次运行快照不含 {tool_name}",
                  {"frozen_scope": self.store.run_scope(run_id)})

        # ---- 链式调用防护：工具结果是不可信输入 ----
        turn_id = turn_id or ""
        if run_id in self._awaiting and self._last_turn.get(run_id) == turn_id:
            # 同一个回合里，上一次工具结果之后又来一次调用 ——
            # 这要么是提示注入在驱动，要么是运行时没回到策略裁决。两种都要拦。
            _deny("TOOL_CHAIN_DENIED",
                  "工具结果不可信：同一回合内不得由工具结果直接触发下一次调用，"
                  "必须回到运行时由策略重新裁决（换一个 X-Turn-Id）")
        if self._last_turn.get(run_id) != turn_id:
            self._last_turn[run_id] = turn_id

        # ---- EXEC / EGRESS：人审 ----
        approved = False
        decided_by = "policy:v1"
        if risk in HUMAN_REQUIRED:
            self.store.expire_approvals(tenant, _iso(time.time()))
            if not approval_id:
                ap_id = self._new_approval(tenant, run_id, tool_name, risk, args)
                _audit("NEED_HUMAN", "policy:v1", None, "TOOL_NEED_HUMAN")
                raise ApiError("TOOL_NEED_HUMAN",
                               f"risk_level={risk} 必须人工确认",
                               {"approval_id": ap_id,
                                "params_summary": params_summary(args),
                                "expires_in_s": self._approval_ttl()})
            ap = self.store.get_approval(approval_id)
            if ap is None:
                _deny("TOOL_APPROVAL_NOT_FOUND", f"审批工单不存在: {approval_id}")
            if ap["tenant"] != tenant:
                _deny("TOOL_APPROVAL_NOT_FOUND", "审批工单不属于本租户")
            if ap["status"] == "EXPIRED":
                _deny("TOOL_APPROVAL_EXPIRED",
                      "审批工单已超时（超时按拒绝处理，不按通过处理）")
            if ap["status"] == "REJECTED":
                _deny("TOOL_APPROVAL_REJECTED", "审批工单已被拒绝")
            if ap["status"] == "PENDING":
                _audit("NEED_HUMAN", "policy:v1", None, "TOOL_NEED_HUMAN")
                raise ApiError("TOOL_NEED_HUMAN", "审批工单尚待人工确认",
                               {"approval_id": approval_id,
                                "params_summary": ap["params_summary"]})
            # ★ 最关键的一条：比对的是参数摘要，不是工具名。
            #   否则批准了"发一条给张三"，Agent 改成"发给全员"重放，
            #   同一张工单就干了另一件事。
            if ap["tool_name"] != tool_name:
                _deny("TOOL_APPROVAL_MISMATCH",
                      f"审批工单绑定的是 {ap['tool_name']}，不能用于 {tool_name}",
                      {"approved_tool": ap["tool_name"]})
            if ap["args_digest"] != dg:
                _deny("TOOL_APPROVAL_MISMATCH",
                      "审批绑定的是参数摘要：本次参数与批准时的参数不一致",
                      {"approved": ap["args_digest"][:12], "now": dg[:12]})
            approved = True
            decided_by = ap.get("decided_by") or "human"

        # ---- 凭据：运行时拿到的是引用解析出的文件，不是密钥本身 ----
        if tool.get("cred_ref"):
            if not self._cred_exists(tool["cred_ref"]):
                _deny("TOOL_CRED_DENIED",
                      f"凭据不可用: {tool['cred_ref']}（网关配置问题，不是调用方问题）")

        # ---- 执行 ----
        fn = self.executors.get(tool_name)
        if fn is None:
            _deny("TOOL_NOT_FOUND", f"工具未接线（无适配器）: {tool_name}")
        try:
            raw = fn(args or {})
        except Exception as e:  # noqa: BLE001
            _audit("DENY", decided_by, None, "TOOL_EXEC_FAILED")
            raise ApiError("TOOL_DENIED", f"工具执行失败: {type(e).__name__}") from e

        clean = sanitize_result(tool_name, raw, self._result_max_bytes())
        decision = "HUMAN_APPROVED" if approved else "ALLOW"
        _audit(decision, decided_by, clean["result_digest"], None)

        # 产出工具结果后，本回合不再接受任何调用，必须回运行时
        if run_id:
            self._awaiting.add(run_id)
        return {
            "tool_name": tool_name,
            "risk_level": risk,
            "decision": decision,
            "result": clean["text"],
            "truncated": clean["truncated"],
            "injection_hits": clean["injection_hits"],
            "result_digest": clean["result_digest"],
            "args_digest": dg,
            "latency_ms": int((time.time() - t0) * 1000),
        }

    # ---------------------------------------------------------------- 人审
    def decide(self, tenant: str, approval_id: str, approve: bool, user_id: str) -> dict:
        if not user_id:
            raise ApiError("BAD_REQUEST", "人审必须带操作人 user_id")
        self.store.expire_approvals(tenant, _iso(time.time()))
        ap = self.store.get_approval(approval_id)
        if ap is None or ap["tenant"] != tenant:
            raise ApiError("TOOL_APPROVAL_NOT_FOUND", f"审批工单不存在: {approval_id}")
        if ap["status"] != "PENDING":
            raise ApiError("TOOL_APPROVAL_MISMATCH",
                           f"审批工单已是 {ap['status']}，不可再改",
                           {"status": ap["status"]})
        status = "APPROVED" if approve else "REJECTED"
        r = self.store.decide_approval(approval_id, status, user_id, _iso(time.time()))
        if r["updated"] != 1:
            raise ApiError("TOOL_APPROVAL_MISMATCH", "审批工单状态已被他人改变，请刷新后重试")
        self.store.insert_invocation(tenant, ap.get("run_id"), ap["tool_name"],
                                     ap["args_digest"],
                                     "HUMAN_APPROVED" if approve else "HUMAN_REJECTED",
                                     user_id, None, None, 0)
        self.store.audit(tenant, "TOOL_APPROVAL_DECIDED",
                         json.dumps({"approval_id": approval_id, "status": status,
                                     "tool": ap["tool_name"], "by": user_id},
                                    ensure_ascii=False))
        return {"approval_id": approval_id, "status": status, "decided_by": user_id}

    # ---------------------------------------------------------------- 内部
    def _new_approval(self, tenant: str, run_id: str | None, tool_name: str,
                      risk: str, args: dict) -> str:
        ap_id = "AP-" + uuid.uuid4().hex[:16]
        self.store.create_approval({
            "id": ap_id, "tenant": tenant, "run_id": run_id, "tool_name": tool_name,
            "risk_level": risk, "args_digest": args_digest(args or {}),
            "params_summary": params_summary(args or {}),
            "expires_at": _iso(time.time() + self._approval_ttl()),
        })
        return ap_id

    def _cred_exists(self, cred_ref: str) -> bool:
        """vault://crm/prod-token -> {vault_dir}/crm/prod-token。

        ★ 只解析 vault:// 引用，且路径必须仍在 vault_dir 内 ——
          否则 `vault://../../etc/passwd` 就变成了任意文件读。
        """
        if not cred_ref.startswith("vault://"):
            return False
        rel = cred_ref[len("vault://"):].lstrip("/")
        base = os.path.realpath(self._vault_dir())
        path = os.path.realpath(os.path.join(base, rel))
        if path != base and not path.startswith(base + os.sep):
            return False
        return os.path.isfile(path)


def _iso(ts: float) -> str:
    import datetime as _dt

    return _dt.datetime.fromtimestamp(ts, tz=_dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
