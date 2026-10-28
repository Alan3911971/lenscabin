#!/usr/bin/env python3
"""端到端验收：起真实 HTTP 服务 + 真实 Ed25519 票 + 真实并发。

不用单元测试框架，因为要证明的是"整条链路在并发下的行为"，
而不是"某个函数返回了什么"。每条断言都对应一条不可放宽的验收判据。

跑法：  python verify/e2e_gateway.py
"""

from __future__ import annotations

import http.client
import json
import os
import shutil
import sqlite3
import sys
import tempfile
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, ROOT)

import yaml  # noqa: E402
from cryptography.hazmat.primitives import serialization  # noqa: E402
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey  # noqa: E402

from agentp.config import Config  # noqa: E402
from agentp.errors import ApiError  # noqa: E402
from agentp.gate import GateService, TicketManager  # noqa: E402
from agentp.server import make_server  # noqa: E402
from agentp.store import Store, iso  # noqa: E402
from agentp.ticket import ClockGuard, PublicKeyRing, issue_ticket  # noqa: E402

SCHEMA = os.path.join(os.path.dirname(ROOT), "init", "001_schema.sql")
TENANT = "acme"
KID = "k1"

RESULTS: list[tuple[str, bool | None, str]] = []   # None = SKIP（环境不具备，非通过）

# 所有创建过的 Env，用于兜底清理。
# 为什么需要兜底：某个用例中途抛异常时，它后面的 cleanup() 不会执行，
# PG 后端下就会残留一个测试库（T7 就漏过一次，连跑几轮堆了 7 个 ap_expiry_* 库）。
# 修一个漏点不够——只要还有"异常路径"，就得有统一兜底。
_ALL_ENVS: list = []


def check(name: str, cond: bool, detail: object = "") -> None:
    RESULTS.append((name, bool(cond), str(detail)))
    print(("  PASS  " if cond else "  FAIL  ") + name + ("" if cond else f"   <- {detail}"))


def skip(name: str, reason: str = "") -> None:
    """环境不具备时明确跳过，绝不记成 PASS。

    本项目吃过"用 computed 样式判断字体渲染"这种假阳性的亏：
    验证工具有个毛病，比被测代码有 bug 更危险——它会让人以为已经验过了。
    """
    RESULTS.append((name, None, reason))
    print("  SKIP  " + name + (f"   <- {reason}" if reason else ""))


def _pg_has_extension(dsn: str, ext: str = "vector") -> bool:
    try:
        import psycopg

        with psycopg.connect(dsn, autocommit=True) as c:
            return bool(c.execute(
                "SELECT 1 FROM pg_available_extensions WHERE name = %s", (ext,)
            ).fetchone())
    except Exception:  # noqa: BLE001
        return False


def iso_after(**kw) -> str:
    dt = datetime.now(timezone.utc) + timedelta(**kw)
    return dt.strftime("%Y-%m-%dT%H:%M:%SZ")


# ---------------------------------------------------------------- 工作区

