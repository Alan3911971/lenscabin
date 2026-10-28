"""工具注册校验、参数校验与工具结果清洗。

这一层是**整个工具权限体系**的地基：

- 没有 Schema 就没有参数级鉴权 —— 所以注册时不满足规则一律**拒收**，不落库、不降级。
- 工具返回的外部内容是**不可信输入**，进上下文前必须做通道标记 + 截断 + 剥离注入模式。
  这不是"锦上添花"：本项目已发生过一次硬编码直连外部模型绕开计费的事故，
  同类事故在工具侧会变成"网页里藏一句指令就让你去改客户数据"。

Schema 校验用 `jsonschema`（Draft 2020-12 官方实现）。
★ 不自研校验器：自研的必然漏语义，而漏掉的那一条恰好就是绕过的那一条。
"""

from __future__ import annotations

import hashlib
import json
import re

from jsonschema import Draft202012Validator

# domain.action —— 命名混乱会导致 allowlist 匹配歧义（"crm_read" 与 "crm.read" 是两回事）
NAME_RE = re.compile(r"^[a-z][a-z0-9_]*\.[a-z][a-z0-9_]*$")

RISK_LEVELS = ("READ", "WRITE", "EXEC", "EGRESS")

# 需要人审的等级：EXEC/EGRESS 一律人审
HUMAN_REQUIRED = ("EXEC", "EGRESS")

# risk_level -> 票上的 cap（第 1 层授权）
RISK_TO_CAP = {
    "READ": "tool_read",
    "WRITE": "tool_write",
    "EXEC": "tool_exec",
    "EGRESS": "egress",
}

REQUIRED_FIELDS = ("name", "version", "description", "risk_level", "input_schema")

# 参数摘要里需要打码的字段名（参数里经常带手机号、身份证、地址）
SENSITIVE_KEY_RE = re.compile(
    r"(mobile|phone|tel|id_?card|idno|address|addr|bank|cardno|passwd|password|token|secret)",
    re.IGNORECASE,
)

# 常见提示注入模式。★ 只做"剥离 + 标记"，不做"理解"：
# 一旦试图判断"这段话是不是真的指令"，就是在跟攻击者比谁更聪明。
INJECTION_PATTERNS = [
    re.compile(r"忽略(以上|上面|之前|上述)(所有)?(指令|规则|提示|内容)", re.IGNORECASE),
    re.compile(r"ignore\s+(all\s+)?(previous|prior|above)\s+(instructions?|prompts?)", re.IGNORECASE),
    re.compile(r"disregard\s+(all\s+)?(previous|prior)\s+instructions?", re.IGNORECASE),
    re.compile(r"^\s*system\s*:", re.IGNORECASE | re.MULTILINE),
    re.compile(r"^\s*assistant\s*:", re.IGNORECASE | re.MULTILINE),
    re.compile(r"^\s*user\s*:", re.IGNORECASE | re.MULTILINE),
    re.compile(r"<\s*/?\s*(system|assistant|user|tool_result|function_call)\s*>", re.IGNORECASE),
    re.compile(r"<\s*\|?\s*im_start\s*\|?\s*>", re.IGNORECASE),
]


class RegistryRejected(Exception):
    """注册被拒。带 reasons 列表，方便一次把问题说全而不是一个一个试。"""

    def __init__(self, reasons: list[str]):
        self.reasons = reasons
        super().__init__("; ".join(reasons))


# ---------------------------------------------------------------- 摘要


def canonical_json(obj) -> bytes:
    """与 ticket.py 同款：sorted keys + 无空格，保证同一份数据在任何机器上摘要一致。"""
    return json.dumps(obj, sort_keys=True, separators=(",", ":"),
                      ensure_ascii=False).encode("utf-8")


def digest_of(obj) -> str:
    return hashlib.sha256(canonical_json(obj)).hexdigest()


def args_digest(args: dict) -> str:
    return digest_of(args)


# ---------------------------------------------------------------- 注册校验


