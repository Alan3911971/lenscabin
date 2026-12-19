"""配置单一真源。

铁律（规矩 124 的架构化）：
  1. 只有 config/platform.yaml 一份，禁止再合并环境变量或票内配置来覆盖它。
  2. version 语义：
       - 新 version > 库中 version  -> 接受并落库
       - 新 version == 库中 version -> 仅当内容 sha256 一致才放行（重启场景），否则拒收
       - 新 version <  库中 version -> 拒收，进程不启动
     "== 且 hash 不同" 必须拒收，这正是"供应商二选一被另一份配置反超"的事故形态。
  3. provider.base_url 默认只能是回环/私网（数据面零公网依赖）。
     ★ 例外必须是显式的：`egress.enabled: true` 且 host:port **精确**出现在
       `egress.allowlist` 里。开白名单等于这个 tenant 拿到了出网许可，因此：
         - 不允许通配，不允许缺省端口偷懒，不允许"顺手加一条"；
         - allowlist 写在配置里 -> 进 fingerprint -> 控制面能从 away 端审计到，
           谁什么时候放开过公网出口是可追责的，而不是散落在某个容器的命令行里。
"""

from __future__ import annotations

import hashlib
import ipaddress
import os
import socket
from dataclasses import dataclass, field
from urllib.parse import urlparse

import yaml

from .errors import ApiError


@dataclass
class ProviderCfg:
    name: str
    kind: str
    base_url: str
    model_default: str
    concurrency: int = 1
    queue_max: int = 0
    queue_timeout_ms: int = 15000
    timeout_ms: int = 90000
    breaker: dict = field(default_factory=dict)
    # 上游凭据：只认文件路径，不认明文。文件由 secrets 挂载，不进 git。
    # 为空 = 不带上游鉴权（本地 vLLM/内网不需要鉴权的中继）
    cred_file: str = ""
    # mock 专用，仅测试用
    mock_delay_ms: int = 0
    mock_fail_rate: float = 0.0
    mock_actual_tokens: int = 0   # >0 时固定消耗值，用于精确验证闸门边界


@dataclass
class EgressCfg:
    """出网白名单。默认全关 —— 不声明就是不许出网。"""

    enabled: bool = False
    allowlist: list[str] = field(default_factory=list)


@dataclass
class GatewayCfg:
    listen: str = ":8080"
    request_timeout_ms: int = 120000
    max_est_tokens_per_request: int = 8192
    reserved_sweep_after_s: int = 600


@dataclass
class QuotaCfg:
    on_expired: str = "read_only"
    clock_skew_tolerance_s: int = 300
    # ★ 计费口径（2026-10-28 用户拍板：**按上游真实 usage 全额计费**）。
    #
    #   charge_actual（**默认，且是当前生产口径**）：
    #     实收 = 上游 usage 报的实际用量，只受"可用余额"封顶。
    #     客户付的就是上游真实成本，我方不吃亏。推理模型尤其明显：
    #     max_tokens=32 的请求，上游 usage 可能报 2130（含隐藏推理 token）。
    #
    #   truncate（**让利策略，opt-in**）：
    #     实收 = min(上游实际用量, 本次估算额) —— 超出估算的部分**我方承担**。
    #     这不是技术修正，是定价让利；只在明确要补贴推理成本时才开。
    #
    #   ★ 以前这个字段写着 "truncate" 却**没有任何代码读取**（死配置）——
    #     运维看配置以为"超出估算不收"，实际收全额，是会算错账的误导。
    #     现在它**真的生效**，且取值在启动时校验（未知值直接拒绝启动），
    #     杜绝"配了不生效"再次发生（规矩 193）。
    on_over_estimate: str = "charge_actual"


@dataclass
class SyncCfg:
    """用量上行配置。

    export = 只导出不出网（客户内网不通公网时的常态）；
    online = 允许主动外发到 control_url。
    ★ 两者都不允许在读不到 control_url 时"猜一个"，宁可停止上行也不连错地方。
    """

    mode: str = "export"
    packet_max_rows: int = 500
    packet_interval_s: int = 300
    outbox_dir: str = "/var/lib/agentp/outbox"
    control_url: str = ""
    signing_key: str = ""
    request_timeout_s: float = 10.0


