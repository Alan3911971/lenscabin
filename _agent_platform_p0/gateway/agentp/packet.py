"""用量包的构建与签名 —— 离线优先的最后一块拼图。

为什么必须离线导出 + 上行
------------------------------
数据面部署在客户内网，控制面在公网。两者之间**不允许也不保证实时连通**。
所以不能"每次调用都同步往控制面记一笔"，只能：

    本地账本 append-only → 定期聚合成包 → 出箱 → （有网就发，没网就堆着）
    → 控制面幂等验签收包 → 对账

丢包方向必须保证"对客户有利"：
  - 漏发 = 我方少收钱，客户占便宜（可接受，且会因必要性重复计入下个包）
  - 重复计 = 客户被扣两次（**绝对禁止**）→ 靠 (tenant, packet_no) 唯一约束在物理层拦截

seq 的语义
----------
`dp_usage_seq.last_seq` = **已导出的最大 dp_quota_ledger.id**。
不是自增序号而是游标，好处是「导出到哪一行」是自证的：下一包的 from_seq = 上一包 to_seq + 1，
中间不重不漏。断号检测因此可以在两个层面同时成立：
  - 行游标连续（本次 from_seq == 上次 to_seq + 1）
  - 包号连续（packet_no 每次 +1，控制面据此报 409 SEQ_GAP）

★ 只导出终态行（SETTLED/FAILED/REJECTED）。
  RESERVED 行是"钱已扣住但还没定论"，导出它会把未结算的钱当成已消耗报上去，
  一旦后续退款就会多记 —— 这是明确的错误方向（可能对客户不利）。
"""

from __future__ import annotations

import hashlib
import json

from .ticket import b64u_decode, b64u_encode, canonical_json, signing_digest

TERMINAL_STATES = ("SETTLED", "FAILED", "REJECTED")


def payload_sha256(payload: dict) -> str:
    """包体的摘要：签名对象与幂等校验对象都用它，保证两者永远一致。"""
    return hashlib.sha256(canonical_json(payload)).hexdigest()


def build_payload(tenant_code: str, packet_no: int, from_seq: int, to_seq: int,
                  rows: list[tuple], exported_at: str) -> dict:
    """把账本行聚合成脱敏包体。

    脱敏是刻意的：上行的内容是**计数与聚合**，不含任何 prompt/响应/客户数据。
    控制面只需要知道"用了多少"来做结算，不需要知道"用了什么"。
    """
    by_model: dict[tuple[str, str, str], dict] = {}
    totals = {
        "call_count": 0,
        "failed_count": 0,
        "model_tokens": 0,
        "refunded_tokens": 0,
        "rejected_count": 0,
    }

    for r in rows:
        (row_id, _agent_run_id, agent_type, _source, provider, model,
         est_tokens, actual_tokens, state, _created_at, _settled_at) = r
        est = int(est_tokens or 0)
        actual = int(actual_tokens or 0)

        if state == "SETTLED":
            totals["call_count"] += 1
            totals["model_tokens"] += actual
        elif state == "FAILED":
            # 失败=预扣全额退回。退还额要单独报，否则控制面会觉得这笔钱凭空消失
            totals["failed_count"] += 1
            totals["refunded_tokens"] += est
        else:  # REJECTED：闸门阶段就拒了，从未预扣，只在账本留痕
            totals["rejected_count"] += 1

        key = (provider or "", model or "", agent_type or "")
        agg = by_model.setdefault(key, {"call_count": 0, "model_tokens": 0,
                                       "failed_count": 0, "refunded_tokens": 0})
        if state == "SETTLED":
            agg["call_count"] += 1
            agg["model_tokens"] += actual
        elif state == "FAILED":
            agg["failed_count"] += 1
            agg["refunded_tokens"] += est

    return {
        "v": 1,
        "tenant_code": tenant_code,
        "packet_no": packet_no,
        "from_seq": from_seq,
        "to_seq": to_seq,
        "row_count": len(rows),
        "exported_at": exported_at,
        "totals": totals,
        "by_model": [
            {"provider": k[0], "model": k[1], "agent_type": k[2], **v}
            for k, v in sorted(by_model.items())
        ],
    }


# --------------------------------------------------------------- 签名
class PacketSigner:
    """数据面用自己的 Ed25519 私钥给包签名，控制面用预置公钥验。

    为什么不能复用"控制面签票"的那套密钥方向：
      ticket 是控制面 → 数据面，证明"我授权你这么多额度"；
      packet 是数据面 → 控制面，证明"这些用量确实发生在我这里"。
    方向相反，职责相反，密钥自然不能共用。
    """

    def __init__(self, private_key, kid: str):
        self._key = private_key
        self.kid = kid

    @classmethod
    def from_pem(cls, pem: bytes, kid: str) -> "PacketSigner":
        from cryptography.hazmat.primitives.serialization import load_pem_private_key
        from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey

        k = load_pem_private_key(pem, password=None)
        if not isinstance(k, Ed25519PrivateKey):
            raise ValueError("数据面签名密钥必须是 Ed25519 私钥")
        return cls(k, kid)

    def sign(self, payload: dict) -> str:
        return b64u_encode(self._key.sign(signing_digest(payload)))


def verify_signature(public_key, payload: dict, signature: str) -> None:
    """验签失败一律抛异常 —— 收包这边没有"勉强接受"这个选项。"""
    from cryptography.exceptions import InvalidSignature

    try:
        public_key.verify(b64u_decode(signature), signing_digest(payload))
    except InvalidSignature as e:
        raise ValueError("用量包签名无效") from e


def load_verifier(directory: str) -> dict:
    """控制面侧：加载信任的数据面公钥目录（kid -> Ed25519PublicKey）。"""
    import os
    from cryptography.hazmat.primitives.serialization import load_pem_public_key

    out: dict[str, object] = {}
    if not os.path.isdir(directory):
        return out
    for name in sorted(os.listdir(directory)):
        if not (name.endswith(".pem") or name.endswith(".pub")):
            continue
        kid = name.rsplit(".", 1)[0]
        with open(os.path.join(directory, name), "rb") as f:
            out[kid] = load_pem_public_key(f.read())
    return out


def packet_to_wire(payload: dict, signature: str, kid: str | None = None) -> dict:
    """上线的完整报体：控制面存的就是这两个字段 + 自己算出的 sha256。

    ★ kid 必须带（旧版恒为 None 是安全隐患）：
      控制面对 kid=None 的包走"单公钥兼容"路径，**一旦目录里出现第二把公钥**
      （轮换、多实例共用控制面），所有 kid=None 的包立刻变成 KID_REQUIRED 而被拒。
      也就是说，恒发 None 等于把"加第二把钥匙"变成一次全量断服操作。
      带上 kid 后，新增密钥只是"多信任一把"，不影响在飞的包。
    """
    return {
        "tenant_code": payload["tenant_code"],
        "packet_no": payload["packet_no"],
        "from_seq": payload["from_seq"],
        "to_seq": payload["to_seq"],
        "payload": payload,
        "payload_sha256": payload_sha256(payload),
        "signature": signature,
        "kid": kid,
    }


def dumps(payload: dict) -> str:
    return json.dumps(payload, ensure_ascii=False, separators=(",", ":"))
