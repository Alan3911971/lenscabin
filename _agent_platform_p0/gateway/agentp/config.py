"""配置单一真源。

铁律（规矩 124 的架构化）：
  1. 只有 config/platform.yaml 一份，禁止再合并环境变量或票内配置来覆盖它。
  2. version 语义：
       - 新 version > 库中 version  -> 接受并落库
       - 新 version == 库中 version -> 仅当内容 sha256 一致才放行（重启场景），否则拒收
       - 新 version <  库中 version -> 拒收，进程不启动
     "== 且 hash 不同" 必须拒收，这正是"供应商二选一被另一份配置反超"的事故形态。
  3. provider.base_url 只能是回环/私网，发现公网地址直接拒绝启动。
     数据面零公网依赖是物理约束，不能靠开发者自觉。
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
    # mock 专用，仅测试用
    mock_delay_ms: int = 0
    mock_fail_rate: float = 0.0
    mock_actual_tokens: int = 0   # >0 时固定消耗值，用于精确验证闸门边界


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
    on_over_estimate: str = "truncate"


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
            on_over_estimate=str(q.get("on_over_estimate", "truncate")),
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
                mock_delay_ms=int(p.get("mock_delay_ms", 0)),
                mock_fail_rate=float(p.get("mock_fail_rate", 0.0)),
                mock_actual_tokens=int(p.get("mock_actual_tokens", 0)),
            )
            self.providers[pc.name] = pc
        self.model_policy = raw.get("model_policy") or {}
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
        for name, p in self.providers.items():
            if p.concurrency < 1:
                raise SystemExit(f"provider {name}: concurrency 必须 >= 1")
            if p.kind == "mock":
                continue
            if not p.base_url:
                raise SystemExit(f"provider {name}: 缺少 base_url")
            if not _is_private_url(p.base_url):
                # 这是硬约束：数据面不允许直连公网模型
                raise SystemExit(
                    f"provider {name}: base_url={p.base_url} 指向非私网地址，"
                    "数据面禁止直连公网（出网必须由客户显式启用 egress 覆盖层并经网关）"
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