class Env:
    def __init__(self, name: str, providers: list[dict] | None = None,
                 tool_exec_local: bool = False):
        self.dir = tempfile.mkdtemp(prefix=f"ap_{name}_")
        self.tickets = os.path.join(self.dir, "tickets")
        self.pubkeys = os.path.join(self.dir, "pubkeys")
        os.makedirs(self.tickets)
        os.makedirs(self.pubkeys)

        # 后端选择：设 AP_E2E_PG=postgresql://user@host:port 即在真实 PostgreSQL 上跑
        # 同一套断言。这是「同构」的唯一硬证明——sqlite 下全绿不能说明 PG 也对。
        self.pg_admin = os.environ.get("AP_E2E_PG", "").strip().rstrip("/")
        self._store: Store | None = None
        if self.pg_admin:
            self.is_pg = True
            self.pg_db = f"ap_{name}_{os.urandom(3).hex()}"
            _pg_create_db(self.pg_admin, self.pg_db)
            self.dsn = f"{self.pg_admin}/{self.pg_db}"
            self.db = self.dsn          # direct() 靠前缀判断后端
        else:
            self.is_pg = False
            self.pg_db = ""
            self.db = os.path.join(self.dir, "ap.db").replace("\\", "/")
            self.dsn = f"sqlite:///{self.db}"

        self.key = Ed25519PrivateKey.generate()
        _ALL_ENVS.append(self)
        with open(os.path.join(self.pubkeys, f"{KID}.pem"), "wb") as f:
            f.write(self.key.public_key().public_bytes(
                encoding=serialization.Encoding.PEM,
                format=serialization.PublicFormat.SubjectPublicKeyInfo,
            ))
        self.cfg_path = os.path.join(self.dir, "platform.yaml")
        self.raw = {
            "version": 1,
            "tenant": TENANT,
            "gateway": {"listen": "127.0.0.1:0", "request_timeout_ms": 30000,
                        "max_est_tokens_per_request": 8192, "reserved_sweep_after_s": 60},
            "quota": {"on_expired": "read_only", "clock_skew_tolerance_s": 300,
                      "on_over_estimate": "charge_actual"},
            "providers": providers or [self.mock_provider()],
            "model_policy": {"default": {"primary": "mock-a"},
                             "agents": {"CONTENT_CREATE": {"primary": "mock-a", "max_tokens": 512}}},
            "tools": {"enabled": ["crm.read_contact"], "exec_enabled": tool_exec_local,
                      "egress_enabled": False},
        }
        self.write_cfg()

    def mock_provider(self, **over) -> dict:
        p = {"name": "mock-a", "kind": "mock", "model_default": "mock-1",
             "concurrency": 64, "queue_max": 256, "queue_timeout_ms": 5000,
             "mock_delay_ms": 0, "mock_actual_tokens": 2,
             "breaker": {"error_rate": 0.5, "window_s": 60, "open_s": 5}}
        p.update(over)
        return p

    def write_cfg(self) -> None:
        with open(self.cfg_path, "w", encoding="utf-8") as f:
            yaml.safe_dump(self.raw, f, allow_unicode=True, sort_keys=False)

    def ticket(self, rev: int = 7, ceiling: int = 1000,
               period_end: str | None = None, grace_until: str | None = None,
               caps: dict | None = None, ticket_no: str | None = None,
               period_start: str | None = None) -> str:
        payload = {
            "v": 1, "tenant": TENANT,
            "ticket_no": ticket_no or f"T-{rev:04d}",
            "rev": rev,
            "period_start": period_start or iso_after(days=-1),
            "period_end": period_end or iso_after(days=30),
            "grace_until": grace_until or iso_after(days=37),
            "ceiling_token": ceiling,
            "caps": caps or {"model": True, "tool_read": True, "tool_write": False,
                             "tool_exec": False, "egress": False},
            "iat": iso_after(minutes=-1),
            "exp": grace_until or iso_after(days=37),
        }
        return issue_ticket(self.key, KID, payload)

    def put_ticket(self, text: str, fname: str = "t.ticket") -> None:
        with open(os.path.join(self.tickets, fname), "w", encoding="utf-8", newline="\n") as f:
            f.write(text)

    def store(self) -> Store:
        if self._store is None:
            s = Store(self.dsn)
            # 本机是官方 PG 裸包，没有 pgvector；生产镜像 pgvector/pgvector:pg16 自带。
            # 只在验证时允许缺失，且必须打印出来——不能静默当作装好了。
            s.ensure_schema(SCHEMA, allow_missing_extensions=self.is_pg)
            if s.missing_extensions:
                print(f"  NOTE  后端缺扩展已跳过：{s.missing_extensions}（生产镜像自带，不影响账本断言）")
            self._store = s
        return self._store

    def gate(self) -> GateService:
        cfg = Config(self.raw, self.cfg_path)
        st = self.store()
        clock = ClockGuard(cfg.quota.clock_skew_tolerance_s)
        ring = PublicKeyRing(self.pubkeys)
        tm = TicketManager(cfg, st, ring, clock)
        tm.load_from_dir(self.tickets)
        return GateService(cfg, st, tm, clock)

    def cleanup(self) -> None:
        """幂等清理：关池 -> 删库 -> 删临时目录。重复调用安全。"""
        if getattr(self, "_cleaned", False):
            return
        self._cleaned = True
        if self._store is not None:
            self._store.close()
            self._store = None
        if self.is_pg and self.pg_db:
            _pg_drop_db(self.pg_admin, self.pg_db)
        shutil.rmtree(self.dir, ignore_errors=True)


def cleanup_all() -> None:
    for e in _ALL_ENVS:
        try:
            e.cleanup()
        except Exception as err:  # noqa: BLE001
            print(f"  WARN  清理 {getattr(e, 'pg_db', '?')} 失败：{type(err).__name__}: {err}")


class Served:
    def __init__(self, gate: GateService):
        self.srv = make_server(gate, "127.0.0.1:0")
        self.host, self.port = self.srv.server_address[:2]
        self.t = threading.Thread(target=self.srv.serve_forever, daemon=True)
        self.t.start()

    def post(self, headers: dict, body: dict, timeout: float = 60):
        c = http.client.HTTPConnection(self.host, self.port, timeout=timeout)
        h = {"Content-Type": "application/json"}
        h.update(headers)
        c.request("POST", "/internal/v1/chat", json.dumps(body).encode(), h)
        r = c.getresponse()
        data = r.read()
        c.close()
        return r.status, (json.loads(data) if data else {})

    def chat(self, request_id: str, max_tokens: int = 1, text: str = "hi",
             timeout: float = 60):
        return self.post(
            {"X-Tenant": TENANT, "X-Request-Id": request_id},
            {"agent_type": "CONTENT_CREATE", "source": "PIPELINE",
             "messages": [{"role": "user", "content": text}], "max_tokens": max_tokens},
            timeout=timeout,
        )

    def get(self, path: str, timeout: float = 10):
        c = http.client.HTTPConnection(self.host, self.port, timeout=timeout)
        c.request("GET", path, headers={})
        r = c.getresponse()
        data = r.read()
        c.close()
        try:
            return r.status, (json.loads(data) if data else {})
        except Exception:  # noqa: BLE001
            return r.status, {"_raw": data[:200].decode("utf-8", "replace")}

    def close(self) -> None:
        self.srv.shutdown()
        self.srv.server_close()


