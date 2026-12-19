#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
账本不变式可执行参考实现（sqlite 版）

目的：把 02 号规范里四条"必须成立"的约束，用能真跑的方式钉死，
      以后任何人改实现，跑一遍就知道有没有破。

四条不变式：
  I1  并发下绝不穿负余额（余额只够 50 次，200 并发最多成功 50 次）
  I2  余额不足时"0 行即拒"，且能与"租户不存在"区分
  I3  同一 request_id 重复提交不重复扣钱（幂等）
  I4  同一用量包重复投递 10 次，控制面累计值与 1 次完全相同

另附 I5（超额结算截断）与 I6（票过期降级只读），这两条是易漏项。

跑法：python _agent_platform_p0/verify/ledger_ref.py
退出码 0 = 全通过。
"""
import os
import random
import sqlite3
import sys
import tempfile
import threading

DB_PATH = os.path.join(tempfile.gettempdir(), "ap_ledger_ref.db")

SCHEMA = """
CREATE TABLE IF NOT EXISTS dp_quota_bucket (
  tenant_code   TEXT    NOT NULL,
  bucket_id     INTEGER NOT NULL DEFAULT 0,
  balance       INTEGER NOT NULL,
  reserved      INTEGER NOT NULL DEFAULT 0,
  total_consumed INTEGER NOT NULL DEFAULT 0,
  version       INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (tenant_code, bucket_id),
  CHECK (balance >= 0),
  CHECK (reserved >= 0)
);
CREATE TABLE IF NOT EXISTS dp_quota_ledger (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  tenant_code   TEXT NOT NULL,
  request_id    TEXT NOT NULL,
  est_tokens    INTEGER NOT NULL,
  actual_tokens INTEGER,
  state         TEXT NOT NULL DEFAULT 'RESERVED',
  UNIQUE (tenant_code, request_id)
);
CREATE TABLE IF NOT EXISTS ap_usage_packet (
  tenant_code TEXT NOT NULL,
  packet_no   INTEGER NOT NULL,
  tokens      INTEGER NOT NULL,
  UNIQUE (tenant_code, packet_no)
);
CREATE TABLE IF NOT EXISTS ap_usage_rollup (
  tenant_code TEXT PRIMARY KEY,
  tokens      INTEGER NOT NULL DEFAULT 0,
  applied_packets INTEGER NOT NULL DEFAULT 0
);
"""


def new_conn():
    c = sqlite3.connect(DB_PATH, timeout=30, isolation_level=None)
    c.execute("PRAGMA busy_timeout = 30000")
    c.execute("PRAGMA journal_mode = WAL")
    return c


# ----------------------------------------------------------------- 核心逻辑

def reserve(c, tenant, request_id, est):
    """原子预扣。返回 OK / DUPLICATE / QUOTA_EXHAUSTED / NOT_PROVISIONED。"""
    try:
        c.execute("BEGIN IMMEDIATE")
        cur = c.execute(
            "UPDATE dp_quota_bucket SET balance = balance - ?, reserved = reserved + ?, "
            "version = version + 1 "
            "WHERE tenant_code = ? AND bucket_id = 0 AND balance >= ?",
            (est, est, tenant, est),
        )
        if cur.rowcount == 1:
            c.execute(
                "INSERT INTO dp_quota_ledger (tenant_code, request_id, est_tokens, state) "
                "VALUES (?, ?, ?, 'RESERVED')",
                (tenant, request_id, est),
            )
            c.execute("COMMIT")
            return "OK"
        c.execute("ROLLBACK")
        row = c.execute(
            "SELECT balance FROM dp_quota_bucket WHERE tenant_code = ? AND bucket_id = 0",
            (tenant,),
        ).fetchone()
        if row is None:
            return "NOT_PROVISIONED"
        return "QUOTA_EXHAUSTED"
    except sqlite3.IntegrityError:
        c.execute("ROLLBACK")
        return "DUPLICATE"


def settle(c, tenant, request_id, actual):
    """结算。只有 RESERVED 能迁移，0 行 = 已结算过，直接返回 ALREADY。"""
    c.execute("BEGIN IMMEDIATE")
    cur = c.execute(
        "UPDATE dp_quota_ledger SET actual_tokens = ?, state = 'SETTLED' "
        "WHERE tenant_code = ? AND request_id = ? AND state = 'RESERVED'",
        (actual, tenant, request_id),
    )
    if cur.rowcount != 1:
        c.execute("ROLLBACK")
        return "ALREADY"

    row = c.execute(
        "SELECT est_tokens, balance, reserved FROM dp_quota_ledger l "
        "JOIN dp_quota_bucket b ON b.tenant_code = l.tenant_code "
        "WHERE l.tenant_code = ? AND l.request_id = ?",
        (tenant, request_id),
    ).fetchone()
    est, balance, reserved = row
    # 超额结算截断：绝不允许负余额（宁可少收）
    eff_actual = actual
    if actual > est:
        eff_actual = min(actual, est + balance)
    c.execute(
        "UPDATE dp_quota_bucket SET balance = balance + (? - ?), reserved = reserved - ?, "
        "total_consumed = total_consumed + ?, version = version + 1 "
        "WHERE tenant_code = ? AND bucket_id = 0",
        (est, eff_actual, est, eff_actual, tenant),
    )
    c.execute("UPDATE dp_quota_ledger SET actual_tokens = ? WHERE tenant_code = ? AND request_id = ?",
              (eff_actual, tenant, request_id))
    c.execute("COMMIT")
    return "TRUNCATED" if eff_actual != actual else "SETTLED"


def fail_and_refund(c, tenant, request_id):
    """调用失败 -> 全额退回预扣，total_consumed 不变。"""
    c.execute("BEGIN IMMEDIATE")
    cur = c.execute(
        "UPDATE dp_quota_ledger SET state = 'FAILED' "
        "WHERE tenant_code = ? AND request_id = ? AND state = 'RESERVED'",
        (tenant, request_id),
    )
    if cur.rowcount != 1:
        c.execute("ROLLBACK")
        return "ALREADY"
    est = c.execute(
        "SELECT est_tokens FROM dp_quota_ledger WHERE tenant_code = ? AND request_id = ?",
        (tenant, request_id),
    ).fetchone()[0]
    c.execute(
        "UPDATE dp_quota_bucket SET balance = balance + ?, reserved = reserved - ?, "
        "version = version + 1 WHERE tenant_code = ? AND bucket_id = 0",
        (est, est, tenant),
    )
    c.execute("COMMIT")
    return "REFUNDED"


def apply_packet(c, tenant, packet_no, tokens):
    """控制面幂等应用用量包。返回 APPLIED / ALREADY_APPLIED。"""
    c.execute("BEGIN IMMEDIATE")
    try:
        c.execute("INSERT INTO ap_usage_packet (tenant_code, packet_no, tokens) VALUES (?, ?, ?)",
                  (tenant, packet_no, tokens))
    except sqlite3.IntegrityError:
        c.execute("ROLLBACK")
        return "ALREADY_APPLIED"
    c.execute(
        "INSERT INTO ap_usage_rollup (tenant_code, tokens, applied_packets) VALUES (?, ?, 1) "
        "ON CONFLICT(tenant_code) DO UPDATE SET "
        "tokens = tokens + excluded.tokens, applied_packets = applied_packets + 1",
        (tenant, tokens),
    )
    c.execute("COMMIT")
    return "APPLIED"


def gate_mode(now, period_end, grace_until, caps):
    """票状态 -> 访问模式。"""
    if now <= period_end:
        return "full"
    if now <= grace_until:
        return "read_only"
    return "locked"


# ----------------------------------------------------------------- 测试

RESULTS = []


def check(name, ok, detail=""):
    RESULTS.append((name, ok, detail))
    print(("  [PASS] " if ok else "  [FAIL] ") + name + (("  -> " + detail) if detail else ""))


def setup():
    if os.path.exists(DB_PATH):
        os.remove(DB_PATH)
    c = new_conn()
    c.executescript(SCHEMA)
    c.execute("INSERT INTO dp_quota_bucket (tenant_code, balance, reserved) VALUES ('acme', 50000, 0)")
    c.close()


def test_i1_concurrent():
    """I1：200 并发 × 每次 1000，余额只够 50 次。"""
    setup()
    success, exhausted, other = [], [], []
    lock = threading.Lock()

    def worker(i):
        c = new_conn()
        try:
            r = reserve(c, "acme", "req-%d" % i, 1000)
        finally:
            c.close()
        with lock:
            if r == "OK":
                success.append(i)
            elif r == "QUOTA_EXHAUSTED":
                exhausted.append(i)
            else:
                other.append((i, r))

    ts = [threading.Thread(target=worker, args=(i,)) for i in range(200)]
    [t.start() for t in ts]
    [t.join() for t in ts]

    c = new_conn()
    bal, res, ver = c.execute(
        "SELECT balance, reserved, version FROM dp_quota_bucket WHERE tenant_code='acme'").fetchone()
    c.close()

    check("I1 成功次数恰为 50（不超卖）", len(success) == 50, "success=%d" % len(success))
    check("I1 余额归零且未穿负", bal == 0, "balance=%d" % bal)
    check("I1 预扣总额与成功次数一致", res == 50 * 1000, "reserved=%d" % res)
    check("I1 无意外错误", len(other) == 0, str(other[:3]))


def test_i2_reject_semantics():
    """I2：余额不足 vs 租户不存在，必须能区分。"""
    c = new_conn()
    r1 = reserve(c, "acme", "req-x1", 100)          # 余额 0
    r2 = reserve(c, "ghost", "req-x2", 100)         # 不存在
    c.close()
    check("I2 余额不足返回 QUOTA_EXHAUSTED", r1 == "QUOTA_EXHAUSTED", r1)
    check("I2 租户不存在返回 NOT_PROVISIONED", r2 == "NOT_PROVISIONED", r2)


def test_i3_idempotent_request():
    """I3：同一 request_id 提交两次，只扣一次。"""
    setup()
    c = new_conn()
    a = reserve(c, "acme", "req-dup", 1000)
    b = reserve(c, "acme", "req-dup", 1000)
    bal = c.execute("SELECT balance FROM dp_quota_bucket WHERE tenant_code='acme'").fetchone()[0]
    c.close()
    check("I3 首次 OK / 二次 DUPLICATE", (a, b) == ("OK", "DUPLICATE"), "%s,%s" % (a, b))
    check("I3 只扣了一次", bal == 49000, "balance=%d" % bal)


def test_i4_packet_replay():
    """I4：同一用量包投递 10 次，累计只算一次。"""
    setup()
    c = new_conn()
    c.execute("INSERT INTO ap_usage_rollup (tenant_code, tokens, applied_packets) VALUES ('acme',0,0)")
    rs = [apply_packet(c, "acme", 42, 7777) for _ in range(10)]
    tokens, npk = c.execute(
        "SELECT tokens, applied_packets FROM ap_usage_rollup WHERE tenant_code='acme'").fetchone()
    c.close()
    check("I4 仅首次 APPLIED", rs.count("APPLIED") == 1, str(set(rs)))
    check("I4 累计 token 不重复计", tokens == 7777, "tokens=%d" % tokens)
    check("I4 只记一次包", npk == 1, "applied=%d" % npk)


def test_i5_over_estimate_truncate():
    """I5：实际用量超预估时按剩余额度截断，绝不穿负。"""
    setup()
    c = new_conn()
    reserve(c, "acme", "req-over", 1000)
    c.execute("UPDATE dp_quota_bucket SET balance = 200 WHERE tenant_code='acme'")  # 人为制造紧张
    r = settle(c, "acme", "req-over", 5000)
    bal = c.execute("SELECT balance FROM dp_quota_bucket WHERE tenant_code='acme'").fetchone()[0]
    c.close()
    check("I5 超额结算被截断", r == "TRUNCATED", r)
    check("I5 余额未穿负", bal >= 0, "balance=%d" % bal)


def test_i6_failure_refund():
    """附加：调用失败必须精确回滚。"""
    setup()
    c = new_conn()
    reserve(c, "acme", "req-fail", 2500)
    mid = c.execute("SELECT balance FROM dp_quota_bucket WHERE tenant_code='acme'").fetchone()[0]
    r = fail_and_refund(c, "acme", "req-fail")
    end = c.execute(
        "SELECT balance, reserved, total_consumed FROM dp_quota_bucket WHERE tenant_code='acme'").fetchone()
    c.close()
    check("I附加 失败退款已执行", r == "REFUNDED", r)
    check("I附加 余额精确复原", end[0] == 50000, "balance=%d (mid=%d)" % (end[0], mid))
    check("I附加 预扣已释放", end[1] == 0, "reserved=%d" % end[1])
    check("I附加 失败不计量", end[2] == 0, "consumed=%d" % end[2])


def test_i7_ticket_gate():
    """附加：票过期降级三态。"""
    m1 = gate_mode(100, 200, 300, {})
    m2 = gate_mode(250, 200, 300, {})
    m3 = gate_mode(350, 200, 300, {})
    check("I附加 票期内=full", m1 == "full", m1)
    check("I附加 宽限期内=read_only", m2 == "read_only", m2)
    check("I附加 过宽限=locked", m3 == "locked", m3)


def main():
    print("=" * 62)
    print("账本不变式验证（sqlite 参考实现）")
    print("=" * 62)
    print("\nI1 并发不穿负（200 并发 / 余额仅够 50 次）...")
    test_i1_concurrent()
    print("\nI2 拒绝语义可区分...")
    test_i2_reject_semantics()
    print("\nI3 request_id 幂等...")
    test_i3_idempotent_request()
    print("\nI4 用量包幂等重放...")
    test_i4_packet_replay()
    print("\nI5 超额结算截断...")
    test_i5_over_estimate_truncate()
    print("\n附加 失败精确退款...")
    test_i6_failure_refund()
    print("\n附加 票状态降级...")
    test_i7_ticket_gate()

    failed = [r for r in RESULTS if not r[1]]
    print("\n" + "=" * 62)
    print("合计 %d 项，通过 %d 项，失败 %d 项" % (len(RESULTS), len(RESULTS) - len(failed), len(failed)))
    print("=" * 62)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