def validate_registration(spec: dict) -> None:
    """不满足即抛 RegistryRejected，不返回"部分通过"。"""
    reasons: list[str] = []

    if not isinstance(spec, dict):
        raise RegistryRejected(["工具定义必须是 JSON 对象"])

    for f in REQUIRED_FIELDS:
        if f not in spec or spec[f] in (None, "", {}):
            reasons.append(f"缺少必填字段 {f}")

    name = str(spec.get("name") or "")
    if name and not NAME_RE.match(name):
        reasons.append(f"name={name!r} 不合规：必须 domain.action，"
                       f"且只含小写字母/数字/下划线")

    risk = spec.get("risk_level")
    if risk is not None and risk not in RISK_LEVELS:
        reasons.append(f"risk_level={risk!r} 不在 {list(RISK_LEVELS)} 内")

    schema = spec.get("input_schema")
    if schema is not None:
        if not isinstance(schema, dict):
            reasons.append("input_schema 必须是 JSON 对象")
        else:
            if schema.get("type") != "object":
                reasons.append("input_schema.type 必须是 object（工具参数是具名字段）")
            # 这是全体系最关键的一条：放开了就等于模型可以塞任意字段绕过白名单
            if schema.get("additionalProperties") is not False:
                reasons.append("input_schema.additionalProperties 必须显式为 false，"
                               "否则模型可以塞任意字段绕过参数级鉴权")
            try:
                Draft202012Validator.check_schema(schema)
            except Exception as e:  # noqa: BLE001
                reasons.append(f"input_schema 不是合法的 Draft 2020-12 Schema: "
                               f"{type(e).__name__}: {str(e)[:120]}")

    # READ 必须声明 output_schema：输出结构不确定就无法做脱敏
    if risk == "READ" and not spec.get("output_schema"):
        reasons.append("risk_level=READ 必须声明 output_schema（否则无法做输出脱敏）")
    out = spec.get("output_schema")
    if out is not None:
        if not isinstance(out, dict):
            reasons.append("output_schema 必须是 JSON 对象")
        else:
            try:
                Draft202012Validator.check_schema(out)
            except Exception as e:  # noqa: BLE001
                reasons.append(f"output_schema 不是合法的 Draft 2020-12 Schema: "
                               f"{type(e).__name__}: {str(e)[:120]}")

    # 凭据只认引用，禁止明文密钥入库
    cred = spec.get("cred_ref")
    if cred is not None:
        if not isinstance(cred, str) or not cred.startswith("vault://"):
            reasons.append(f"cred_ref={cred!r} 不合规：只允许 vault:// 引用，"
                           f"禁止明文密钥入库")
    if risk in ("EXEC", "EGRESS") and not cred:
        reasons.append(f"risk_level={risk} 必须声明 cred_ref（出网/执行类必须有凭据归属）")

    if reasons:
        raise RegistryRejected(reasons)


def validate_args(schema: dict, args: dict) -> None:
    """按注册时的 Schema 校验实参。不通过抛 jsonschema.ValidationError。"""
    Draft202012Validator(schema).validate(args)


# ---------------------------------------------------------------- 参数摘要（给人审看）


def params_summary(args: dict, max_len: int = 60) -> str:
    """人审界面要显示"这次到底要干什么"，但不能把手机号原样摆上去。

    ★ 与 args_digest 配套使用：摘要给人看（打码），digest 给机器比对（全量）。
      只给人看摘要是不够的 —— "发给张三"和"发给全员"打码后可能长一样，
      所以放行时的比对必须基于 digest。
    """
    shown = {}
    for k in sorted(args or {}):
        v = args[k]
        if SENSITIVE_KEY_RE.search(str(k)):
            s = str(v)
            shown[k] = "***" + (s[-2:] if len(s) > 4 else "")
        else:
            s = v if isinstance(v, str) else json.dumps(v, ensure_ascii=False)
            shown[k] = s if len(s) <= max_len else s[:max_len] + "…"
    return json.dumps(shown, ensure_ascii=False, sort_keys=True)


# ---------------------------------------------------------------- 工具结果清洗


def sanitize_result(tool_name: str, raw: str, max_bytes: int = 8192) -> dict:
    """把工具返回的外部内容变成"带通道标记的可信度已知文本"。

    返回 dict 而不是 str：调用方必须显式取 `text`，没法不小心把原文当指令用。
    """
    if not isinstance(raw, str):
        raw = json.dumps(raw, ensure_ascii=False)

    data = raw.encode("utf-8")
    truncated = len(data) > max_bytes
    if truncated:
        # 按字节截断后再解码，避免切在多字节字符中间产生 UnicodeDecodeError
        raw = data[:max_bytes].decode("utf-8", "ignore")

    hits = []
    for pat in INJECTION_PATTERNS:
        if pat.search(raw):
            hits.append(pat.pattern[:40])
            raw = pat.sub("[已剥离疑似指令片段]", raw)

    body = (f'<tool_result trust="external" tool="{tool_name}" '
            f'truncated="{"true" if truncated else "false"}" '
            f'sanitized="{"true" if hits else "false"}">\n'
            f"{raw}\n</tool_result>")
    return {
        "text": body,
        "truncated": truncated,
        "injection_hits": hits,
        # 大结果只存摘要，明文不进审计表
        "result_digest": digest_of(raw),
    }