# ---------------------------------------------------------------- PG 辅助

def _pg_url(base: str, db: str) -> str:
    return f"{base.rstrip('/')}/{db}"


def _pg_create_db(base: str, db: str) -> None:
    import psycopg

    with psycopg.connect(_pg_url(base, "postgres"), autocommit=True) as c:
        c.execute(f'DROP DATABASE IF EXISTS "{db}" WITH (FORCE)')
        c.execute(f'CREATE DATABASE "{db}"')


def _pg_drop_db(base: str, db: str) -> None:
    import psycopg

    try:
        # WITH (FORCE) 关掉残留连接，否则 DROP 会因 "is being accessed by other users" 失败
        with psycopg.connect(_pg_url(base, "postgres"), autocommit=True) as c:
            c.execute(f'DROP DATABASE IF EXISTS "{db}" WITH (FORCE)')
    except Exception as e:  # noqa: BLE001
        print(f"  WARN  清理测试库 {db} 失败：{type(e).__name__}: {e}")


class _QsConn:
    """把 `?` 占位符转成 `%s` 的 psycopg 连接包装。

    这样所有 direct() 断言用例只有一份（用 `?` 写），在 PG 上自动适配。
    `commit()` 做成 no-op：psycopg 在 autocommit 下不需要，但用例里写了。
    """

    def __init__(self, raw):
        self.raw = raw

    def execute(self, sql: str, params=()):
        return self.raw.execute(sql.replace("?", "%s"), params)

    def commit(self) -> None:  # noqa: D401, ANN201
        return None


def direct(target, fn):
    """直连查账，绕开服务层，确认落库真的对。

    sqlite 传文件路径；PG 传 DSN（靠 `postgres` 前缀区分）。
    """
    if isinstance(target, str) and target.startswith("postgres"):
        import psycopg

        with psycopg.connect(target, autocommit=True) as raw:
            return fn(_QsConn(raw))
    c = sqlite3.connect(target, timeout=30)
    try:
        return fn(c)
    finally:
        c.close()


# ---------------------------------------------------------------- 用例

def case_basic():
    print("\n[T1] 正常调用：闸门 -> 预扣 -> 调用 -> 结算")
    e = Env("basic")
    e.put_ticket(e.ticket(ceiling=1000))
    s = Served(e.gate())
    try:
        st, body = s.chat("req-1")
        check("T1.1 返回 200", st == 200, f"{st} {body}")
        check("T1.2 est 由 max_tokens+输入估算得出", body.get("usage", {}).get("est") == 2,
              body.get("usage"))
        check("T1.3 actual 取自供应商 usage", body.get("usage", {}).get("actual") == 2,
              body.get("usage"))
        check("T1.4 余额 1000-2=998", body.get("usage", {}).get("balance_after") == 998,
              body.get("usage"))

        snap = e.store().bucket(TENANT)
        check("T1.5 桶 balance=998", snap["balance"] == 998, snap)
        check("T1.6 total_consumed=2", snap["total_consumed"] == 2, snap)
        check("T1.7 reserved 归零（没有悬空预扣）", snap["reserved"] == 0, snap)

        row = direct(e.db, lambda c: c.execute(
            "SELECT state, est_tokens, actual_tokens FROM dp_quota_ledger "
            "WHERE request_id='req-1'").fetchone())
        check("T1.8 账本 SETTLED 且金额正确", row == ("SETTLED", 2, 2), row)
    finally:
        s.close()
        e.cleanup()


