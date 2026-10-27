"""Provider 适配层。

只支持两类：
  - openai_compatible：内网中转/本地 vLLM 的统一协议（生产用）
  - mock：仅用于验收，能可控地制造延迟与失败

铁律：本模块**不允许**读取任何环境变量里的公网地址，地址只能来自 platform.yaml，
且 config 层已校验必须是回环/私网。出网由客户显式启用 egress 覆盖层决定。
"""

from __future__ import annotations

import json
import random
import time
import urllib.error
import urllib.request

from .config import ProviderCfg


class ProviderFailure(Exception):
    """供应商侧失败。调用方据此退款并返回 PROVIDER_ERROR。"""

    def __init__(self, message: str, retryable: bool = True):
        self.message = message
        self.retryable = retryable
        super().__init__(message)


class ProviderResult:
    def __init__(self, content: str, model: str, actual_tokens: int):
        self.content = content
        self.model = model
        self.actual_tokens = actual_tokens


def estimate_tokens(messages: list[dict]) -> int:
    """粗估输入 token。不追求准，追求**不低估到穿负**：
    中文按 1.5 字符/token、英文按 4 字符/token 的保守混合取 2 字符/token。
    真正的准数由供应商回传的 usage 决定，这里只用于预扣上限。
    """
    chars = 0
    for m in messages or []:
        c = m.get("content")
        if isinstance(c, str):
            chars += len(c)
        elif isinstance(c, list):
            for part in c:
                if isinstance(part, dict) and isinstance(part.get("text"), str):
                    chars += len(part["text"])
    return max(1, chars // 2)


def _read_cred(p: ProviderCfg) -> str:
    """读上游凭据文件。

    ★ 配了 cred_file 却读不到，属于部署故障，必须立刻以不可重试的失败暴露出来，
      而不是"先不带鉴权发一次"——后者表现为上游 401，排障时会一路查到密钥是对的，
      其实是文件没挂进去（权限 600 + 容器非 root 起不来就是这么丢时间的）。
    """
    if not p.cred_file:
        return ""
    try:
        with open(p.cred_file, "r", encoding="utf-8") as f:
            token = f.read().strip()
    except OSError as e:
        raise ProviderFailure(
            f"{p.name}: 读凭据文件失败 {p.cred_file}: {e.strerror}", retryable=False
        ) from e
    if not token:
        raise ProviderFailure(f"{p.name}: 凭据文件为空 {p.cred_file}", retryable=False)
    return token


def invoke(p: ProviderCfg, body: dict) -> ProviderResult:
    if p.kind == "mock":
        return _mock(p, body)
    if p.kind == "openai_compatible":
        return _openai_compatible(p, body)
    raise ProviderFailure(f"不支持的 provider kind={p.kind}", retryable=False)


def _mock(p: ProviderCfg, body: dict) -> ProviderResult:
    if p.mock_delay_ms:
        time.sleep(p.mock_delay_ms / 1000.0)
    if p.mock_fail_rate > 0 and random.random() < p.mock_fail_rate:
        raise ProviderFailure(f"mock provider {p.name} 注入失败", retryable=True)
    msgs = body.get("messages") or []
    content = "mock:" + (msgs[-1].get("content", "")[:40] if msgs else "")
    actual = p.mock_actual_tokens or max(1, len(content) // 2)
    return ProviderResult(content, p.model_default or "mock", actual)


def _openai_compatible(p: ProviderCfg, body: dict) -> ProviderResult:
    url = p.base_url.rstrip("/") + "/chat/completions"
    payload = {
        "model": body.get("model") or p.model_default,
        "messages": body.get("messages") or [],
        "max_tokens": int(body.get("max_tokens") or 512),
        "stream": False,
    }
    for k in ("temperature", "top_p"):
        if body.get(k) is not None:
            payload[k] = body[k]
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    headers = {"Content-Type": "application/json", "Accept": "application/json"}
    token = _read_cred(p)
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, data=data, method="POST", headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=p.timeout_ms / 1000.0) as r:
            raw = r.read()
    except urllib.error.HTTPError as e:
        # 4xx 是请求本身的问题，重试无意义；5xx/429 可重试
        retryable = e.code >= 500 or e.code == 429
        raise ProviderFailure(f"{p.name} HTTP {e.code}", retryable=retryable) from e
    except Exception as e:  # noqa: BLE001  （超时/连接拒绝/解析失败统一归为可重试）
        raise ProviderFailure(f"{p.name} 调用失败: {type(e).__name__}", retryable=True) from e

    try:
        obj = json.loads(raw)
        choice = (obj.get("choices") or [{}])[0]
        content = (choice.get("message") or {}).get("content") or ""
        usage = obj.get("usage") or {}
        actual = usage.get("total_tokens")
        if actual is None:
            actual = estimate_tokens([{"content": content}])
        return ProviderResult(content, payload["model"], int(actual))
    except Exception as e:  # noqa: BLE001
        raise ProviderFailure(f"{p.name} 响应格式异常: {type(e).__name__}", retryable=True) from e
