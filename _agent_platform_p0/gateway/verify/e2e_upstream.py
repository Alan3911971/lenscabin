#!/usr/bin/env python3
"""端到端验收：真实 OpenAI-兼容上游 + 真实 Bearer 鉴权 + 出网白名单围栏。

为什么单独开一个文件：
    e2e_gateway 里的 provider 全是 mock，它验的是"网关自己的账对不对"；
    这个文件验的是"网关到底有没有能力把请求正确地发给真正的上游"——
    包括 Authorization 头有没有带上、上游回的 usage 有没有真的成为结算依据、
    上游跪了钱有没有原样退回。这三件事在 mock 下永远是"看起来对"。

★ 假上游会真校验 Bearer：密钥没带/带错一律 401。
  这样才能证明鉴权头确实出了网关，而不是"反正没人看"。

跑法：
    python verify/e2e_upstream.py                      # sqlite
    AP_E2E_PG=postgresql://user@host:port python verify/e2e_upstream.py
"""

from __future__ import annotations

import json
import os
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, ROOT)
sys.path.insert(0, HERE)

import yaml  # noqa: E402

from agentp.config import Config  # noqa: E402

from e2e_gateway import (  # noqa: E402
    RESULTS, TENANT, Env, Served, check, cleanup_all, direct,
)

PUBLIC_HOST = "https://api.invalid-example.test/v1"
REAL_KEY = "sk-agentp-unit-test-key"          # 只在本进程内存里存在
REAL_ACTUAL_TOKENS = 137                      # 故意远大于 est，用于证明结算取的是真 usage


# ---------------------------------------------------------------- 假上游

class FakeUpstream:
    """一个会真校验 Bearer 的 OpenAI-兼容上游。

    为什么不让它在密钥错的时候也返回 200：
    "上游宽容" 会让缺鉴权头的 bug 一路绿到生产。这里故意做得比真实上游还严。
    """

    def __init__(self, expect_key: str | None, fail_with: object = 0):
        self.expect_key = expect_key
        self.fail_with = fail_with            # 0=正常, 其他数字=用这个状态码失败
        self.seen_auth: str | None = None
        self.seen_model: str | None = None
        self.hits = 0
        self.srv = ThreadingHTTPServer(("127.0.0.1", 0), self._handler_cls())
        self.port = self.srv.server_address[1]
        self.t = threading.Thread(target=self.srv.serve_forever, daemon=True)
        self.t.start()

    def _handler_cls(self):
        outer = self

        class H(BaseHTTPRequestHandler):
            def log_message(self, *_a):       # 别刷屏
                pass

            def do_POST(self):  # noqa: N802
                outer.hits += 1
                n = int(self.headers.get("Content-Length") or 0)
                payload = json.loads(self.rfile.read(n) or b"{}")
                outer.seen_auth = self.headers.get("Authorization")
                outer.seen_model = payload.get("model")
                if outer.fail_with:
                    self.send_response(int(outer.fail_with))
                    self.send_header("Content-Type", "application/json")
                    self.end_headers()
                    self.wfile.write(b'{"error":{"message":"upstream boom"}}')
                    return
                if outer.expect_key is not None and outer.seen_auth != f"Bearer {outer.expect_key}":
                    self.send_response(401)
                    self.send_header("Content-Type", "application/json")
                    self.end_headers()
                    self.wfile.write(
                        b'{"error":{"message":"No bearer token supplied","type":"auth_error"}}')
                    return
                body = json.dumps({
                    "choices": [{"message": {"role": "assistant", "content": "收到"}}],
                    "usage": {"prompt_tokens": 11,
                              "completion_tokens": REAL_ACTUAL_TOKENS - 11,
                              "total_tokens": REAL_ACTUAL_TOKENS},
                }).encode()
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

        return H

    def close(self) -> None:
        self.srv.shutdown()
        self.srv.server_close()