def case_billing_policy():
    """计费口径：charge_actual（按上游真实 usage 全额）vs truncate（让利封顶）。

    ★ 这个用例存在的理由：`on_over_estimate` 曾经是**死配置** ——
      配着 "truncate" 却没有任何代码读取，运维以为"超出估算不收"，实际收全额。
      现在它真的生效，所以两种口径都要有断言钉死。
    """
    print("\n[T1b] 计费口径：charge_actual / truncate 各自的行为")
    # --- charge_actual：实收 = 上游 usage ---
    e = Env("bill_actual")
    e.put_ticket(e.ticket(ceiling=1000))
    e.raw["quota"]["on_over_estimate"] = "charge_actual"
    e.raw["providers"] = [e.mock_provider(mock_actual_tokens=500)]
    e.write_cfg()
    s = Served(e.gate())
    try:
        st, body = s.chat("bill-actual-1", max_tokens=32, text="hi")
        u = body.get("usage", {})
        check("T1b.1 charge_actual：实收 = 上游 usage（500）",
              st == 200 and u.get("actual") == 500, u)
        check("T1b.2 charge_actual：upstream_actual 也报 500",
              u.get("upstream_actual") == 500, u)
        check("T1b.3 charge_actual：口径回显在响应里",
              u.get("on_over_estimate") == "charge_actual", u)
        snap = e.store().bucket(TENANT)
        check("T1b.4 桶实扣 500（不是估算）", snap["total_consumed"] == 500, snap)
        row = direct(e.db, lambda c: c.execute(
            "SELECT actual_tokens FROM dp_quota_ledger WHERE request_id='bill-actual-1'"
        ).fetchone())
        check("T1b.5 ★ 账本记的是实收（500）→ 账实相符", row[0] == 500, row)
    finally:
        s.close()
        e.cleanup()

    # --- truncate：实收 = 估算额（超出的我方承担）---
    e = Env("bill_trunc")
    e.put_ticket(e.ticket(ceiling=1000))
    e.raw["quota"]["on_over_estimate"] = "truncate"
    e.raw["providers"] = [e.mock_provider(mock_actual_tokens=500)]
    e.write_cfg()
    s = Served(e.gate())
    try:
        st, body = s.chat("bill-trunc-1", max_tokens=32, text="hi")
        u = body.get("usage", {})
        est = u.get("est")
        check("T1b.6 truncate：实收 = 估算额（不收超出部分）",
              st == 200 and u.get("actual") == est, u)
        check("T1b.7 truncate：上游报了多少仍如实可见",
              u.get("upstream_actual") == 500, u)
        check("T1b.8 truncate：标了 truncated", u.get("truncated") is True, u)
        snap = e.store().bucket(TENANT)
        check("T1b.9 桶实扣 = 估算额（超出部分我方承担）",
              snap["total_consumed"] == est, snap)
        row = direct(e.db, lambda c: c.execute(
            "SELECT actual_tokens FROM dp_quota_ledger WHERE request_id='bill-trunc-1'"
        ).fetchone())
        check("T1b.10 ★ 账本记实收 → 账实相符", row[0] == est, row)
        total = direct(e.db, lambda c: c.execute(
            "SELECT COALESCE(SUM(actual_tokens),0) FROM dp_quota_ledger "
            "WHERE state='SETTLED'").fetchone())[0]
        check("T1b.11 ★ 不变量：sum(账本实收) == 桶 total_consumed",
              int(total) == int(snap["total_consumed"]), (total, snap["total_consumed"]))
    finally:
        s.close()
        e.cleanup()


def case_idempotent():
    print("\n[T2] 重复 request_id：只扣一次，返回 409")
    e = Env("dup")
    e.put_ticket(e.ticket(ceiling=1000))
    s = Served(e.gate())
    try:
        s.chat("req-dup")
        st, body = s.chat("req-dup")
        check("T2.1 重复请求返回 409", st == 409, f"{st} {body}")
        check("T2.2 错误码 DUPLICATE_REQUEST", body.get("code") == "DUPLICATE_REQUEST", body)
        check("T2.3 余额只扣一次（998）", e.store().bucket(TENANT)["balance"] == 998,
              e.store().bucket(TENANT))
        n = direct(e.db, lambda c: c.execute(
            "SELECT COUNT(*) FROM dp_quota_ledger WHERE request_id='req-dup'").fetchone()[0])
        check("T2.4 账本只有一行", n == 1, n)
    finally:
        s.close()
        e.cleanup()


def _pg_conn_sampler(dsn: str, stop: threading.Event, out: list[int]) -> None:
    """并发期间采样本库连接数，用来证明连接池真的把连接数压住了。

    「200 并发没报错」不等于「连接池生效」——连接复用快的时候，
    每线程新开连接也未必撞上 max_connections。只有峰值能说明问题。
    """
    import psycopg

    try:
        with psycopg.connect(dsn, autocommit=True) as c:
            while not stop.is_set():
                n = c.execute(
                    "SELECT count(*) FROM pg_stat_activity "
                    "WHERE datname = current_database()"
                ).fetchone()[0]
                out.append(int(n))
                time.sleep(0.01)
    except Exception:  # noqa: BLE001
        return


