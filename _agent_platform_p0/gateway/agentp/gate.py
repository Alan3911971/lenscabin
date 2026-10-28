"""编排：把票、闸门、许可、供应商串成唯一合法出口。

这个文件的顺序就是钱的安全性。任何"顺手优化一下顺序"的改动都必须先想清楚：

  1. 时钟检查（倒退 -> 只读，宁可停不可错账）
  2. 票与能力检查（票过期/没给 model 能力 -> 拒绝，不预扣）
  3. 供应商链选择（全熔断 -> 直接失败，不做无意义的预扣）
  4. 预扣 + 记账（同一事务，request_id 唯一 = 幂等的物理保证）
  5. 抢并发许可（拿不到 -> 精确退款 -> 429，最终余额必须与调用前一致）
  6. 调用供应商
  7. 结算（多退少补 + 超额截断）或 失败退款
"""

from __future__ import annotations

import glob
import json
import os
import time

from . import providers
from .config import Config
from .errors import ApiError
from .limits import GateRegistry
from .store import Store, iso
from .ticket import (
    ClockGuard,
    PublicKeyRing,
    Ticket,
    TicketState,
    evaluate_degradation,
    intersect_caps,
    now_utc,
    parse_ts,
    parse_ticket,
)


class TicketManager:
    def __init__(self, config: Config, store: Store, keyring: PublicKeyRing,
                 clock: ClockGuard):
        self.config = config
        self.store = store
        self.keyring = keyring
        self.clock = clock
        self._state: TicketState | None = None
        self.last_errors: list[dict] = []

    # ---- 加载：目录里可以放多张票，取 rev 最大且校验通过的那张 ----
    def load_from_dir(self, ticket_dir: str) -> dict:
        files = sorted(glob.glob(os.path.join(ticket_dir, "*.ticket")))
        self.last_errors = []
        candidates: list[Ticket] = []
        for fp in files:
            try:
                with open(fp, "r", encoding="utf-8") as f:
                    text = f.read()
                kid, payload, sig = parse_ticket(text, self._default_kid())
                self.keyring.verify(kid, payload, sig)
                t = Ticket.from_payload(kid, payload)
                if t.v != 1:
                    raise ApiError("TICKET_INVALID", f"不支持的票版本 v={t.v}")
                if t.tenant != self.config.tenant:
                    raise ApiError(
                        "TICKET_TENANT_MISMATCH",
                        f"票 tenant={t.tenant} 与本实例 {self.config.tenant} 不一致",
                    )
                self.clock.check_ticket_iat(parse_ts(t.iat))
                candidates.append(t)
            except ApiError as e:
                self.last_errors.append({"file": os.path.basename(fp), "code": e.code,
                                         "message": e.message})
                self.store.audit(self.config.tenant, "TICKET_REJECTED",
                                 json.dumps({"file": os.path.basename(fp), "code": e.code,
                                             "message": e.message}, ensure_ascii=False))
        candidates.sort(key=lambda t: t.rev, reverse=True)

        applied = None
        for t in candidates:
            try:
                r = self.store.apply_ticket(
                    tenant=t.tenant, ticket_no=t.ticket_no, rev=t.rev,
                    ceiling=t.ceiling_token, period_end=t.period_end,
                    grace_until=t.grace_until,
                )
                applied = (t, r)
                break
            except ApiError as e:
                self.last_errors.append({"file": t.ticket_no, "code": e.code,
                                         "message": e.message})
                self.store.audit(self.config.tenant, "TICKET_REJECTED",
                                 json.dumps({"ticket_no": t.ticket_no, "rev": t.rev,
                                             "code": e.code, "message": e.message},
                                            ensure_ascii=False))

        if applied is None:
            # 没加载成功就用本地已有桶（票未续签时按 period_end 降级），不新建
            snap = self.store.bucket(self.config.tenant)
            if snap is None:
                self._state = None
                return {"applied": None, "errors": self.last_errors}
            self._state = TicketState(
                ticket=None, loaded_at=time.time(), degraded="locked",
                effective_caps={k: False for k in ("model", "tool_read", "tool_write",
                                                   "tool_exec", "egress")},
            )
            return {"applied": None, "errors": self.last_errors,
                    "note": "沿用本地配额桶，状态 locked（无有效票）"}

        t, r = applied
        degraded = evaluate_degradation(t, now_utc(), self.config.quota.on_expired)
        caps = intersect_caps(t.caps, self.config.effective_tools())
        self._state = TicketState(ticket=t, loaded_at=time.time(), degraded=degraded,
                                  effective_caps=caps)
        self.store.put_config("eff_caps", json.dumps(caps), t.rev, "TICKET")
        self.store.audit(self.config.tenant, "TICKET_LOADED",
                         json.dumps({"ticket_no": t.ticket_no, "rev": t.rev,
                                     "balance": r["balance"], "degraded": degraded,
                                     "caps": caps}, ensure_ascii=False))
        return {"applied": {"ticket_no": t.ticket_no, "rev": t.rev,
                            "balance": r["balance"], "caps": caps,
                            "degraded": degraded},
                "errors": self.last_errors}

    def _default_kid(self) -> str | None:
        kids = self.keyring.kids
        return kids[-1] if kids else None

    def state(self) -> TicketState | None:
        """每次取用都按当前时间重算降级状态——时间会走，票会过期。"""
        st = self._state
        if st is None or st.ticket is None:
            return st
        st.degraded = evaluate_degradation(
            st.ticket, now_utc(), self.config.quota.on_expired
        )
        return st