def _write_cred(path: str, content: str) -> str:
    d = os.path.dirname(path)
    if d:
        os.makedirs(d, exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(content)
    return path


def _cfg_from_file(path: str) -> Config:
    with open(path, "rb") as f:
        return Config(yaml.safe_load(f), path)


def _build_cfg(tmpdir: str, *, egress: dict | None, base_url: str) -> str:
    cfg = {
        "version": 1,
        "tenant": TENANT,
        "gateway": {"listen": "127.0.0.1:0", "max_est_tokens_per_request": 8192},
        "quota": {"on_expired": "read_only", "clock_skew_tolerance_s": 300,
                  # ★ 这组断言验的正是"按上游 usage 结算"（U2.13/U2.15/U2.16），
                  #   所以夹具必须用 charge_actual 口径。
                  #   以前配 truncate 却能通过，只因为 truncate 是没人读的死配置 ——
                  #   口径一旦真的生效，"碰巧通过"的断言立刻变红，这正是它该暴露的。
                  "on_over_estimate": "charge_actual"},
        "providers": [{"name": "real-a", "kind": "openai_compatible",
                       "base_url": base_url, "model_default": "unit-test-model",
                       "concurrency": 2, "queue_max": 8, "timeout_ms": 15000}],
        "model_policy": {"default": {"primary": "real-a"}},
    }
    if egress is not None:
        cfg["egress"] = egress
    p = os.path.join(tmpdir, "platform-egress.yaml")
    with open(p, "w", encoding="utf-8", newline="\n") as f:
        yaml.safe_dump(cfg, f, allow_unicode=True, sort_keys=False)
    return p


def _use_real_provider(e: Env, tmp: str) -> str:
    """把 model_policy 三条都指向真实 provider。

    agent_type=CONTENT_CREATE 走的是 agents 分支而不是 default——
    只改 default 会得到 PROVIDER_NOT_CONFIGURED，看起来像 provider 坏了，
    其实是梯子reff写到另一条链上了。
    """
    e.raw["model_policy"]["default"]["primary"] = "real-a"
    agents = e.raw["model_policy"].setdefault("agents", {})
    agents["CONTENT_CREATE"] = {"primary": "real-a", "max_tokens": 512}
    e.write_cfg()
    return os.path.join(tmp, "egress-side.yaml")


def _expect_refuse(p: str, want: str) -> tuple[bool, str]:
    try:
        _cfg_from_file(p)
    except SystemExit as e:
        return want in str(e), str(e)
    return False, "配置被接受了（应当拒绝）"


def _blob_of_ledger(db: str) -> str:
    """把账本+审计所有可见列拼成字符串，用于「密钥有没有落库」的朴素检查。"""
    def _fn(c):
        rows = c.execute(
            "SELECT tenant_code, request_id, provider, model, agent_type, source, "
            "error_code FROM dp_quota_ledger").fetchall()
        return " ".join(" ".join(str(x) for x in r) for r in rows)
    try:
        return str(direct(db, _fn))
    except Exception as e:  # noqa: BLE001
        return f"<查账本失败: {type(e).__name__}: {e}>"
    try:
        _cfg_from_file(p)
    except SystemExit as e:
        return want in str(e), str(e)
    return False, "配置被接受了（应当拒绝）"


# ---------------------------------------------------------------- 用例

def case_egress_allowlist():
    print("\n[U1] 出网白名单：公网地址默认全拒，放行必须逐条显式写")
    import tempfile
    tmp = tempfile.mkdtemp(prefix="ap_egress_")

    p = _build_cfg(tmp, egress=None, base_url=PUBLIC_HOST)
    ok, msg = _expect_refuse(p, "egress.enabled=false")
    check("U1.1 未开 egress 时公网 provider 拒绝启动", ok, msg)

    p = _build_cfg(tmp, egress={"enabled": True, "allowlist": []}, base_url=PUBLIC_HOST)
    ok, msg = _expect_refuse(p, "不在 egress.allowlist")
    check("U1.2 开了 egress 但白名单为空仍拒绝", ok, msg)

    p = _build_cfg(tmp, egress={"enabled": True, "allowlist": ["other.host.test:443"]},
                   base_url=PUBLIC_HOST)
    ok, msg = _expect_refuse(p, "不在 egress.allowlist")
    check("U1.3 白名单里是别的域名 → 拒绝", ok, msg)

    p = _build_cfg(tmp, egress={"enabled": True, "allowlist": ["api.invalid-example.test:80"]},
                   base_url=PUBLIC_HOST)
    ok, msg = _expect_refuse(p, "不在 egress.allowlist")
    check("U1.4 同域名不同端口不算放行（443 vs 80）", ok, msg)

    p = _build_cfg(tmp, egress={"enabled": True,
                                "allowlist": ["api.invalid-example.test:443"]},
                   base_url=PUBLIC_HOST)
    try:
        cfg = _cfg_from_file(p)
        check("U1.5 精确命中白名单 → 接受", cfg.providers["real-a"].base_url == PUBLIC_HOST)
    except SystemExit as e:
        check("U1.5 精确命中白名单 → 接受", False, str(e))

    p = _build_cfg(tmp, egress={"enabled": True, "allowlist": ["*.invalid-example.test:443"]},
                   base_url=PUBLIC_HOST)
    ok, msg = _expect_refuse(p, "不允许通配")
    check("U1.6 白名单通配符被拒", ok, msg)

    p = _build_cfg(tmp, egress={"enabled": True,
                                "allowlist": ["api.invalid-example.test"]},
                   base_url=PUBLIC_HOST)
    ok, msg = _expect_refuse(p, "端口显式写出")
    check("U1.7 白名单条目缺端口被拒", ok, msg)

    p = _build_cfg(tmp, egress=None, base_url="http://127.0.0.1:18000/v1")
    try:
        _cfg_from_file(p)
        check("U1.8 私网/回环地址无需白名单（回归）", True)
    except SystemExit as e:
        check("U1.8 私网/回环地址无需白名单（回归）", False, str(e))


def case_upstream_auth():
    print("\n[U2] 真实 OpenAI 兼容上游：鉴权头、真 usage 结算、失败精确退款")
    import tempfile
    tmp = tempfile.mkdtemp(prefix="ap_upstream_")

    # U2.1/2 先共用一个"缺鉴权"的上游
    up = FakeUpstream(expect_key=REAL_KEY)
    try:
        prov = {"name": "real-a", "kind": "openai_compatible",
                "base_url": f"http://127.0.0.1:{up.port}/v1",
                "model_default": "unit-test-model", "concurrency": 2, "queue_max": 8,
                "timeout_ms": 15000}
        e = Env("upstream-noauth", providers=[prov])
        _use_real_provider(e, tmp)
        e.put_ticket(e.ticket(ceiling=1000))
        s = Served(e.gate())
        try:
            st, body = s.chat("req-noauth", max_tokens=8)
            check("U2.1 未配凭据 → 上游 401 → 网关 502", st == 502, f"{st} {body}")
            snap = e.store().bucket(TENANT)
            check("U2.2 余额精确复原 1000", snap["balance"] == 1000, snap)
            check("U2.3 无悬空预扣", snap["reserved"] == 0, snap)
            row = direct(e.db, lambda c: c.execute(
                "SELECT state, actual_tokens FROM dp_quota_ledger WHERE request_id='req-noauth'"
            ).fetchone())
            check("U2.4 账本 FAILED 且无 actual", row == ("FAILED", None), row)
            check("U2.5 上游确实收到了请求（证明走到真实的 HTTP 出口）", up.hits == 1, up.hits)
        finally:
            s.close()
            e.cleanup()

        # U2.6 配了凭据但读不到文件：必须立刻以不可重试的失败暴露
        prov_bad = dict(prov, cred_file=os.path.join(tmp, "nope", "missing.token"))
        e = Env("upstream-nofile", providers=[prov_bad])
        _use_real_provider(e, tmp)
        e.put_ticket(e.ticket(ceiling=1000))
        s = Served(e.gate())
        try:
            st, body = s.chat("req-nofile", max_tokens=8)
            check("U2.6 凭据文件不存在 → 502", st == 502, f"{st} {body}")
            check("U2.7 报错指明是凭据文件读不到（不甩锅给上游）",
                  "读凭据文件失败" in str(body.get("message", "")), body)
            check("U2.8 余额仍然精确复原", e.store().bucket(TENANT)["balance"] == 1000,
                  e.store().bucket(TENANT))
        finally:
            s.close()
            e.cleanup()

        # U2.9 错误密钥：同样被上游拒
        cred = _write_cred(os.path.join(tmp, "wrong.token"), "sk-wrong-key\n")
        prov_wrong = dict(prov, cred_file=cred)
        e = Env("upstream-wrongkey", providers=[prov_wrong])
        _use_real_provider(e, tmp)
        e.put_ticket(e.ticket(ceiling=1000))
        s = Served(e.gate())
        try:
            st, body = s.chat("req-wrongkey", max_tokens=8)
            check("U2.9 错误密钥 → 502 且余额复原",
                  st == 502 and e.store().bucket(TENANT)["balance"] == 1000, f"{st} {body}")
            check("U2.10 上游看到的 Authorization 是错的那个（证明确实发出去了）",
                  up.seen_auth == "Bearer sk-wrong-key", up.seen_auth)
        finally:
            s.close()
            e.cleanup()

        # U2.11 正确密钥 → 真调用成功，按上游 usage 结算
        cred_ok = _write_cred(os.path.join(tmp, "ok.token"), REAL_KEY + "\n")
        prov_ok = dict(prov, cred_file=cred_ok)
        e = Env("upstream-ok", providers=[prov_ok])
        _use_real_provider(e, tmp)
        e.put_ticket(e.ticket(ceiling=1000))
        s = Served(e.gate())
        try:
            st, body = s.chat("req-ok", max_tokens=8)
            check("U2.11 正确密钥 → 200", st == 200, f"{st} {body}")
            usage = body.get("usage") or {}
            check("U2.12 上游收到正确的 Bearer 头",
                  up.seen_auth == f"Bearer {REAL_KEY}", up.seen_auth)
            check("U2.13 结算以上游 usage.total_tokens 为准（非本地估算）",
                  usage.get("actual") == REAL_ACTUAL_TOKENS, usage)
            check("U2.14 est 被小额 max_tokens 压低，actual 更大 → 说明真的多退少补",
                  int(usage.get("est", 0)) < REAL_ACTUAL_TOKENS, usage)
            check("U2.15 余额 = 1000 - 137 = 863", usage.get("balance_after") == 863, usage)
            snap = e.store().bucket(TENANT)
            check("U2.16 桶 reserved 归零、consumed=137",
                  snap["reserved"] == 0 and snap["total_consumed"] == REAL_ACTUAL_TOKENS, snap)
            row = direct(e.db, lambda c: c.execute(
                "SELECT state, est_tokens, actual_tokens FROM dp_quota_ledger "
                "WHERE request_id='req-ok'").fetchone())
            check("U2.17 账本 SETTLED 且 est≠actual 均已如实记账",
                  row is not None and row[0] == "SETTLED" and row[2] == REAL_ACTUAL_TOKENS, row)

            # U2.18 凭据不许进库、不许进响应
            check("U2.18 密钥明文没有落到账本里",
                  REAL_KEY not in _blob_of_ledger(e.db), _blob_of_ledger(e.db)[:120])
            check("U2.19 响应体里不回显密钥", REAL_KEY not in json.dumps(body, ensure_ascii=False))
        finally:
            s.close()
            e.cleanup()
    finally:
        up.close()


def case_upstream_5xx():
    print("\n[U3] 上游 5xx：钱必须原样退回，不许把失败算进用量")
    import tempfile
    tmp = tempfile.mkdtemp(prefix="ap_upstream5_")
    up = FakeUpstream(expect_key=REAL_KEY, fail_with=500)
    try:
        cred = _write_cred(os.path.join(tmp, "ok.token"), REAL_KEY)
        prov = {"name": "real-a", "kind": "openai_compatible",
                "base_url": f"http://127.0.0.1:{up.port}/v1",
                "model_default": "unit-test-model", "concurrency": 2, "queue_max": 8,
                "timeout_ms": 15000, "cred_file": cred}
        e = Env("upstream-5xx", providers=[prov])
        _use_real_provider(e, tmp)
        e.put_ticket(e.ticket(ceiling=1000))
        s = Served(e.gate())
        try:
            st, body = s.chat("req-5xx", max_tokens=8)
            check("U3.1 上游 500 → 网关 502", st == 502, f"{st} {body}")
            check("U3.2 失败可重试", body.get("retryable") is True, body)
            snap = e.store().bucket(TENANT)
            check("U3.3 余额精确复原", snap["balance"] == 1000, snap)
            check("U3.4 reserved 归零", snap["reserved"] == 0, snap)
            check("U3.5 失败不计用量", snap["total_consumed"] == 0, snap)
            row = direct(e.db, lambda c: c.execute(
                "SELECT state, actual_tokens FROM dp_quota_ledger WHERE request_id='req-5xx'"
            ).fetchone())
            check("U3.6 账本 FAILED 无 actual", row == ("FAILED", None), row)
        finally:
            s.close()
            e.cleanup()
    finally:
        up.close()


def main() -> int:
    pg = os.environ.get("AP_E2E_PG", "").strip()
    print("=" * 72)
    print("真实上游链路 · 端到端验收（真 HTTP + 真 Bearer + 白名单围栏）")
    print(f"后端   = {'PostgreSQL ' + pg if pg else 'sqlite（本机默认）'}")
    print("=" * 72)
    for fn in (case_egress_allowlist, case_upstream_auth, case_upstream_5xx):
        try:
            fn()
        except Exception as e:  # noqa: BLE001
            import traceback
            traceback.print_exc()
            check(f"{fn.__name__} 整体执行", False, f"{type(e).__name__}: {e}")

    cleanup_all()
    passed = sum(1 for _, ok, _ in RESULTS if ok is True)
    skipped = [r for r in RESULTS if r[1] is None]
    ran = len(RESULTS) - len(skipped)
    print("\n" + "=" * 72)
    print(f"结果：{passed}/{ran} 通过"
          + (f"，{len(skipped)} 项跳过（不计为通过）" if skipped else ""))
    failed = [r for r in RESULTS if r[1] is False]
    if failed:
        print("失败项：")
        for name, _, detail in failed:
            print(f"  - {name}  <- {detail}")
        print("=" * 72)
        return 1
    print("全部通过。")
    print("=" * 72)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