def case_no_oversell():
    print("\n[T3] 200 并发 × 余额仅够 50 次：不超卖、不穿负")
    e = Env("oversell")
    e.put_ticket(e.ticket(ceiling=100))   # 每次净扣 2 -> 恰好 50 次
    s = Served(e.gate())
    pool_max = int(os.environ.get("AP_PG_POOL_MAX", "16"))
    samples: list[int] = []
    stop_ev = threading.Event()
    sampler = None
    try:
        if e.is_pg:
            sampler = threading.Thread(
                target=_pg_conn_sampler, args=(e.dsn, stop_ev, samples), daemon=True)
            sampler.start()
        t0 = time.time()
        with ThreadPoolExecutor(max_workers=120) as ex:
            futs = [ex.submit(s.chat, f"c-{i}") for i in range(200)]
            outs = [f.result() for f in futs]
        elapsed = time.time() - t0
        codes = {}
        for st, _ in outs:
            codes[st] = codes.get(st, 0) + 1
        snap = e.store().bucket(TENANT)
        check("T3.1 成功恰好 50 次", codes.get(200, 0) == 50, codes)
        check("T3.2 其余全部 402", codes.get(402, 0) == 150, codes)
        check("T3.3 无 5xx（并发下不许崩）",
              not any(c >= 500 for c in codes), codes)
        check("T3.4 余额归零", snap["balance"] == 0, snap)
        check("T3.5 reserved 归零", snap["reserved"] == 0, snap)
        check("T3.6 累计消耗 = 100（不超卖）", snap["total_consumed"] == 100, snap)
        neg = direct(e.db, lambda c: c.execute(
            "SELECT COUNT(*) FROM dp_quota_bucket WHERE balance < 0").fetchone()[0])
        check("T3.7 物理上不存在负余额", neg == 0, neg)
        if e.is_pg:
            peak = max(samples) if samples else -1
            # 余量 4 的构成（原来写 +2，实测会偶发 19 亮红灯 —— 见坑 2026-10-28-09）：
            #   采样连接 1 + 并发期 direct() 断言连接最多 2 + 非池化的管理读 1
            # ★ 但绝对上限不是这条断言的重点：它只能证明"没爆"，证明不了"池生效"。
            #   真正的判据是下面那条比值 —— 120 并发若每线程开连接，峰值会奔着 120 去。
            check(f"T3.8 并发期 PG 连接峰值 {peak} <= {pool_max + 4}（连接池生效）",
                  peak >= 1 and peak <= pool_max + 4,
                  f"peak={peak} samples={len(samples)} workers=120 pool_max={pool_max}")
            check("T3.9 峰值远小于并发数（连接没有随线程线性增长）",
                  peak >= 1 and peak <= 120 // 4,
                  f"peak={peak} workers=120 —— 接近 120 说明连接池没生效")
        print(f"        （200 并发耗时 {elapsed:.2f}s）")
    finally:
        stop_ev.set()
        if sampler is not None:
            sampler.join(timeout=3)
        s.close()
        e.cleanup()


def case_provider_failure():
    print("\n[T4] 供应商失败：精确退款、账本 FAILED、余额复原")
    p = {"name": "mock-a", "kind": "mock", "model_default": "mock-1",
         "concurrency": 4, "queue_max": 4, "mock_fail_rate": 1.0,
         "breaker": {"error_rate": 0.99, "window_s": 60, "open_s": 5}}
    e = Env("provfail", providers=[p])
    e.put_ticket(e.ticket(ceiling=1000))
    s = Served(e.gate())
    try:
        st, body = s.chat("req-fail")
        check("T4.1 返回 502", st == 502, f"{st} {body}")
        check("T4.2 错误码 PROVIDER_ERROR", body.get("code") == "PROVIDER_ERROR", body)
        check("T4.3 错误可重试", body.get("retryable") is True, body)
        snap = e.store().bucket(TENANT)
        check("T4.4 余额精确复原到 1000", snap["balance"] == 1000, snap)
        check("T4.5 reserved 归零", snap["reserved"] == 0, snap)
        check("T4.6 失败不计量", snap["total_consumed"] == 0, snap)
        row = direct(e.db, lambda c: c.execute(
            "SELECT state, actual_tokens FROM dp_quota_ledger WHERE request_id='req-fail'"
        ).fetchone())
        check("T4.7 账本 FAILED 且无 actual", row == ("FAILED", None), row)

        st2, body2 = s.chat("req-fail-2")
        check("T4.8 连续失败也不会累积占用额度",
              e.store().bucket(TENANT)["balance"] == 1000, e.store().bucket(TENANT))
    finally:
        s.close()
        e.cleanup()