class GateService:
    def __init__(self, config: Config, store: Store, tickets: TicketManager,
                 clock: ClockGuard):
        self.config = config
        self.store = store
        self.tickets = tickets
        self.clock = clock
        self.gates = GateRegistry(config)
        # 工具网关与模型闸门共用同一份"票状态"：第 1 层授权就是票上的 caps，
        # 分开构造会让两边看到不同时刻的票（一个已降级另一个没有）。
        from .tools import ToolGateway

        self.toolgw = ToolGateway(config, store, tickets)

    # ------------------------------------------------------------ chat
    def chat(self, tenant: str, request_id: str, run_id: str | None, body: dict) -> dict:
        if not request_id:
            raise ApiError("REQUEST_ID_REQUIRED", "缺少 X-Request-Id")
        if tenant != self.config.tenant:
            raise ApiError("TICKET_TENANT_MISMATCH",
                           f"X-Tenant={tenant} 与本实例绑定租户 {self.config.tenant} 不一致")

        if self.clock.tick():
            raise ApiError("CLOCK_SKEW",
                           "检测到系统时间倒退超过 10 分钟，已进入只读，请校时后重启")

        st = self.tickets.state()
        if st is None or st.ticket is None:
            raise ApiError("TICKET_INVALID", "实例未加载有效配额票")
        if st.degraded == "locked":
            raise ApiError("TICKET_EXPIRED", "配额票已过宽限期，实例为只读，请导入新票")
        if not st.effective_caps.get("model"):
            raise ApiError("TICKET_CAP_DENIED", "票或本地策略未授予 model 能力")

        agent_type = str(body.get("agent_type") or "DEFAULT")
        source = body.get("source")
        messages = body.get("messages")
        if not isinstance(messages, list) or not messages:
            raise ApiError("BAD_REQUEST", "messages 不能为空")

        policy = self.config.agent_model_policy(agent_type)
        max_tokens = int(body.get("max_tokens") or policy.get("max_tokens") or 512)

        snap = self.store.bucket(tenant)
        if snap is None:
            raise ApiError("TENANT_NOT_PROVISIONED", f"租户 {tenant} 无配额桶")
        if snap["balance"] <= 0:
            raise ApiError("QUOTA_EXHAUSTED", "本地余额为 0", {"balance": 0})

        input_est = providers.estimate_tokens(messages)
        est = min(max_tokens + input_est,
                  self.config.gateway.max_est_tokens_per_request,
                  max(snap["balance"], 1))
        est = max(int(est), 1)

        # ---- 供应商链：全熔断就直接失败，不做无意义的预扣 ----
        chain = self.config.resolve_chain(agent_type)
        if not chain:
            raise ApiError("PROVIDER_NOT_CONFIGURED", f"agent_type={agent_type} 无可用 provider")
        chosen: tuple[str, object] | None = None
        breaker_notes = []
        for name in chain:
            g = self.gates.get(name)
            try:
                g.check_breaker()
                chosen = (name, g)
                break
            except ApiError as e:
                breaker_notes.append({"provider": name, "reason": e.message})
        if chosen is None:
            raise ApiError("PROVIDER_ERROR", "所有候选 provider 均在熔断中",
                           {"providers": breaker_notes})
        pname, gate = chosen
        pcfg = self.config.providers[pname]

        # ---- 预扣 + 记账（同一事务）----
        self.store.reserve_and_record(
            tenant=tenant, request_id=request_id, agent_run_id=run_id,
            agent_type=agent_type, source=source, provider=pname,
            model=body.get("model") or pcfg.model_default, est=est,
        )

        # ---- 抢并发许可：拿不到必须精确退款 ----
        try:
            gate.acquire()
        except ApiError as e:
            self.store.fail(tenant, request_id, e.code)
            self.store.audit(tenant, "PROVIDER_BUSY",
                             json.dumps({"provider": pname, "request_id": request_id,
                                         "detail": e.detail}, ensure_ascii=False))
            raise

        try:
            call_body = dict(body)
            call_body["max_tokens"] = max_tokens
            result = providers.invoke(pcfg, call_body)
        except providers.ProviderFailure as e:
            gate.breaker.record(False)
            self.store.fail(tenant, request_id, "PROVIDER_ERROR")
            self.store.audit(tenant, "PROVIDER_FAILED",
                             json.dumps({"provider": pname, "request_id": request_id,
                                         "message": e.message}, ensure_ascii=False))
            raise ApiError("PROVIDER_ERROR", f"{pname}: {e.message}",
                           {"provider": pname}) from e
        except BaseException:
            # 连未预期异常也必须退款，否则额度会被永久占住
            self.store.fail(tenant, request_id, "PROVIDER_ERROR")
            raise
        finally:
            gate.release()

        gate.breaker.record(True)
        # ★ 计费口径来自配置（charge_actual=按上游真实 usage 全额计费 / truncate=让利封顶）
        settled = self.store.settle(tenant, request_id, result.actual_tokens,
                                    on_over_estimate=self.config.quota.on_over_estimate)
        if settled.get("truncated"):
            # 记三件事：上游报了多少、按什么口径、实际收了多少
            self.store.audit(tenant, "OVER_ESTIMATE_TRUNCATED",
                             json.dumps({"request_id": request_id,
                                         "upstream_actual": result.actual_tokens,
                                         "on_over_estimate": settled.get("on_over_estimate"),
                                         "charged": settled["actual_tokens"]},
                                        ensure_ascii=False))
        return {
            "content": result.content,
            "provider": pname,
            "model": result.model,
            "usage": {
                "est": est,
                "actual": settled["actual_tokens"],
                # 上游报的实际用量（可能与实收不同：让利口径或余额不足封顶时）
                "upstream_actual": settled.get("upstream_actual"),
                "on_over_estimate": settled.get("on_over_estimate"),
                "truncated": bool(settled.get("truncated")),
                "balance_after": settled["balance_after"],
            },
            "request_id": request_id,
        }

    # ------------------------------------------------------------ 运维面
    def status(self) -> dict:
        st = self.tickets.state()
        snap = self.store.bucket(self.config.tenant)
        eff = None
        cv = self.store.config_version("eff_caps")
        if cv:
            eff = cv[1]
        return {
            "tenant": self.config.tenant,
            "config_version": self.config.version,
            "config_fingerprint": self.config.fingerprint[:12],
            "ticket": None if st is None or st.ticket is None else {
                "ticket_no": st.ticket.ticket_no,
                "rev": st.ticket.rev,
                "kid": st.ticket.kid,
                "period_end": st.ticket.period_end,
                "grace_until": st.ticket.grace_until,
                "degraded": st.degraded,
                "caps": st.effective_caps,
            },
            "bucket": snap,
            "providers": self.gates.snapshot(),
            "eff_caps_persisted": eff,
            "clock_rollback": self.clock.rollback_detected,
            "ticket_errors": self.tickets.last_errors,
            "served_at": iso(),
        }
