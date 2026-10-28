"""用量包上行（出箱 → 控制面）。

★ 本模块最大的正确性要求：**严格按 packet_no 升序串行投递，前一个没 ACK 绝不投下一个。**

理由不是"保守"，是幂等模型决定的：
控制面侧靠 `(tenant_id, packet_no)` 唯一约束做幂等，靠"收到 N 却不是上一个+1"报 409 SEQ_GAP。
如果我方并行/乱序投递，控制面看到的就是真实的断号 —— 它分不清"你顺序错了"和"中间那包丢了"，
而它的处理取向是**停在这等你补包**（刻意设计：跳过断号 = 永久丢账 = 我方账本不完整）。
于是一个纯粹的性能优化（并发投递）会把自己锁死在 409 里。
所以这里宁可慢，也不能乱。

断网期间的取舍
--------------
上行失败**不影响本地记账**——本地账本早就结清明细了，出箱只是"通知控制面"。
所以：
  - 没网 = 包留在 PENDING，堆着；
  - 来网 = 按序把积压全部补投；
  - 重投同一个包 = 控制面返回 ALREADY_APPLIED，我方当成功（幂等，不重复计入）。
这就是"离线优先"成立的原因：控制面挂不影响我服务，控制面恢复也不可能导致重复扣费。
"""

from __future__ import annotations

import json
import time
import urllib.error
import urllib.request

from .packet import packet_to_wire

# 控制面的响应语义，与 docs/agent-platform/01 第 5.3 节一致
HTTP_APPLIED = 201
HTTP_ALREADY = 200
HTTP_SEQ_GAP = 409

TERMINAL_ERROR_CODES = {"PACKET_BAD_SIGNATURE", "PACKET_SHA_MISMATCH", "TENANT_UNKNOWN",
                        "PACKET_TOO_LARGE"}


class SyncOutcome:
    """一轮投递的结果。刻意用值对象而非 dict，方便调用方与 CLI 稳定读取。"""

    def __init__(self):
        self.applied: list[int] = []
        self.already: list[int] = []
        self.failed: list[tuple[int, str]] = []
        self.gap_at: int | None = None
        self.skipped = 0

    @property
    def ok(self) -> bool:
        return not self.failed and self.gap_at is None

    def as_dict(self) -> dict:
        return {"applied": self.applied, "already": self.already,
                "failed": [{"packet_no": p, "error": e} for p, e in self.failed],
                "gap_at": self.gap_at, "skipped": self.skipped, "ok": self.ok}


