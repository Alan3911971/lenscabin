"""错误码表。

铁律：错误码是调用方的分支依据，不许笼统 500。
新增码必须同时改这里、01 文档的错误码表、console 的展示映射，三处缺一即视为未完成。
"""

from __future__ import annotations

# code -> (http_status, retryable)
CODES: dict[str, tuple[int, bool]] = {
    # 闸门类
    "QUOTA_EXHAUSTED":          (402, False),  # 本地余额不足，重试无意义
    "TENANT_NOT_PROVISIONED":   (500, False),  # 实例配置错误，不是配额问题
    "DUPLICATE_REQUEST":        (409, False),  # request_id 已存在，禁止重试
    "REQUEST_ID_REQUIRED":      (400, False),
    "BAD_REQUEST":              (400, False),
    # 票据类
    "TICKET_EXPIRED":           (403, False),
    "TICKET_INVALID":           (403, False),
    "TICKET_ROLLBACK":          (403, False),  # rev 不大于本地，旧票重放
    "TICKET_TENANT_MISMATCH":   (403, False),
    "TICKET_CAP_DENIED":        (403, False),  # 票没给这个能力
    "CLOCK_SKEW":               (503, False),
    # 供应商类
    "PROVIDER_BUSY":            (429, True),
    "PROVIDER_ERROR":           (502, True),
    "PROVIDER_NOT_CONFIGURED":  (500, False),
    # 工具类
    "TOOL_DENIED":              (403, False),
    "TOOL_NOT_FOUND":           (404, False),
    "TOOL_SCHEMA_INVALID":      (400, False),
    "TOOL_NEED_HUMAN":          (403, False),
    # 注册期：不满足注册规则一律拒收，不落库（没有 Schema 就没有参数级鉴权）
    "TOOL_REGISTRY_REJECTED":   (400, False),
    # 同一 (租户, 工具名, 版本) 重复注册 —— 要改就升版本号，别就地覆盖
    "TOOL_ALREADY_REGISTERED":  (409, False),
    # 第 3 层是快照：运行中途不允许扩大，重复绑定即拒
    "TOOL_RUN_FROZEN":          (409, False),
    # 链式调用防护：工具结果是不可信输入，同一轮内不得再触发下一次调用
    "TOOL_CHAIN_DENIED":        (403, False),
    # 人审：绑定的是参数摘要而不是工具名
    "TOOL_APPROVAL_NOT_FOUND":  (404, False),
    "TOOL_APPROVAL_MISMATCH":   (409, False),
    "TOOL_APPROVAL_EXPIRED":    (403, False),   # 超时默认拒绝，不是默认通过
    "TOOL_APPROVAL_REJECTED":   (403, False),
    "TOOL_CRED_DENIED":         (500, False),   # 凭据读不到：我方配置问题，不是调用方问题
}


class ApiError(Exception):
    """带错误码的业务异常。message 会原样返回给调用方，不得含内部细节/密钥/堆栈。"""

    def __init__(self, code: str, message: str = "", detail: dict | None = None):
        if code not in CODES:
            raise ValueError(f"未登记的错误码: {code}，请先加进 errors.CODES")
        self.code = code
        self.message = message or code
        self.detail = detail or {}
        super().__init__(f"{code}: {self.message}")

    @property
    def http_status(self) -> int:
        return CODES[self.code][0]

    @property
    def retryable(self) -> bool:
        return CODES[self.code][1]

    def to_payload(self) -> dict:
        p = {"code": self.code, "message": self.message, "retryable": self.retryable}
        if self.detail:
            p["detail"] = self.detail
        return p
