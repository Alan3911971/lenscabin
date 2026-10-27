"""配额票：签发与验签。

格式（规范 02 第 2 节的落地修正）
--------------------------------
规范正文写的是两段 `b64(payload).b64(sig)`，但同节 2.1 校验流程第 1 条又要求
"取 kid（放在 payload 外的前缀，避免循环依赖）"。两段式无法在验签前拿到 kid，
因为 kid 在 payload 里而验签需要 kid 选公钥 —— 这是个闭环。

落定格式为三段：
    <kid>.<b64url(payload)>.<b64url(sig)>
kid 只含 [A-Za-z0-9_-]，本身不含 "."，所以 split(".", 2) 无歧义。
同时兼容两段式：无 kid 时用调用方指定的默认 kid（仅用于过渡期旧票）。

签名对象 = sha256(canonical_json(payload))，Ed25519。
canonical_json = 键字典序 + 分隔符 (",", ":") + UTF-8 无 BOM + 拒绝浮点数。
拒绝浮点数是关键的：`1.0` 与 `1` 在两种语言里序列化结果不同，
票据里出现浮点就会上演"签了验不过"，而这类 bug 的排查成本极高。
"""

from __future__ import annotations

import base64
import hashlib
import json
import os
import time
from dataclasses import dataclass, field

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import (
    Ed25519PrivateKey,
    Ed25519PublicKey,
)

from .errors import ApiError

CAPS_KEYS = ("model", "tool_read", "tool_write", "tool_exec", "egress")


# ---------------------------------------------------------------- canonical

def canonical_json(obj) -> bytes:
    _reject_float(obj)
    return json.dumps(
        obj, sort_keys=True, separators=(",", ":"), ensure_ascii=False, allow_nan=False
    ).encode("utf-8")


def _reject_float(obj, path: str = "$") -> None:
    if isinstance(obj, float):
        raise ValueError(f"票据/用量包不允许浮点数（{path}）：序列化差异会导致签名不可验证")
    if isinstance(obj, dict):
        for k, v in obj.items():
            _reject_float(v, f"{path}.{k}")
    elif isinstance(obj, (list, tuple)):
        for i, v in enumerate(obj):
            _reject_float(v, f"{path}[{i}]")


def signing_digest(payload: dict) -> bytes:
    return hashlib.sha256(canonical_json(payload)).digest()


# ---------------------------------------------------------------- base64url

def b64u_encode(b: bytes) -> str:
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode("ascii")


def b64u_decode(s: str) -> bytes:
    pad = "=" * (-len(s) % 4)
    return base64.urlsafe_b64decode(s + pad)


# ---------------------------------------------------------------- 票模型

@dataclass
class Ticket:
    kid: str
    v: int
    tenant: str
    ticket_no: str
    rev: int
    period_start: str
    period_end: str
    grace_until: str
    ceiling_token: int
    caps: dict
    iat: str
    exp: str
    payload: dict = field(default_factory=dict)

    @staticmethod
    def from_payload(kid: str, p: dict) -> "Ticket":
        missing = [
            k
            for k in ("v", "tenant", "ticket_no", "rev", "period_end", "grace_until",
                      "ceiling_token", "caps", "iat", "exp")
            if k not in p
        ]
        if missing:
            raise ApiError("TICKET_INVALID", f"票缺少字段: {','.join(missing)}")
        return Ticket(
            kid=kid,
            v=int(p["v"]),
            tenant=str(p["tenant"]),
            ticket_no=str(p["ticket_no"]),
            rev=int(p["rev"]),
            period_start=str(p.get("period_start", "")),
            period_end=str(p["period_end"]),
            grace_until=str(p["grace_until"]),
            ceiling_token=int(p["ceiling_token"]),
            caps={k: bool(v) for k, v in (p.get("caps") or {}).items()},
            iat=str(p["iat"]),
            exp=str(p["exp"]),
            payload=p,
        )


# ---------------------------------------------------------------- 签名 / 验签

def issue_ticket(private_key: Ed25519PrivateKey, kid: str, payload: dict) -> str:
    """控制面签发。payload 里不要放 kid；kid 走前缀。"""
    sig = private_key.sign(signing_digest(payload))
    return f"{kid}.{b64u_encode(canonical_json(payload))}.{b64u_encode(sig)}"


def parse_ticket(text: str, default_kid: str | None = None) -> tuple[str, dict, bytes]:
    text = text.strip()
    parts = text.split(".")
    if len(parts) == 3:
        kid, body, sig = parts
    elif len(parts) == 2 and default_kid:
        kid, (body, sig) = default_kid, parts
    else:
        raise ApiError("TICKET_INVALID", "票格式错误：应为 kid.payload.sig 三段")
    try:
        payload = json.loads(b64u_decode(body))
        raw_sig = b64u_decode(sig)
    except Exception as e:  # noqa: BLE001
        raise ApiError("TICKET_INVALID", f"票解码失败: {type(e).__name__}") from e
    if not isinstance(payload, dict):
        raise ApiError("TICKET_INVALID", "票 payload 必须是对象")
    return kid, payload, raw_sig