class Config:
    def __init__(self, raw: dict, path: str):
        self.raw = raw
        self.path = path
        self.version: int = int(raw.get("version", 0))
        self.tenant: str = str(raw.get("tenant", ""))
        self.fingerprint = hashlib.sha256(
            _canonical(raw)
        ).hexdigest()

        g = raw.get("gateway") or {}
        self.gateway = GatewayCfg(
            listen=str(g.get("listen", ":8080")),
            request_timeout_ms=int(g.get("request_timeout_ms", 120000)),
            max_est_tokens_per_request=int(g.get("max_est_tokens_per_request", 8192)),
            reserved_sweep_after_s=int(g.get("reserved_sweep_after_s", 600)),
        )
        q = raw.get("quota") or {}
        self.quota = QuotaCfg(
            on_expired=str(q.get("on_expired", "read_only")),
            clock_skew_tolerance_s=int(q.get("clock_skew_tolerance_s", 300)),
            on_over_estimate=str(q.get("on_over_estimate", "charge_actual")),
        )
        self.providers: dict[str, ProviderCfg] = {}
        for p in raw.get("providers") or []:
            pc = ProviderCfg(
                name=str(p["name"]),
                kind=str(p.get("kind", "openai_compatible")),
                base_url=str(p.get("base_url", "")),
                model_default=str(p.get("model_default", "")),
                concurrency=int(p.get("concurrency", 1)),
                queue_max=int(p.get("queue_max", 0)),
                queue_timeout_ms=int(p.get("queue_timeout_ms", 15000)),
                timeout_ms=int(p.get("timeout_ms", 90000)),
                breaker=p.get("breaker") or {},
                cred_file=str(p.get("cred_file") or ""),
                mock_delay_ms=int(p.get("mock_delay_ms", 0)),
                mock_fail_rate=float(p.get("mock_fail_rate", 0.0)),
                mock_actual_tokens=int(p.get("mock_actual_tokens", 0)),
            )
            self.providers[pc.name] = pc
        self.model_policy = raw.get("model_policy") or {}
        eg = raw.get("egress") or {}
        self.egress = EgressCfg(
            enabled=bool(eg.get("enabled", False)),
            allowlist=[str(x).strip().lower() for x in (eg.get("allowlist") or [])],
        )
        self.tools = raw.get("tools") or {}
        self.observability = raw.get("observability") or {}
        s = raw.get("sync") or {}
        self.sync = SyncCfg(
            mode=str(s.get("mode", "export")),
            packet_max_rows=int(s.get("packet_max_rows", 500)),
            packet_interval_s=int(s.get("packet_interval_s", 300)),
            outbox_dir=str(s.get("outbox_dir", "/var/lib/agentp/outbox")),
            # 控制面地址：★ 只从本文件读，不用环境变量兜底 ——
            # 单一真源铁律第 1 条就是"禁止再合并环境变量去覆盖它"，
            # 一旦允许 env 悄悄改，排障时就永远不知道生效的到底是哪个。
            control_url=str(s.get("control_url") or ""),
            signing_key=str(s.get("signing_key") or ""),
            request_timeout_s=float(s.get("request_timeout_s", 10.0)),
        )
        self.validate()

    # ---- 校验：不合规直接拒绝启动，不"先跑起来再说" ----
    def validate(self) -> None:
        if not self.tenant:
            raise SystemExit("配置缺少 tenant")
        if self.version <= 0:
            raise SystemExit("配置 version 必须为正整数且单调递增")
        if not self.providers:
            raise SystemExit("配置缺少 providers")
        # ★ 计费口径必须取受控值：拼错一个词就默默按默认走，
        #   那正是"死配置"最隐蔽的形态 —— 看上去配了，其实没生效。
        if self.quota.on_over_estimate not in ("charge_actual", "truncate"):
            raise SystemExit(
                f"quota.on_over_estimate 取值不受控: {self.quota.on_over_estimate!r}；"
                "只允许 charge_actual（按上游真实 usage 全额计费，默认）"
                "或 truncate（超出估算部分我方承担，让利策略）")
        for entry in self.egress.allowlist:
            if "*" in entry or "?" in entry:
                raise SystemExit(f"egress.allowlist 不允许通配: {entry!r}")
            if entry.count(":") != 1 or not entry.split(":")[1].isdigit():
                raise SystemExit(
                    f"egress.allowlist 条目必须是 host:port 且端口显式写出: {entry!r}"
                )
        for name, p in self.providers.items():
            if p.concurrency < 1:
                raise SystemExit(f"provider {name}: concurrency 必须 >= 1")
            if p.kind == "mock":
                continue
            if not p.base_url:
                raise SystemExit(f"provider {name}: 缺少 base_url")
            if _is_private_url(p.base_url):
                continue
            # ---- 到这里的都是公网地址：必须 Explicit allow ----
            hostport = _host_port(p.base_url)
            if not self.egress.enabled:
                raise SystemExit(
                    f"provider {name}: base_url={p.base_url} 指向公网，但 egress.enabled=false。"
                    "确需出网时先在 platform.yaml 打开 egress.enabled 并把 "
                    f"{hostport!r} 写进 egress.allowlist"
                )
            if hostport not in self.egress.allowlist:
                raise SystemExit(
                    f"provider {name}: {hostport} 不在 egress.allowlist 里"
                    f"（当前 {self.egress.allowlist}）。必须显式逐条放行，不接受通配"
                )

    def agent_model_policy(self, agent_type: str) -> dict:
        agents = self.model_policy.get("agents") or {}
        return agents.get(agent_type) or self.model_policy.get("default") or {}

    def resolve_chain(self, agent_type: str) -> list[str]:
        """返回按优先级排列的 provider 名单，过滤掉未配置的。"""
        pol = self.agent_model_policy(agent_type)
        chain: list[str] = []
        primary = pol.get("primary")
        if primary:
            chain.append(primary)
        for f in pol.get("fallback") or []:
            chain.append(f)
        if not chain:
            chain = list(self.providers.keys())
        return [c for c in chain if c in self.providers]

    def effective_tools(self) -> dict:
        """本地策略是上限。票里的 caps 只能更严，不能更松。"""
        return {
            "enabled": list(self.tools.get("enabled") or []),
            "exec_enabled": bool(self.tools.get("exec_enabled", False)),
            "egress_enabled": bool(self.tools.get("egress_enabled", False)),
            "result_max_bytes": int(self.tools.get("result_max_bytes", 8192)),
            "forbid_chained_write": bool(self.tools.get("forbid_chained_write", True)),
        }