class Syncer:
    def __init__(self, store, tenant: str, control_url: str, *,
                 timeout: float = 10.0, max_attempts: int = 8,
                 backoff_base: float = 1.5, sleep=time.sleep, signer=None):
        self.store = store
        self.tenant = tenant
        self.control_url = control_url.rstrip("/")
        self.timeout = timeout
        self.max_attempts = max_attempts
        self.backoff_base = backoff_base
        self._sleep = sleep
        # ★ 签名在**投递时**做，而不是只在导出时做。
        #   理由（都是真实会踩的路径，不是洁癖）：
        #   1. 导出时没配 signing_key 的包会以 signature=NULL 落库。若只在导出时签，
        #      这批包永远补不上签名 → 一律 401 → attempts 涨到上限后**队头永久卡死**
        #      （同步是严格升序，一个卡住后面全停），只能手工进库救。
        #   2. 密钥轮换时，历史包只能用新钥重签才发得出去；导出时签死的包没救。
        #   签名对象是 canonical payload，Ed25519 是确定性签名，重签不会改变语义。
        self.signer = signer

    def _signature_for(self, pkt: dict) -> str | None:
        """取本次投递要用的签名：有密钥就现签（并能补签历史包），否则复用库里那份。"""
        if self.signer is not None:
            return self.signer.sign(pkt["payload"])
        return pkt.get("signature")

    # ---------------------------------------------------------- 单次投递
    def push_packet(self, pkt: dict, signature: str | None = None) -> tuple[int, dict]:
        """POST 一个包，返回 (http_code, body)。网络异常原文上抛。"""
        if signature is None:
            signature = pkt.get("signature")
        # kid 由签名密钥决定（文件名推导），控制面据此选公钥；没有密钥时只能留空，
        # 走控制面的"单公钥兼容"路径（多公钥环境下会被拒，故正常部署都带 kid）。
        kid = getattr(self.signer, "kid", None) if self.signer is not None else None
        body = json.dumps(packet_to_wire(pkt["payload"], signature, kid),
                          ensure_ascii=False).encode("utf-8")
        req = urllib.request.Request(
            f"{self.control_url}/api/v1/usage/packets",
            data=body,
            headers={"Content-Type": "application/json",
                     "X-Tenant": self.tenant,
                     "X-Packet-No": str(pkt["packet_no"])},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                raw = resp.read().decode("utf-8") or "{}"
                return resp.status, json.loads(raw)
        except urllib.error.HTTPError as e:
            raw = e.read().decode("utf-8") if e.fp else "{}"
            try:
                return e.code, json.loads(raw or "{}")
            except json.JSONDecodeError:
                return e.code, {}

    def sync_once(self, limit: int = 50) -> SyncOutcome:
        """投递一轮。**遇到第一个失败就停**，后面的包一个都不投（保证不断号）。"""
        outcome = SyncOutcome()
        packets = self.store.pending_packets(self.tenant, limit=limit)
        outcome.skipped = max(0, len(packets) - 0)
        for pkt in packets:
            no = pkt["packet_no"]
            if pkt["attempts"] >= self.max_attempts:
                outcome.failed.append((no, f"已达最大重试次数 {self.max_attempts}，需人工介入"))
                break

            sig = self._signature_for(pkt)
            if not sig:
                # ★ 本地就拦住，绝不发出去：控制面强制验签，发出去必然 401，
                #   而 401 会累加 attempts → 涨满后队头永久卡死。
                #   这不是「可重试」错误，配置修好后重跑即可，所以不碰 attempts。
                outcome.failed.append(
                    (no, "本地无签名密钥（sync.signing_key 未配）：拒绝投递，否则必然 401"))
                break
            if sig != pkt.get("signature"):
                # 现签的签名落到库里：审计口径要与实际发出的一致，
                # 否则事后对账会看到「库里签名 ≠ 控制面收到的签名」而误判被改包。
                self.store.set_packet_signature(pkt["id"], sig)

            self.store.mark_packet_sent(pkt["id"])
            try:
                code, body = self.push_packet(pkt, sig)
            except Exception as e:  # noqa: BLE001 —— 网络类错误统一降级
                self.store.fail_packet(pkt["id"], f"网络不可达: {type(e).__name__}: {e}")
                outcome.failed.append((no, f"网络不可达: {type(e).__name__}: {e}"))
                break

            if code in (HTTP_APPLIED, HTTP_ALREADY):
                self.store.mark_packet_acked(pkt["id"])
                (outcome.applied if code == HTTP_APPLIED else outcome.already).append(no)
                continue

            if code == HTTP_SEQ_GAP:
                # ★ 不把它当 failure —— 已 ACK 的包没丢，是我方/对方视角不一致。
                # 处理方式是停下来告警让人来看，而不是继续投更后面的号把口子撕大。
                self.store.fail_packet(pkt["id"], f"SEQ_GAP: {body}")
                outcome.gap_at = no
                break

            err = body.get("code") or f"HTTP_{code}"
            self.store.fail_packet(pkt["id"], f"控制面拒绝: {err} {body}")
            outcome.failed.append((no, f"控制面拒绝: {err}"))
            break

        outcome.skipped = 0
        return outcome

    # ---------------------------------------------------------- 常驻
    def run_forever(self, interval: float = 60.0, *, max_rounds: int | None = None,
                    on_round=None) -> int:
        """后台常驻。网络断了就按退避慢慢试，**不退出、不丢包**。"""
        rounds = 0
        failures = 0
        while max_rounds is None or rounds < max_rounds:
            out = self.sync_once()
            rounds += 1
            if on_round:
                on_round(rounds, out)
            if out.ok and not out.applied and not out.already:
                failures = 0
            elif not out.ok:
                failures += 1
            else:
                failures = 0
            wait = interval if failures == 0 else min(interval * 6,
                                                      self.backoff_base ** min(failures, 8))
            self._sleep(wait)
        return rounds