def case_provider_busy():
    print("\n[T5] 并发许可：1 并发 + 0 队列 -> 其余 429，且不扣费")
    p = {"name": "mock-a", "kind": "mock", "model_default": "mock-1",
         "concurrency": 1, "queue_max": 0, "queue_timeout_ms": 200,
         "mock_delay_ms": 400, "mock_actual_tokens": 2,
         "breaker": {"error_rate": 0.9, "window_s": 60, "open_s": 5}}
    e = Env("busy", providers=[p])
    e.put_ticket(e.ticket(ceiling=1000))
    s = Served(e.gate())
    try:
        with ThreadPoolExecutor(max_workers=5) as ex:
            futs = [ex.submit(s.chat, f"b-{i}") for i in range(5)]
            outs = [f.result() for f in futs]
        codes = {}
        for st, _ in outs:
            codes[st] = codes.get(st, 0) + 1
        check("T5.1 恰好 1 个拿到许可", codes.get(200, 0) == 1, codes)
        check("T5.2 其余 4 个 429", codes.get(429, 0) == 4, codes)
        check("T5.3 只扣成功的 1 次钱", e.store().bucket(TENANT)["balance"] == 998,
              e.store().bucket(TENANT))
        check("T5.4 被拒请求没有留下悬空预扣",
              e.store().bucket(TENANT)["reserved"] == 0, e.store().bucket(TENANT))
    finally:
        s.close()
        e.cleanup()


def case_ticket_rollback():
    print("\n[T6] 旧票重放：rev 小于本地 -> 拒收，余额不被重置")
    e = Env("rollback")
    e.put_ticket(e.ticket(rev=8, ceiling=1000), "t8.ticket")
    g = e.gate()
    s = Served(g)
    try:
        s.chat("r-1")   # 花掉 2
        before = e.store().bucket(TENANT)["balance"]
        os.remove(os.path.join(e.tickets, "t8.ticket"))
        e.put_ticket(e.ticket(rev=6, ceiling=999999), "t6.ticket")
        g2 = e.gate()   # 重新加载
        after = e.store().bucket(TENANT)
        errs = g2.tickets.last_errors
        check("T6.1 拒收旧票", any(x["code"] == "TICKET_ROLLBACK" for x in errs), errs)
        check("T6.2 余额未被旧票重置", after["balance"] == before, (after, before))
        check("T6.3 票版本未被回退", after["ticket_rev"] == 8, after)
    finally:
        s.close()
        e.cleanup()


def case_ticket_expiry():
    print("\n[T7] 票过期降级：宽限期内只读可调用，过宽限 locked 全拒")
    e = Env("expiry")
    e.put_ticket(e.ticket(
        rev=1, ceiling=1000,
        period_end=iso_after(days=-1), grace_until=iso_after(days=6),
    ))
    s = Served(e.gate())
    try:
        st = s.srv.RequestHandlerClass.gate.status()["ticket"]["degraded"]
        check("T7.1 过 period_end 未过 grace -> read_only", st == "read_only", st)
        code, body = s.chat("e-1")
        check("T7.2 只读期仍允许模型调用（READ 类）", code == 200, f"{code} {body}")
    finally:
        s.close()
        e.cleanup()

    e2 = Env("expiry2")
    e2.put_ticket(e2.ticket(
        rev=1, ceiling=1000,
        period_end=iso_after(days=-10), grace_until=iso_after(days=-3),
    ))
    s2 = Served(e2.gate())
    try:
        st = s2.srv.RequestHandlerClass.gate.status()["ticket"]["degraded"]
        check("T7.3 过 grace -> locked", st == "locked", st)
        code, body = s2.chat("e-2")
        check("T7.4 locked 时拒绝调用 403", code == 403, f"{code} {body}")
        check("T7.5 错误码 TICKET_EXPIRED", body.get("code") == "TICKET_EXPIRED", body)
        check("T7.6 被拒后余额未变", e2.store().bucket(TENANT)["balance"] == 1000,
              e2.store().bucket(TENANT))
    finally:
        s2.close()
        e2.cleanup()


def case_clock_skew():
    print("\n[T8] 时钟不可信：票 iat 在未来超过容忍 -> 拒收")
    e = Env("clock")
    e.put_ticket(e.ticket(rev=1, ceiling=1000))
    # 手工造一张 iat 在 1 小时后的票（模拟本地时钟落后）
    from agentp.ticket import b64u_decode, b64u_encode, issue_ticket as _issue
    payload = json.loads(b64u_decode(e.ticket(rev=2, ceiling=1000).split(".")[1]))
    payload["rev"] = 9
    payload["iat"] = iso_after(hours=1)
    e.put_ticket(_issue(e.key, KID, payload), "future.ticket")
    g = e.gate()
    errs = g.tickets.last_errors
    check("T8.1 未来时间票被拒（CLOCK_SKEW）",
          any(x["code"] == "CLOCK_SKEW" for x in errs), errs)
    check("T8.2 仍然用可用的那张票", g.status()["ticket"] is not None, g.status()["ticket"])
    e.cleanup()