def _canonical(obj) -> bytes:
    import json

    return json.dumps(obj, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


def load_config(path: str | None = None) -> Config:
    p = path or os.environ.get("AP_CONFIG", "/etc/agentp/platform.yaml")
    with open(p, "rb") as f:
        raw = yaml.safe_load(f)
    if not isinstance(raw, dict):
        raise SystemExit(f"配置文件格式错误: {p}")
    return Config(raw, p)


def _host_port(url: str) -> str:
    """取 'host:port'，端口缺失时按 scheme 补默认值。

    为什么不直接用 urlparse 的 port：缺省端口会让白名单出现两种写法
    （写了 443 和没写），放行粒度就散了。统一成显式端口，再做集合判断。
    """
    u = urlparse(url)
    host = (u.hostname or "").strip().lower()
    if ":" in host and not host.startswith("["):   # IPv6 用方括号，别切成两半
        return f"[{host}]:{u.port or 443}"
    return f"{host}:{u.port or (443 if u.scheme == 'https' else 80)}"


def _is_private_url(url: str) -> bool:
    """允许回环、私网、容器服务名（无点的短主机名）。"""
    u = urlparse(url)
    host = (u.hostname or "").strip()
    if not host:
        return False
    if host in ("localhost",):
        return True
    try:
        ip = ipaddress.ip_address(host)
        return ip.is_loopback or ip.is_private or ip.is_link_local
    except ValueError:
        pass
    # 主机名：容器网络内的服务名通常不含点；含点的一律要求能解析到私网
    if "." not in host:
        return True
    try:
        resolved = socket.gethostbyname(host)
    except OSError:
        # 解析不了就不放行（离线环境里解析不了 = 真连不上，早失败好过运行时才发现）
        return False
    try:
        ip = ipaddress.ip_address(resolved)
        return ip.is_loopback or ip.is_private
    except ValueError:
        return False