class PublicKeyRing:
    """新旧公钥并存，支持轮换期内旧票仍可验（否则轮换当天全客户停服）。"""

    def __init__(self, directory: str):
        self.dir = directory
        self._keys: dict[str, Ed25519PublicKey] = {}
        self.reload()

    def reload(self) -> int:
        self._keys.clear()
        if not os.path.isdir(self.dir):
            return 0
        for fn in sorted(os.listdir(self.dir)):
            if not fn.endswith(".pem"):
                continue
            kid = fn[:-4]
            with open(os.path.join(self.dir, fn), "rb") as f:
                key = serialization.load_pem_public_key(f.read())
            if not isinstance(key, Ed25519PublicKey):
                continue
            self._keys[kid] = key
        return len(self._keys)

    @property
    def kids(self) -> list[str]:
        return sorted(self._keys)

    def get(self, kid: str) -> Ed25519PublicKey:
        k = self._keys.get(kid)
        if k is None:
            raise ApiError("TICKET_INVALID", f"未知 kid={kid}，公钥未随交付包分发")
        return k

    def verify(self, kid: str, payload: dict, sig: bytes) -> None:
        try:
            self.get(kid).verify(sig, signing_digest(payload))
        except InvalidSignature as e:
            raise ApiError("TICKET_INVALID", "票签名验证失败") from e


# ---------------------------------------------------------------- 时间

def now_utc() -> float:
    return time.time()


def parse_ts(s: str) -> float:
    """ISO8601 -> epoch。只接受带时区的形式，避免"本地时间当 UTC"这类静默错误。"""
    from datetime import datetime

    txt = s.strip()
    if txt.endswith("Z"):
        txt = txt[:-1] + "+00:00"
    dt = datetime.fromisoformat(txt)
    if dt.tzinfo is None:
        raise ApiError("TICKET_INVALID", f"时间字段缺少时区: {s}")
    return dt.timestamp()


class ClockGuard:
    """客户机器时间会乱跳。

    - 墙上时钟比票的 iat 早超过 tolerance -> 本地时钟明显落后，拒绝加载（CLOCK_SKEW）
    - 墙上时钟相对单调时钟倒退超过 10 分钟 -> CLOCK_ROLLBACK，进只读
      （NTP 校正造成的几百毫秒回退不算；判据是"超过 10 分钟"）
    """

    ROLLBACK_THRESHOLD_S = 600

    def __init__(self, tolerance_s: int = 300):
        self.tolerance_s = tolerance_s
        self._mono = time.monotonic()
        self._wall = time.time()
        self._rollback_detected = False

    def check_ticket_iat(self, iat: float) -> None:
        if self._wall < iat - self.tolerance_s:
            raise ApiError(
                "CLOCK_SKEW",
                f"本地时钟比票据签发时间早 {int(iat - self._wall)}s，超出容忍 {self.tolerance_s}s",
            )

    def tick(self) -> bool:
        """返回是否检测到时间倒退（并置只读标记）。"""
        mono = time.monotonic()
        wall = time.time()
        mono_elapsed = mono - self._mono
        wall_elapsed = wall - self._wall
        self._mono, self._wall = mono, wall
        drift = wall_elapsed - mono_elapsed
        if drift < -self.ROLLBACK_THRESHOLD_S:
            self._rollback_detected = True
        return self._rollback_detected

    @property
    def rollback_detected(self) -> bool:
        return self._rollback_detected


# ---------------------------------------------------------------- 校验 + caps 交集

@dataclass
class TicketState:
    """票加载后的运行时状态。"""
    ticket: Ticket
    loaded_at: float
    degraded: str          # ok | read_only | locked
    effective_caps: dict

    def allows(self, cap: str) -> bool:
        if self.degraded == "locked":
            return False
        if self.degraded == "read_only" and cap in ("tool_write", "tool_exec", "egress"):
            return False
        return bool(self.effective_caps.get(cap, False))


def intersect_caps(ticket_caps: dict, local_tools: dict) -> dict:
    """票是上限，不是授权：两边取交集，且本地缺席一律视为 false。"""
    enabled = set(local_tools.get("enabled") or [])
    return {
        "model": bool(ticket_caps.get("model", False)),
        "tool_read": bool(ticket_caps.get("tool_read", False)) and bool(enabled),
        "tool_write": bool(ticket_caps.get("tool_write", False)) and bool(enabled),
        "tool_exec": bool(ticket_caps.get("tool_exec", False))
        and bool(local_tools.get("exec_enabled", False)),
        "egress": bool(ticket_caps.get("egress", False))
        and bool(local_tools.get("egress_enabled", False)),
    }


def evaluate_degradation(ticket: Ticket, now: float, on_expired: str) -> str:
    period_end = parse_ts(ticket.period_end)
    grace_until = min(parse_ts(ticket.grace_until), parse_ts(ticket.exp))
    if now <= period_end:
        return "ok"
    if now <= grace_until:
        return "read_only" if on_expired == "read_only" else "locked"
    return "locked"