def case_caps_intersection():
    print("\n[T9] caps 取交集：票只能更严，本地是上限")
    e = Env("caps", tool_exec_local=False)
    e.put_ticket(e.ticket(ceiling=1000, caps={
        "model": True, "tool_read": True, "tool_write": True,
        "tool_exec": True, "egress": True,
    }))
    g = e.gate()
    caps = g.status()["ticket"]["caps"]
    check("T9.1 票给 exec 但本地禁 -> false", caps["tool_exec"] is False, caps)
    check("T9.2 票给 egress 但本地禁 -> false", caps["egress"] is False, caps)
    check("T9.3 票给 write 且本地有工具 -> true", caps["tool_write"] is True, caps)
    e.cleanup()

    e2 = Env("caps2")
    e2.put_ticket(e2.ticket(ceiling=1000, caps={
        "model": False, "tool_read": True, "tool_write": False,
        "tool_exec": False, "egress": False,
    }))
    s2 = Served(e2.gate())
    try:
        code, body = s2.chat("cap-1")
        check("T9.4 票未授予 model -> 403 TICKET_CAP_DENIED", code == 403, f"{code} {body}")
        check("T9.5 错误码正确", body.get("code") == "TICKET_CAP_DENIED", body)
        check("T9.6 被拒不扣费", e2.store().bucket(TENANT)["balance"] == 1000,
              e2.store().bucket(TENANT))
    finally:
        s2.close()
        e2.cleanup()


def case_sweep():
    print("\n[T10] 崩溃兜底：过期 RESERVED 由清扫任务退款")
    e = Env("sweep")
    e.put_ticket(e.ticket(ceiling=1000))
    g = e.gate()          # 先加载票，桶才会建出来
    st = g.store
    st.reserve_and_record(TENANT, "stale-1", None, "CONTENT_CREATE", "PIPELINE",
                          "mock-a", "mock-1", 100)
    direct(e.db, lambda c: (c.execute(
        "UPDATE dp_quota_ledger SET created_at='2026-01-01T00:00:00Z' "
        "WHERE request_id='stale-1'"), c.commit()))
    check("T10.1 预扣后余额 900", st.bucket(TENANT)["balance"] == 900, st.bucket(TENANT))
    out = st.sweep_reserved(TENANT, 60)
    snap = st.bucket(TENANT)
    check("T10.2 清扫了 1 条", out["swept"] == 1, out)
    check("T10.3 余额退回 1000", snap["balance"] == 1000, snap)
    check("T10.4 reserved 归零", snap["reserved"] == 0, snap)
    row = direct(e.db, lambda c: c.execute(
        "SELECT state, error_code FROM dp_quota_ledger WHERE request_id='stale-1'").fetchone())
    check("T10.5 账本标记 FAILED/SWEEP_TIMEOUT",
          row == ("FAILED", "SWEEP_TIMEOUT"), row)
    e.cleanup()


def case_config_version():
    print("\n[T11] 配置版本单调：低版本/同版本不同内容一律拒收")
    e = Env("cfgver")
    e.put_ticket(e.ticket(ceiling=1000))
    s = e.store()
    s.put_config("platform", json.dumps({"fingerprint": "x" * 64}), 5, "BUNDLE")

    from agentp.__main__ import bootstrap
    os.environ["AP_SCHEMA"] = SCHEMA
    os.environ["AP_PUBKEY_DIR"] = e.pubkeys
    os.environ["AP_TICKET_DIR"] = e.tickets

    e.raw["version"] = 4
    e.write_cfg()
    try:
        bootstrap(e.cfg_path, e.dsn, require_ticket=False)
        check("T11.1 低版本配置必须拒收", False, "竟然启动成功了")
    except SystemExit as ex:
        check("T11.1 低版本配置必须拒收", True, str(ex))

    e.raw["version"] = 5
    e.raw["gateway"]["max_est_tokens_per_request"] = 4096
    e.write_cfg()
    try:
        bootstrap(e.cfg_path, e.dsn, require_ticket=False)
        check("T11.2 同版本不同内容必须拒收", False, "竟然启动成功了")
    except SystemExit as ex:
        check("T11.2 同版本不同内容必须拒收", True, str(ex))
    e.cleanup()


def case_healthcheck_cli():
    print("\n[T12] healthcheck CLI：有桶 exit 0；DB 不可达 exit 1")
    e = Env("health")
    e.put_ticket(e.ticket(ceiling=1000))
    from agentp.__main__ import cmd_healthcheck
    os.environ["AP_SCHEMA"] = SCHEMA
    os.environ["AP_PUBKEY_DIR"] = e.pubkeys
    os.environ["AP_TICKET_DIR"] = e.tickets

    class A:
        config = e.cfg_path
        dsn = e.dsn

    import contextlib, io
    buf = io.StringIO()
    with contextlib.redirect_stdout(buf), contextlib.redirect_stderr(buf):
        rc = cmd_healthcheck(A())
    if e.is_pg and not _pg_has_extension(e.dsn):
        # healthcheck 的 ensure_schema 是严格模式（缺扩展必须失败）——这是设计。
        # 本机 PG 是官方裸包没有 pgvector，所以这一条跑不出来，如实跳过。
        skip("T12.1 有桶且票有效 -> 0",
             "本机 PG 缺 pgvector，healthcheck 严格模式按设计失败；生产镜像 pgvector/pgvector:pg16 自带")
    else:
        check("T12.1 有桶且票有效 -> 0", rc == 0, buf.getvalue())

    class B:
        config = e.cfg_path
        dsn = "postgresql://nope@127.0.0.1:1/none"

    buf2 = io.StringIO()
    with contextlib.redirect_stdout(buf2), contextlib.redirect_stderr(buf2):
        rc2 = cmd_healthcheck(B())
    check("T12.2 DB 不可达 -> 1（不许假装健康）", rc2 == 1, buf2.getvalue())
    e.cleanup()


def case_admin_endpoints():
    """只读管理端点必须能被 JSON 序列化。

    ★ 这条是真实部署后补的：PG 的 TIMESTAMPTZ 经 psycopg 出来是 datetime 对象，
      sqlite 出来是字符串。`/internal/v1/status` 把 bucket 原样塞进 json.dumps，
      在 PG 上直接 `TypeError: Object of type datetime is not JSON serializable`
      → 500。而所有既有用例都只走 chat 与 healthcheck（healthcheck 只取
      balance/degraded 两个标量），所以 sqlite 与 PG 双双全绿也漏掉了它。
      教训：端点级断言要覆盖"整包返回"，不能只挑字段看。
    """
    print("\n[T13] 只读端点：/healthz、/internal/v1/status、/internal/v1/quota")
    e = Env("admin_ep")
    e.put_ticket(e.ticket(ceiling=1000))
    s = Served(e.gate())
    try:
        st, body = s.get("/healthz")
        check("T13.1 /healthz 200", st == 200, (st, body))
        check("T13.2 /healthz ok=true", body.get("ok") is True, body)

        st2, body2 = s.get("/internal/v1/status")
        check("T13.3 /internal/v1/status 200（不是 500）", st2 == 200, (st2, body2))
        check("T13.4 status 里没有 INTERNAL 错误码",
              body2.get("code") != "INTERNAL", body2)
        check("T13.5 status 含 bucket 且 period_end 是字符串",
              isinstance((body2.get("bucket") or {}).get("period_end"), str),
              body2.get("bucket"))
        try:
            json.dumps(body2, ensure_ascii=False)
            check("T13.6 status 整包可 JSON 序列化", True, "")
        except TypeError as ex:
            check("T13.6 status 整包可 JSON 序列化", False, ex)

        st3, body3 = s.get("/internal/v1/quota")
        check("T13.7 /internal/v1/quota 200", st3 == 200, (st3, body3))
        check("T13.8 quota.bucket.balance = 1000",
              (body3.get("bucket") or {}).get("balance") == 1000, body3.get("bucket"))

        st4, body4 = s.get("/nope")
        check("T13.9 未知路径 404", st4 == 404, (st4, body4))
    finally:
        s.close()
        e.cleanup()


def main() -> int:
    pg = os.environ.get("AP_E2E_PG", "").strip()
    print("=" * 72)
    print("数据面网关 · 端到端验收（真实 HTTP / 真实签名 / 真实并发）")
    print(f"schema = {SCHEMA}")
    print(f"后端   = {'PostgreSQL ' + pg if pg else 'sqlite（本机默认）'}")
    print("=" * 72)
    for fn in (case_basic, case_billing_policy, case_idempotent, case_no_oversell,
               case_provider_failure,
               case_provider_busy, case_ticket_rollback, case_ticket_expiry,
               case_clock_skew, case_caps_intersection, case_sweep,
               case_config_version, case_healthcheck_cli, case_admin_endpoints):
        try:
            fn()
        except Exception as e:  # noqa: BLE001
            import traceback
            traceback.print_exc()
            check(f"{fn.__name__} 整体执行", False, f"{type(e).__name__}: {e}")

    # 兜底：即使某个用例异常退出没走到自己的 cleanup()，也不留库、不留临时目录
    cleanup_all()

    passed = sum(1 for _, ok, _ in RESULTS if ok is True)
    skipped = [r for r in RESULTS if r[1] is None]
    ran = len(RESULTS) - len(skipped)
    print("\n" + "=" * 72)
    print(f"结果：{passed}/{ran} 通过"
          + (f"，{len(skipped)} 项跳过（环境不具备，不计为通过）" if skipped else ""))
    if skipped:
        for name, _, detail in skipped:
            print(f"  SKIP  {name}  <- {detail}")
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
