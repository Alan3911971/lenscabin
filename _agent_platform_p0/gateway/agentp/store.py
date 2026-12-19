"""双账本存储层：PG 与 sqlite 使用**同一套 SQL**。

为什么坚持同构
--------------
如果验证用 sqlite 写一套、生产用 PG 写另一套，那验证就不证明任何事。
所以这里只有一份 SQL 文本，靠 `q` 占位符适配（PG `%s` / sqlite `?`），
DDL 也只有一份（001_schema.sql），sqlite 走自动翻译。

sqlite 能扛住这次验证的关键：3.35+ 支持 `UPDATE ... RETURNING`，
所以"预扣成功返回 1 行 / 余额不足返回 0 行"这条闸门在两边语义完全一致。

与既有 MySQL 实现的分界
------------------------
本项目在 MySQL 上踩过"跨连接取 ROW_COUNT() 返回 -1 -> 误判扣费失败 -> 重试 -> 重复扣"。
这里预扣判据只用 RETURNING，不看 rowcount；结算/退款都在同一事务同一连接内完成，
从结构上不可能再出现那个坑。
"""

from __future__ import annotations

import json
import os
import re
import sqlite3
import threading
import time
from contextlib import contextmanager
from datetime import datetime, timezone

from .errors import ApiError


def iso(ts: float | None = None) -> str:
    """统一时间表示：UTC + 'Z'，字典序 = 时间序。

    两边都用字符串而不是各自的时间类型，是为了让 SQL 里的比较（如
    `created_at < :cutoff`）在 PG 与 sqlite 上行为一致。PG 会把 ISO 串隐式转
    TIMESTAMPTZ，sqlite 按文本比较 —— 只要格式统一，两者都正确。
    """
    t = time.time() if ts is None else ts
    return datetime.fromtimestamp(t, tz=timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def _ts(v):
    """把 PG 返回的 datetime 归一成与 `iso()` 同格式的 UTC 串。

    ★ 必须做：TIMESTAMPTZ 列在 psycopg 下是 datetime 对象，在 sqlite 下是字符串。
      直接把 datetime 塞进 json.dumps 会抛
      `TypeError: Object of type datetime is not JSON serializable`，
      表现为 /internal/v1/status 返回 500 —— 而这在 sqlite 上永远测不出来。
      （本条是真实部署时抓到的，详见踩坑日志）
    """
    if v is None:
        return None
    if hasattr(v, "astimezone"):
        try:
            return v.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        except Exception:  # noqa: BLE001
            return v.isoformat()
    return str(v)


class Store:
    def __init__(self, dsn: str, pool_max: int | None = None):
        self.dsn = dsn
        self.is_pg = dsn.startswith("postgres")
        self._local = threading.local()
        self._lock = threading.Lock()
        self._pool = None
        # ensure_schema 在 allow_missing_extensions=True 时跳过的扩展（如本机无 pgvector）
        self.missing_extensions: list[str] = []
        if self.is_pg:
            import psycopg  # noqa: F401  （缺失时给出可读错误）
            self._pool_max = pool_max

    def _get_pool(self):
        """懒建连接池。

        为什么不在 __init__ 里建：healthcheck 会用不可达 DSN 探测，
        构造即建池会立刻起后台重连线程（刷日志 + 拖慢启动），
        而"连不上就当不健康"应该是一次干净的快速失败。
        """
        if self._pool is not None:
            return self._pool
        with self._lock:
            if self._pool is None:
                from psycopg_pool import ConnectionPool

                # ★ 必须有池：gateway 是"每请求一线程"的模型，若每线程各开一个 PG 连接，
                # 200 并发就会顶爆 max_connections(默认 100)，生产表现是
                # "FATAL: sorry, too many clients already" —— 而 sqlite 下永远测不出来
                # （文件连接随便开），所以这个缺陷在纯 sqlite 验证里是完全隐形的。
                mx = (self._pool_max if self._pool_max is not None
                      else int(os.environ.get("AP_PG_POOL_MAX", "16")))
                p = ConnectionPool(
                    self.dsn,
                    min_size=1,
                    max_size=max(1, mx),
                    kwargs={"autocommit": False},
                    timeout=float(os.environ.get("AP_PG_POOL_TIMEOUT", "30")),
                    open=False,
                )
                p.open(wait=False)
                self._pool = p
        return self._pool

    def close(self) -> None:
        """释放连接池。PG 侧不关池就无法 DROP DATABASE（有活动连接）。"""
        if self._pool is not None:
            try:
                self._pool.close()
            except Exception:  # noqa: BLE001
                pass
            self._pool = None
        c = getattr(self._local, "conn", None)
        if c is not None:
            try:
                c.close()
            except Exception:  # noqa: BLE001
                pass
            self._local.conn = None


    # ------------------------------------------------------------ 连接
    @property
    def q(self) -> str:
        return "%s" if self.is_pg else "?"

    def _conn(self):
        c = getattr(self._local, "conn", None)
        if c is not None:
            return c
        if self.is_pg:
            import psycopg

            c = psycopg.connect(self.dsn, autocommit=False)
        else:
            path = self.dsn.split("sqlite:///", 1)[-1]
            c = sqlite3.connect(path, timeout=30, isolation_level=None, check_same_thread=False)
            # 并发首连时 journal_mode 切换可能撞锁，失败不影响正确性（已持久化过就是 no-op）
            try:
                c.execute("PRAGMA journal_mode=WAL")
            except sqlite3.OperationalError:
                pass
            c.execute("PRAGMA synchronous=NORMAL")
            c.execute("PRAGMA foreign_keys=ON")
            c.execute("PRAGMA busy_timeout=30000")
        self._local.conn = c
        return c

    @contextmanager
    def tx(self):
        if self.is_pg:
            # 池的 connection() 语义与事务完全吻合：正常退出 commit，异常 rollback，
            # 无论如何都归还连接。绝不能用 thread-local 长连接（每请求一线程 -> 连接爆炸）。
            with self._get_pool().connection() as conn:
                yield conn
            return
        conn = self._conn()
        # BEGIN IMMEDIATE: 立刻拿写锁，避免"读后升级写"在并发下失败
        conn.execute("BEGIN IMMEDIATE")
        try:
            yield conn
            conn.execute("COMMIT")
        except Exception:
            conn.execute("ROLLBACK")
            raise

    # ------------------------------------------------------------ DDL
    def ensure_schema(self, pg_ddl_path: str, allow_missing_extensions: bool = False) -> None:
        """建表。PG 走逐条执行（不用 executescript），sqlite 走自动翻译。

        `allow_missing_extensions` 只给本地验证用：本机装的是官方 PostgreSQL
        裸包，没有 pgvector；生产镜像 `pgvector/pgvector:pg16` 自带该扩展。
        之所以做成参数而不是静默忽略——**现场缺扩展必须当场失败**，否则
        客户以为装好了，等真正用到向量检索才炸。
        """
        with open(pg_ddl_path, "r", encoding="utf-8") as f:
            pg_ddl = f.read()
        if not self.is_pg:
            self._conn().executescript(translate_ddl_to_sqlite(pg_ddl))
            return
        # ★ 这里**不能早退**。
        #   曾经的写法是"库里已有 dp_quota_bucket 就直接 return"，结果上线新表时
        #   老库永远补不上 —— 生产实撞：dp_tool_approval / dp_tool_run_scope 没建出来，
        #   /internal/v1/tool/approvals 直接 500（坑 2026-10-28-11 / 坑 #64）。
        #   而验证脚本每次都建新库，永远走的是"全新库"分支，所以一次都没发现。
        #   DDL 全部是 CREATE TABLE/INDEX IF NOT EXISTS（有脚本校验，见 install-check），
        #   对已存在的对象是 no-op，所以在老库上重跑是安全的 —— 这才是演进路径。
        self.missing_extensions = []
        for stmt in _split_sql(pg_ddl):
            if stmt.strip().upper().startswith("CREATE EXTENSION"):
                # CREATE EXTENSION 失败会让 PG 事务进入 aborted 状态，
                # 之后任何语句都报 "current transaction is aborted"。
                # 所以每条扩展语句必须独占一个事务，失败只影响它自己。
                try:
                    with self.tx() as c:
                        c.execute(stmt)
                except Exception:  # noqa: BLE001
                    if not allow_missing_extensions:
                        raise
                    self.missing_extensions.append(_ext_name(stmt))
                continue
            with self.tx() as c:
                c.execute(stmt)

    # ------------------------------------------------------------ 配置版本
    def config_version(self, key: str) -> tuple[int, str] | None:
        q = self.q
        with self.tx() as c:
            row = c.execute(
                f"SELECT version, value FROM dp_config WHERE key = {q}", (key,)
            ).fetchone()
        if not row:
            return None
        val = row[1]
        if isinstance(val, (bytes, bytearray)):
            val = val.decode("utf-8")
        return int(row[0]), str(val)

    def put_config(self, key: str, value_json: str, version: int, source: str) -> None:
        q = self.q
        with self.tx() as c:
            if self.is_pg:
                c.execute(
                    f"""INSERT INTO dp_config(key, value, version, source, updated_at)
                        VALUES ({q}, {q}::jsonb, {q}, {q}, {q})
                        ON CONFLICT (key) DO UPDATE
                          SET value = EXCLUDED.value, version = EXCLUDED.version,
                              source = EXCLUDED.source, updated_at = EXCLUDED.updated_at""",
                    (key, value_json, version, source, iso()),
                )
            else:
                c.execute(
                    f"""INSERT INTO dp_config(key, value, version, source, updated_at)
                        VALUES ({q}, {q}, {q}, {q}, {q})
                        ON CONFLICT (key) DO UPDATE
                          SET value = excluded.value, version = excluded.version,
                              source = excluded.source, updated_at = excluded.updated_at""",
                    (key, value_json, version, source, iso()),
                )

    # ------------------------------------------------------------ 配额桶
    def bucket(self, tenant: str) -> dict | None:
        q = self.q
        with self.tx() as c:
            row = c.execute(
                f"""SELECT tenant_code, ticket_no, ticket_rev, balance, reserved,
                           total_consumed, period_end, grace_until, version
                      FROM dp_quota_bucket WHERE tenant_code = {q} AND bucket_id = 0""",
                (tenant,),
            ).fetchone()
        if not row:
            return None
        return {
            "tenant_code": row[0], "ticket_no": row[1], "ticket_rev": int(row[2]),
            "balance": int(row[3]), "reserved": int(row[4]), "total_consumed": int(row[5]),
            "period_end": _ts(row[6]), "grace_until": _ts(row[7]), "version": int(row[8]),
        }

    def apply_ticket(
        self, tenant: str, ticket_no: str, rev: int, ceiling: int,
        period_end: str, grace_until: str,
    ) -> dict:
        """加载票。rev 语义必须是三态，不是两态：

          rev <  本地 -> 拒收（旧票重放攻击：把上期票再导一次，余额被重置）
          rev == 本地 -> **幂等重载**（服务重启、同一张票再导入），余额保持不变
          rev >  本地 -> 新周期，余额重置为 ceiling - 本周期已消耗

        把 `==` 也拒收是错的：那样现场重启一次服务就落进 locked 全站只读。
        把 `==` 当作新票重置余额也是错的：那就是回滚攻击本身。
        """
        q = self.q
        with self.tx() as c:
            row = c.execute(
                f"""SELECT ticket_rev, balance, reserved, total_consumed
                      FROM dp_quota_bucket WHERE tenant_code = {q} AND bucket_id = 0""",
                (tenant,),
            ).fetchone()
            if row is not None:
                cur_rev = int(row[0])
                if rev < cur_rev:
                    raise ApiError(
                        "TICKET_ROLLBACK",
                        f"票 rev={rev} 小于本地 rev={cur_rev}，拒绝加载（防旧票重放）",
                    )
                if rev == cur_rev:
                    # 幂等重载：一行都不动，只刷新 period/grace（同票同值，实际是空操作）
                    c.execute(
                        f"""UPDATE dp_quota_bucket
                               SET period_end = {q}, grace_until = {q}, updated_at = {q}
                             WHERE tenant_code = {q} AND bucket_id = 0""",
                        (period_end, grace_until, iso(), tenant),
                    )
                    return {"tenant": tenant, "ticket_no": ticket_no, "rev": rev,
                            "balance": int(row[1]), "used_in_period": int(row[3]),
                            "reloaded": True}

            used = c.execute(
                f"""SELECT COALESCE(SUM(actual_tokens), 0) FROM dp_quota_ledger
                     WHERE tenant_code = {q} AND state = 'SETTLED'
                       AND settled_at >= {q}""",
                (tenant, _period_start_of(period_end)),
            ).fetchone()[0]
            balance = max(int(ceiling) - int(used), 0)
            if row is None:
                c.execute(
                    f"""INSERT INTO dp_quota_bucket
                        (tenant_code, bucket_id, ticket_no, ticket_rev, balance, reserved,
                         total_consumed, period_end, grace_until, version, updated_at)
                        VALUES ({q}, 0, {q}, {q}, {q}, 0, {q}, {q}, {q}, 1, {q})""",
                    (tenant, ticket_no, rev, balance, int(used), period_end, grace_until, iso()),
                )
            else:
                c.execute(
                    f"""UPDATE dp_quota_bucket
                           SET ticket_no = {q}, ticket_rev = {q}, balance = {q},
                               total_consumed = {q}, period_end = {q}, grace_until = {q},
                               version = version + 1, updated_at = {q}
                         WHERE tenant_code = {q} AND bucket_id = 0""",
                    (ticket_no, rev, balance, int(used), period_end, grace_until, iso(), tenant),
                )
        return {"tenant": tenant, "ticket_no": ticket_no, "rev": rev,
                "balance": balance, "used_in_period": int(used), "reloaded": False}

    # ------------------------------------------------------------ 预扣（闸门）
    def reserve(self, tenant: str, est: int) -> dict | None:
        """返回 None 表示闸门拒绝（余额不足）。返回 dict 表示预扣成功。"""
        q = self.q
        with self.tx() as c:
            cur = c.execute(
                f"""UPDATE dp_quota_bucket
                       SET balance = balance - {q},
                           reserved = reserved + {q},
                           version = version + 1,
                           updated_at = {q}
                     WHERE tenant_code = {q} AND bucket_id = 0 AND balance >= {q}
                 RETURNING balance, reserved, version""",
                (est, est, iso(), tenant, est),
            ).fetchall()
        if not cur:
            return None
        b, r, v = cur[0]
        return {"balance": int(b), "reserved": int(r), "version": int(v)}

    # ------------------------------------------------------------ 账本
    def insert_ledger(
        self, tenant: str, request_id: str, agent_run_id: str | None,
        agent_type: str, source: str | None, provider: str, model: str, est: int,
    ) -> None:
        q = self.q
        try:
            with self.tx() as c:
                c.execute(
                    f"""INSERT INTO dp_quota_ledger
                        (tenant_code, request_id, agent_run_id, agent_type, source,
                         provider, model, est_tokens, state, created_at)
                        VALUES ({q},{q},{q},{q},{q},{q},{q},{q},'RESERVED',{q})""",
                    (tenant, request_id, agent_run_id, agent_type, source,
                     provider, model, est, iso()),
                )
        except Exception as e:  # noqa: BLE001
            if _is_unique_violation(e):
                raise ApiError("DUPLICATE_REQUEST", f"request_id={request_id} 已存在，禁止重试") from e
            raise

    def reserve_and_record(self, tenant: str, request_id: str, agent_run_id: str | None,
                           agent_type: str, source: str | None, provider: str,
                           model: str, est: int) -> dict:
        """预扣 + 记账，同一事务。

        顺序：先动钱再记账。反过来的话，预扣失败回滚账本时存在
        "账本有行但钱没扣"的可见窗口，对账会表现为"有记录无扣款"。
        """
        q = self.q
        try:
            with self.tx() as conn:
                cur = conn.execute(
                    f"""UPDATE dp_quota_bucket
                           SET balance = balance - {q}, reserved = reserved + {q},
                               version = version + 1, updated_at = {q}
                         WHERE tenant_code = {q} AND bucket_id = 0 AND balance >= {q}
                     RETURNING balance, reserved""",
                    (est, est, iso(), tenant, est),
                ).fetchall()
                if not cur:
                    # 0 行 = 闸门拒绝。原因必须在事务内读出来——一旦 raise，
                    # 事务回滚/连接归还，就读不到了。
                    raise _gate_rejection(conn, tenant, est)
                conn.execute(
                    f"""INSERT INTO dp_quota_ledger
                        (tenant_code, request_id, agent_run_id, agent_type, source,
                         provider, model, est_tokens, state, created_at)
                        VALUES ({q},{q},{q},{q},{q},{q},{q},{q},'RESERVED',{q})""",
                    (tenant, request_id, agent_run_id, agent_type, source,
                     provider, model, est, iso()),
                )
        except ApiError:
            raise
        except Exception as e:  # noqa: BLE001
            if _is_unique_violation(e):
                raise ApiError("DUPLICATE_REQUEST",
                               f"request_id={request_id} 已存在，禁止重试") from e
            raise
        return {"balance": int(cur[0][0]), "reserved": int(cur[0][1])}

    # ------------------------------------------------------------ 结算 / 退款
    def ledger_row(self, tenant: str, request_id: str) -> dict | None:
        q = self.q
        with self.tx() as c:
            row = c.execute(
                f"""SELECT est_tokens, actual_tokens, state FROM dp_quota_ledger
                     WHERE tenant_code = {q} AND request_id = {q}""",
                (tenant, request_id),
            ).fetchone()
        if not row:
            return None
        return {"est_tokens": int(row[0]),
                "actual_tokens": None if row[1] is None else int(row[1]),
                "state": row[2]}

    def settle(self, tenant: str, request_id: str, actual: int,
               on_over_estimate: str = "charge_actual") -> dict:
        """结算：多退少补 + 幂等。

        - 只有 RESERVED 能迁 SETTLED，0 行 = 已结算过 -> 返回旧结果（不重复扣/退）
        - actual 超过"预扣前余额"时按可用额度截断（绝不允许负余额）

        ★ 计费口径 `on_over_estimate`（2026-10-28 用户拍板：按上游真实 usage 全额计费）：
          - `charge_actual`（默认/生产口径）：实收 = 上游 usage 报的实际用量，
            只受"可用余额"封顶。客户付的就是上游真实成本。
          - `truncate`（让利策略，opt-in）：实收 = min(上游实际用量, 本次估算额)，
            **超出估算的部分我方承担**。这不是技术修正，是定价让利。

        ★ 账本记的是**实收金额**（actual_eff），不是上游报的那个数 ——
          这样 `sum(账本 actual_tokens) == 桶 total_consumed` 恒成立（账实相符）。
          上游原始用量另记在返回值的 `upstream_actual` 与审计事件里。
          （以前账本记上游值、实扣记截断值，余额不足时两者会对不上。）
        """
        q = self.q
        with self.tx() as c:
            # ★ 先取 est 与可用额度，算出**实收**，再一次写账本 ——
            #   账本记实收（不是上游报的值），保证账实相符。
            est_row = c.execute(
                f"""SELECT est_tokens FROM dp_quota_ledger
                     WHERE tenant_code = {q} AND request_id = {q}""",
                (tenant, request_id),
            ).fetchone()
            if est_row is None:
                raise ApiError("BAD_REQUEST", f"账本无 request_id={request_id}")
            est = int(est_row[0])

            lock = " FOR UPDATE" if self.is_pg else ""
            b = c.execute(
                f"SELECT balance, reserved FROM dp_quota_bucket "
                f"WHERE tenant_code = {q} AND bucket_id = 0{lock}",
                (tenant,),
            ).fetchone()
            if not b:
                raise ApiError("TENANT_NOT_PROVISIONED", "配额桶不存在，实例未正确初始化")
            balance, reserved = int(b[0]), int(b[1])

            # 预扣前可用 = 当前余额 + 本次归还的预扣额
            capacity = balance + est
            upstream_actual = int(actual)
            if on_over_estimate == "truncate":
                # 让利策略：超出估算的部分我方承担
                charge = min(upstream_actual, est)
            else:
                # 默认：按上游真实用量全额计费
                charge = upstream_actual
            # 任何口径下都受"可用余额"封顶（绝不允许负余额）
            actual_eff = min(charge, capacity)
            truncated = actual_eff < upstream_actual

            claim = c.execute(
                f"""UPDATE dp_quota_ledger
                       SET actual_tokens = {q}, state = 'SETTLED', settled_at = {q}
                     WHERE tenant_code = {q} AND request_id = {q} AND state = 'RESERVED'""",
                (actual_eff, iso(), tenant, request_id),
            )
            if _affected(claim) == 0:
                row = c.execute(
                    f"""SELECT est_tokens, actual_tokens, state FROM dp_quota_ledger
                         WHERE tenant_code = {q} AND request_id = {q}""",
                    (tenant, request_id),
                ).fetchone()
                if not row:
                    raise ApiError("BAD_REQUEST", f"账本无 request_id={request_id}")
                b = c.execute(
                    f"SELECT balance FROM dp_quota_bucket WHERE tenant_code = {q} AND bucket_id = 0",
                    (tenant,),
                ).fetchone()
                return {"duplicate": True, "state": row[2],
                        "actual_tokens": None if row[1] is None else int(row[1]),
                        "upstream_actual": None if row[1] is None else int(row[1]),
                        "on_over_estimate": on_over_estimate,
                        "truncated": False, "balance_after": int(b[0]) if b else 0}

            upd = c.execute(
                f"""UPDATE dp_quota_bucket
                       SET balance = balance + {q},
                           total_consumed = total_consumed + {q},
                           reserved = reserved - {q},
                           version = version + 1,
                           updated_at = {q}
                     WHERE tenant_code = {q} AND bucket_id = 0 AND reserved >= {q}
                 RETURNING balance, total_consumed""",
                (est - actual_eff, actual_eff, est, iso(), tenant, est),
            ).fetchall()
            if not upd:
                # reserved 被改小 = 状态已损坏，宁可报错也不写出对不上的账
                raise ApiError("BAD_REQUEST", "reserved 不足，账本状态异常，已回滚")
            return {"duplicate": False, "state": "SETTLED", "actual_tokens": actual_eff,
                    "upstream_actual": upstream_actual,
                    "on_over_estimate": on_over_estimate,
                    "truncated": truncated, "balance_after": int(upd[0][0]),
                    "total_consumed": int(upd[0][1])}

    def fail(self, tenant: str, request_id: str, error_code: str) -> dict:
        """调用失败：预扣全额退回，不计量（与既有"失败不扣费"口径一致）。"""
        q = self.q
        with self.tx() as c:
            claim = c.execute(
                f"""UPDATE dp_quota_ledger
                       SET state = 'FAILED', error_code = {q}, settled_at = {q}
                     WHERE tenant_code = {q} AND request_id = {q} AND state = 'RESERVED'""",
                (error_code, iso(), tenant, request_id),
            )
            if _affected(claim) == 0:
                row = c.execute(
                    f"""SELECT state, actual_tokens FROM dp_quota_ledger
                         WHERE tenant_code = {q} AND request_id = {q}""",
                    (tenant, request_id),
                ).fetchone()
                if not row:
                    raise ApiError("BAD_REQUEST", f"账本无 request_id={request_id}")
                b = c.execute(
                    f"SELECT balance FROM dp_quota_bucket WHERE tenant_code = {q} AND bucket_id = 0",
                    (tenant,),
                ).fetchone()
                return {"duplicate": True, "state": row[0],
                        "balance_after": int(b[0]) if b else 0}

            est = c.execute(
                f"""SELECT est_tokens FROM dp_quota_ledger
                     WHERE tenant_code = {q} AND request_id = {q}""",
                (tenant, request_id),
            ).fetchone()[0]
            est = int(est)
            upd = c.execute(
                f"""UPDATE dp_quota_bucket
                       SET balance = balance + {q}, reserved = reserved - {q},
                           version = version + 1, updated_at = {q}
                     WHERE tenant_code = {q} AND bucket_id = 0 AND reserved >= {q}
                 RETURNING balance""",
                (est, est, iso(), tenant, est),
            ).fetchall()
            if not upd:
                raise ApiError("BAD_REQUEST", "reserved 不足，退款无法执行，已回滚")
            return {"duplicate": False, "state": "FAILED", "balance_after": int(upd[0][0])}

    # ------------------------------------------------------------ 清扫
    def sweep_reserved(self, tenant: str, older_than_s: int) -> dict:
        """崩溃留下的 RESERVED 必须兜底退款，否则客户会"钱少了但没调用"。"""
        q = self.q
        cutoff = iso(time.time() - older_than_s)
        with self.tx() as c:
            rows = c.execute(
                f"""SELECT request_id, est_tokens FROM dp_quota_ledger
                     WHERE tenant_code = {q} AND state = 'RESERVED' AND created_at < {q}""",
                (tenant, cutoff),
            ).fetchall()
            refunded = 0
            tokens = 0
            for rid, est in rows:
                claim = c.execute(
                    f"""UPDATE dp_quota_ledger
                           SET state = 'FAILED', error_code = 'SWEEP_TIMEOUT', settled_at = {q}
                         WHERE tenant_code = {q} AND request_id = {q} AND state = 'RESERVED'""",
                    (iso(), tenant, rid),
                )
                if _affected(claim) == 0:
                    continue
                c.execute(
                    f"""UPDATE dp_quota_bucket
                           SET balance = balance + {q}, reserved = reserved - {q},
                               version = version + 1, updated_at = {q}
                         WHERE tenant_code = {q} AND bucket_id = 0 AND reserved >= {q}""",
                    (int(est), int(est), iso(), tenant, int(est)),
                )
                refunded += 1
                tokens += int(est)
        return {"swept": refunded, "refunded_tokens": tokens, "cutoff": cutoff}

    # ------------------------------------------------------------ 审计
    def audit(self, tenant: str, kind: str, detail_json: str) -> None:
        """写审计事件。★ **失败必须静默**：审计是旁路的旁证，
        它万一写不进去，绝不能把一次已经完成扣费的调用连带搞成 500 ——
        账本才是对账的唯一真源，审计只服务于事后追查。"""
        q = self.q
        try:
            conn = self._conn()
            conn.execute(
                f"INSERT INTO dp_audit_event (tenant_code, kind, detail, created_at) "
                f"VALUES ({q}, {q}, {self._json_expr()}, {q})",
                (tenant, kind, detail_json, iso()),
            )
            conn.commit()
        except Exception:  # noqa: BLE001 —— 审计失败不上抛，见上面说明
            pass

    # ------------------------------------------------------ 用量出箱
    def ensure_outbox_columns(self) -> None:
        """幂等补齐出箱表的投递元数据列。

        为什么要这种方法而不是只改 DDL：生产 PG 上的表已经建好了，
        `CREATE TABLE IF NOT EXISTS` 对已存在的表是 no-op，改 DDL 也不会回填老表。
        ★ PG 有 `ADD COLUMN IF NOT EXISTS`，sqlite 没有 —— 所以 sqlite 侧要先读
        table_info 再决定加不加。两边行为必须等价。
        """
        want = {
            "attempts": "INTEGER NOT NULL DEFAULT 0",
            "last_error": "TEXT",
            "last_attempt_at": "TIMESTAMPTZ",
            "acked_at": "TIMESTAMPTZ",
        }
        if self.is_pg:
            conn = self._conn()
            # ★ 先查再补，不要无条件 ALTER：PG 的 ADD COLUMN IF NOT EXISTS 即使
            #   全部命中也是 no-op，但**拿锁在前** —— 任何 idle in transaction 的
            #   长事务（哪怕只是一条没提交的 SELECT）都会让 ALTER 排进锁队列，
            #   进而挡住后续对该表的全部查询（2026-10-28 生产踩过 15 分钟全表瘫痪）。
            have = {
                r[0] for r in conn.execute(
                    "SELECT column_name FROM information_schema.columns "
                    "WHERE table_name = 'dp_usage_outbox'").fetchall()
            }
            for col, decl in want.items():
                if col in have:
                    continue
                conn.execute("SET LOCAL lock_timeout = '3s'")
                conn.execute(f"ALTER TABLE dp_usage_outbox ADD COLUMN IF NOT EXISTS {col} {decl}")
            conn.commit()
            return
        conn = self._conn()
        have = {r[1] for r in conn.execute("PRAGMA table_info(dp_usage_outbox)").fetchall()}
        for col, decl in want.items():
            if col not in have:
                conn.execute(f"ALTER TABLE dp_usage_outbox ADD COLUMN {col} {decl}")
        conn.commit()

    def build_usage_packet(self, tenant: str, max_rows: int = 500,
                           signer=None) -> dict | None:
        """把未导出的终态账本行聚合成一个包，落出箱表并推进游标。

        全在同一个事务里：**分配包号 + 写包 + 推游标**必须原子，
        否则崩溃重启后会出现"游标过了但包没写"(永久丢账) 或 "写了两个同号包"(违反唯一约束)。

        @param signer: PacketSigner；不传则不签名（仅本机联调用）
        @return None 表示没有新账本行可导出（不是错误）
        """
        from .packet import build_payload, dumps

        q = self.q
        with self.tx() as c:
            row = c.execute(
                f"SELECT last_seq, last_packet_no FROM dp_usage_seq WHERE tenant_code = {q}",
                (tenant,),
            ).fetchone()
            if row is None:
                c.execute(
                    f"INSERT INTO dp_usage_seq (tenant_code, last_seq, last_packet_no) "
                    f"VALUES ({q}, 0, 0)",
                    (tenant,),
                )
                cur_seq, cur_no = 0, 0
            else:
                cur_seq, cur_no = int(row[0]), int(row[1])

            rows = c.execute(
                f"""SELECT id, agent_run_id, agent_type, source, provider, model,
                           est_tokens, actual_tokens, state, created_at, settled_at
                      FROM dp_quota_ledger
                     WHERE tenant_code = {q} AND id > {q}
                       AND state IN ('SETTLED', 'FAILED', 'REJECTED')
                     ORDER BY id ASC LIMIT {q}""",
                (tenant, cur_seq, max_rows),
            ).fetchall()
            if not rows:
                return None

            packet_no = cur_no + 1
            to_seq = int(rows[-1][0])
            payload = build_payload(tenant, packet_no, cur_seq + 1, to_seq, rows, iso())
            signature = signer.sign(payload) if signer else None

            c.execute(
                f"INSERT INTO dp_usage_outbox (tenant_code, packet_no, payload, signature) "
                f"VALUES ({q}, {q}, {self._json_expr()}, {q})",
                (tenant, packet_no, dumps(payload), signature),
            )
            c.execute(
                f"UPDATE dp_usage_seq SET last_seq = {q}, last_packet_no = {q} "
                f"WHERE tenant_code = {q}",
                (to_seq, packet_no, tenant),
            )
            return {"packet_no": packet_no, "from_seq": cur_seq + 1, "to_seq": to_seq,
                    "rows": len(rows), "payload": payload, "signature": signature}

    def _json_expr(self) -> str:
        """JSONB 列的适配：PG 要显式 cast（否则 jsonb 收到 text 直接报类型错），
        sqlite 里 payload 就是 TEXT，不用 cast。"""
        return f"{self.q}::jsonb" if self.is_pg else self.q

    def pending_packets(self, tenant: str, limit: int = 50) -> list[dict]:
        """取待上行的包。**必须按 packet_no 升序** —— 乱序投递会触发控制面的
        409 SEQ_GAP，那不是控制面苛刻，是我方真的在让对方看到断号。"""
        q = self.q
        rows = self._conn().execute(
            f"""SELECT id, packet_no, payload, signature, attempts
                  FROM dp_usage_outbox
                 WHERE tenant_code = {q} AND status <> 'ACKED'
                 ORDER BY packet_no ASC LIMIT {q}""",
            (tenant, limit),
        ).fetchall()
        out = []
        for r in rows:
            payload = r[2] if isinstance(r[2], dict) else json.loads(r[2])
            out.append({"id": int(r[0]), "packet_no": int(r[1]), "payload": payload,
                        "signature": r[3], "attempts": int(r[4] or 0)})
        # ★ SELECT 也必须收尾：autocommit=False 下不 commit，连接就停在
        #   idle in transaction，持着表锁把后续 ALTER/查询全堵死（2026-10-28 真机踩过）
        self._conn().commit()
        return out

    def set_packet_signature(self, pid: int, signature: str) -> None:
        """把本次实际发出的签名回写。用于「导出时没配密钥、投递时补签」的路径：
        库里存的签名必须等于真正发出去的那一份，否则排障时会误判成被改包。"""
        q = self.q
        conn = self._conn()
        conn.execute(
            f"UPDATE dp_usage_outbox SET signature = {q} WHERE id = {q}",
            (signature, pid),
        )
        conn.commit()

    def mark_packet_sent(self, pid: int) -> None:
        """发出去但还没回执。区分 SENT 是为了排障：卡在 SENT = 请求发出但收包方没处理完
        （或网络单向丢包），卡在 PENDING = 压根没发出去。"""
        q = self.q
        conn = self._conn()
        conn.execute(
            f"UPDATE dp_usage_outbox SET status = 'SENT', last_attempt_at = {q} WHERE id = {q}",
            (iso(), pid),
        )
        conn.commit()

    def mark_packet_acked(self, pid: int) -> None:
        q = self.q
        conn = self._conn()
        conn.execute(
            f"UPDATE dp_usage_outbox SET status = 'ACKED', acked_at = {q}, "
            f"last_error = NULL WHERE id = {q}",
            (iso(), pid),
        )
        conn.commit()

    def fail_packet(self, pid: int, error: str, backoff_until_iso: str | None = None) -> None:
        """投递失败：退回 PENDING 并累加 attempts，错误信息入库以便运维看。

        刻意**不**把后退到期时间做进 SQL：现在的实现靠调用方持有重试计划即可，
        过早引入调度列会让这条路径变复杂而收益为零。
        """
        q = self.q
        conn = self._conn()
        conn.execute(
            f"UPDATE dp_usage_outbox SET status = 'PENDING', attempts = attempts + 1, "
            f"last_error = {q}, last_attempt_at = {q} WHERE id = {q}",
            (error[:500], iso(), pid),
        )
        conn.commit()

    def outbox_stats(self, tenant: str) -> dict:
        q = self.q
        rows = self._conn().execute(
            f"""SELECT status, COUNT(*), MIN(packet_no), MAX(packet_no)
                  FROM dp_usage_outbox WHERE tenant_code = {q} GROUP BY status""",
            (tenant,),
        ).fetchall()
        stats = {r[0]: {"count": int(r[1]), "min_no": int(r[2] or 0), "max_no": int(r[3] or 0)}
                 for r in rows}
        seq = self._conn().execute(
            f"SELECT last_seq, last_packet_no FROM dp_usage_seq WHERE tenant_code = {q}",
            (tenant,),
        ).fetchone()
        stats["_cursor"] = {"last_seq": int(seq[0]) if seq else 0,
                            "last_packet_no": int(seq[1]) if seq else 0}
        # 只读路径同样要 commit 收尾（同 pending_packets 的教训）
        self._conn().commit()
        return stats


    # ------------------------------------------------------ 工具注册与审计
    def register_tool(self, tenant: str, spec: dict) -> int:
        """落一条工具注册。调用方必须先跑 toolspec.validate_registration。

        ★ 重复注册（同租户 + 同名 + 同版本）返回 False 而不是抛裸 IntegrityError。
          原因：唯一约束冲突在 PG 上是 IntegrityError，在 sqlite 上也是，
          但如果不在这里拦住，上层会看到 500 而不是 409 —— 排查时完全看不出
          是"这个工具已经注册过了"。
          语义上：**要改工具就升版本号**（1.0.0 -> 1.0.1），不就地覆盖 ——
          已有的运行快照引用的是具体版本，覆盖会让历史调用的语义漂移。
        """
        q = self.q
        conn = self._conn()
        version = str(spec.get("version") or "1.0.0")
        exists = conn.execute(
            f"SELECT 1 FROM dp_tool_registry WHERE tenant_code = {q} AND name = {q} "
            f"AND version = {q} LIMIT 1",
            (tenant, spec["name"], version)).fetchone()
        if exists:
            return 0
        cur = conn.execute(
            f"""INSERT INTO dp_tool_registry
                  (tenant_code, name, version, description, input_schema, output_schema,
                   risk_level, cred_ref, enabled, created_at)
                VALUES ({q}, {q}, {q}, {q}, {self._json_expr()}, {self._json_expr()},
                        {q}, {q}, {q}, {q})
                RETURNING id""",
            (tenant, spec["name"], version,
             spec.get("description") or "", json.dumps(spec["input_schema"]),
             json.dumps(spec.get("output_schema")) if spec.get("output_schema") else None,
             spec["risk_level"], spec.get("cred_ref"), True, iso()),
        )
        row = cur.fetchone()
        conn.commit()
        return int(row[0])

    def get_tool(self, tenant: str, name: str, version: str | None = None) -> dict | None:
        q = self.q
        conn = self._conn()
        if version:
            rows = conn.execute(
                f"""SELECT name, version, description, input_schema, output_schema,
                           risk_level, cred_ref, enabled
                      FROM dp_tool_registry
                     WHERE tenant_code = {q} AND name = {q} AND version = {q}""",
                (tenant, name, version)).fetchall()
        else:
            rows = conn.execute(
                f"""SELECT name, version, description, input_schema, output_schema,
                           risk_level, cred_ref, enabled
                      FROM dp_tool_registry
                     WHERE tenant_code = {q} AND name = {q}
                     ORDER BY version DESC LIMIT 1""",
                (tenant, name)).fetchall()
        if not rows:
            return None
        r = rows[0]
        return {"name": r[0], "version": r[1], "description": r[2],
                "input_schema": r[3] if isinstance(r[3], dict) else json.loads(r[3]),
                "output_schema": (r[4] if isinstance(r[4], dict) else json.loads(r[4]))
                if r[4] else None,
                "risk_level": r[5], "cred_ref": r[6], "enabled": bool(r[7])}

    def list_tools(self, tenant: str) -> list[dict]:
        q = self.q
        rows = self._conn().execute(
            f"SELECT name, version, risk_level, enabled FROM dp_tool_registry "
            f"WHERE tenant_code = {q} ORDER BY name, version", (tenant,)).fetchall()
        return [{"name": r[0], "version": r[1], "risk_level": r[2],
                 "enabled": bool(r[3])} for r in rows]

    # ------------------------------------------------------ Agent 定义
    def get_agent_def(self, tenant: str, code: str, version: int | None = None) -> dict | None:
        """取 Agent 定义（含 tool_allowlist）。version 为空取最新版。"""
        q = self.q
        conn = self._conn()
        if version is None:
            rows = conn.execute(
                f"""SELECT code, version, display_name, tool_allowlist
                      FROM dp_agent_def WHERE tenant_code = {q} AND code = {q}
                     ORDER BY version DESC LIMIT 1""", (tenant, code)).fetchall()
        else:
            rows = conn.execute(
                f"""SELECT code, version, display_name, tool_allowlist
                      FROM dp_agent_def WHERE tenant_code = {q} AND code = {q}
                       AND version = {q}""", (tenant, code, int(version))).fetchall()
        if not rows:
            return None
        r = rows[0]
        return {"code": r[0], "version": int(r[1]), "display_name": r[2],
                "tool_allowlist": r[3] if isinstance(r[3], list) else json.loads(r[3])}

    def upsert_agent_def(self, tenant: str, code: str, version: int, display_name: str,
                         tool_allowlist: list[str]) -> None:
        q = self.q
        conn = self._conn()
        conn.execute(
            f"""INSERT INTO dp_agent_def (tenant_code, code, version, display_name,
                                          model_policy, tool_allowlist, status, created_at)
                VALUES ({q}, {q}, {q}, {q}, {self._json_expr()}, {self._json_expr()},
                        'ACTIVE', {q})
                ON CONFLICT (tenant_code, code, version) DO UPDATE
                   SET tool_allowlist = EXCLUDED.tool_allowlist,
                       display_name = EXCLUDED.display_name""",
            (tenant, code, int(version), display_name, json.dumps({}),
             json.dumps(tool_allowlist), iso()))
        conn.commit()

    # ------------------------------------------------------ 运行期工具快照（第 3 层）
    def create_run_scope(self, run_id: str, tenant: str, tool_names: list[str]) -> bool:
        """冻结本次运行允许的工具集合。

        ★ 只能建一次：同一 run_id 再次调用返回 False（TOOL_RUN_FROZEN）。
          提示注入最现实的目标就是"给自己加权限"，所以**没有**追加接口——
          想换集合只能换新 run_id，而那要回到运行时重新起一轮。
        """
        q = self.q
        # ★ 必须用 tx() 给的 conn：PG 下 tx() 走连接池，与 _conn() 的 thread-local
        #   长连接不是同一条 —— 在外面先 SELECT 再在里面 INSERT 会查不到自己刚写的，
        #   并发下直接漏判"已冻结"。
        with self.tx() as conn:
            exists = conn.execute(
                f"SELECT 1 FROM dp_tool_run_scope WHERE run_id = {q} LIMIT 1",
                (run_id,)).fetchone()
            if exists:
                return False
            for name in sorted(set(tool_names)):
                conn.execute(
                    f"INSERT INTO dp_tool_run_scope (run_id, tenant_code, tool_name, created_at) "
                    f"VALUES ({q}, {q}, {q}, {q})", (run_id, tenant, name, iso()))
        return True

    def run_has_scope(self, run_id: str, tool_name: str) -> bool:
        q = self.q
        row = self._conn().execute(
            f"SELECT 1 FROM dp_tool_run_scope WHERE run_id = {q} AND tool_name = {q} LIMIT 1",
            (run_id, tool_name)).fetchone()
        return row is not None

    def run_scope(self, run_id: str) -> list[str]:
        q = self.q
        rows = self._conn().execute(
            f"SELECT tool_name FROM dp_tool_run_scope WHERE run_id = {q} ORDER BY tool_name",
            (run_id,)).fetchall()
        return [r[0] for r in rows]

    # ------------------------------------------------------ 调用审计
    def insert_invocation(self, tenant: str, run_id: str | None, tool_name: str,
                          args_digest: str, decision: str, decided_by: str | None,
                          result_digest: str | None, error_code: str | None,
                          latency_ms: int) -> None:
        """每次工具调用必落一行，**包括被拒的**。

        规范 03 §4：拒绝不留痕，出事后就无法复盘"当时到底是没权限还是没调用"。
        """
        q = self.q
        try:
            conn = self._conn()
            conn.execute(
                f"""INSERT INTO dp_tool_invocation
                      (tenant_code, run_id, tool_name, args_digest, decision, decided_by,
                       result_digest, error_code, latency_ms, created_at)
                    VALUES ({q}, {q}, {q}, {q}, {q}, {q}, {q}, {q}, {q}, {q})""",
                (tenant, run_id, tool_name, args_digest, decision, decided_by,
                 result_digest, error_code, int(latency_ms), iso()))
            conn.commit()
        except Exception:  # noqa: BLE001 —— 同 audit()：审计失败不能把调用连带搞成 500
            pass

    def list_invocations(self, tenant: str, limit: int = 50) -> list[dict]:
        q = self.q
        rows = self._conn().execute(
            f"""SELECT run_id, tool_name, args_digest, decision, decided_by,
                       result_digest, error_code, created_at
                  FROM dp_tool_invocation WHERE tenant_code = {q}
                 ORDER BY id DESC LIMIT {q}""", (tenant, limit)).fetchall()
        return [{"run_id": r[0], "tool_name": r[1], "args_digest": r[2],
                 "decision": r[3], "decided_by": r[4], "result_digest": r[5],
                 "error_code": r[6], "created_at": _ts(r[7])} for r in rows]

    # ------------------------------------------------------ 人审工单
    def create_approval(self, ap: dict) -> None:
        q = self.q
        conn = self._conn()
        conn.execute(
            f"""INSERT INTO dp_tool_approval
                  (id, tenant_code, run_id, tool_name, risk_level, args_digest,
                   params_summary, status, expires_at, created_at)
                VALUES ({q}, {q}, {q}, {q}, {q}, {q}, {q}, 'PENDING', {q}, {q})""",
            (ap["id"], ap["tenant"], ap.get("run_id"), ap["tool_name"], ap["risk_level"],
             ap["args_digest"], ap["params_summary"], ap["expires_at"], iso()))
        conn.commit()

    def get_approval(self, approval_id: str) -> dict | None:
        q = self.q
        rows = self._conn().execute(
            f"""SELECT id, tenant_code, run_id, tool_name, risk_level, args_digest,
                       params_summary, status, decided_by, expires_at, created_at
                  FROM dp_tool_approval WHERE id = {q}""", (approval_id,)).fetchall()
        if not rows:
            return None
        r = rows[0]
        return {"id": r[0], "tenant": r[1], "run_id": r[2], "tool_name": r[3],
                "risk_level": r[4], "args_digest": r[5], "params_summary": r[6],
                "status": r[7], "decided_by": r[8],
                "expires_at": _ts(r[9]), "created_at": _ts(r[10])}

    def list_approvals(self, tenant: str, status: str | None = None,
                       limit: int = 50) -> list[dict]:
        q = self.q
        if status:
            rows = self._conn().execute(
                f"""SELECT id, tool_name, risk_level, params_summary, status, decided_by,
                           expires_at, created_at
                      FROM dp_tool_approval WHERE tenant_code = {q} AND status = {q}
                     ORDER BY created_at DESC LIMIT {q}""", (tenant, status, limit)).fetchall()
        else:
            rows = self._conn().execute(
                f"""SELECT id, tool_name, risk_level, params_summary, status, decided_by,
                           expires_at, created_at
                      FROM dp_tool_approval WHERE tenant_code = {q}
                     ORDER BY created_at DESC LIMIT {q}""", (tenant, limit)).fetchall()
        return [{"id": r[0], "tool_name": r[1], "risk_level": r[2],
                 "params_summary": r[3], "status": r[4], "decided_by": r[5],
                 "expires_at": _ts(r[6]), "created_at": _ts(r[7])} for r in rows]

    def expire_approvals(self, tenant: str, now_iso: str) -> int:
        """超时**自动拒绝**（EXPIRED），不是自动通过。
        审批沉默 ≠ 审批同意，这是人审机制唯一不能让步的方向。"""
        q = self.q
        conn = self._conn()
        cur = conn.execute(
            f"UPDATE dp_tool_approval SET status = 'EXPIRED' "
            f"WHERE tenant_code = {q} AND status = 'PENDING' AND expires_at <= {q}",
            (tenant, now_iso))
        conn.commit()
        return int(cur.rowcount if cur.rowcount is not None and cur.rowcount >= 0 else 0)

    def decide_approval(self, approval_id: str, status: str, user_id: str,
                        now_iso: str) -> dict:
        """人审落定。只对 PENDING 生效；已 EXPIRED/已决的工单不可被改写。"""
        q = self.q
        conn = self._conn()
        cur = conn.execute(
            f"UPDATE dp_tool_approval SET status = {q}, decided_by = {q}, decided_at = {q} "
            f"WHERE id = {q} AND status = 'PENDING'",
            (status, user_id, now_iso, approval_id))
        conn.commit()
        n = int(cur.rowcount if cur.rowcount is not None and cur.rowcount >= 0 else 0)
        return {"updated": n, "approval_id": approval_id, "status": status}


# ---------------------------------------------------------------- helpers

def _gate_rejection(conn, tenant: str, est: int) -> ApiError:
    """闸门拒绝的两种原因必须区分，否则运维会把配置错误当成配额用完。"""
    q = "%s" if not isinstance(conn, sqlite3.Connection) else "?"
    row = conn.execute(
        f"SELECT balance FROM dp_quota_bucket WHERE tenant_code = {q} AND bucket_id = 0",
        (tenant,),
    ).fetchone()
    if row is None:
        return ApiError("TENANT_NOT_PROVISIONED",
                        f"租户 {tenant} 无配额桶，实例未初始化或 tenant 配错")
    return ApiError("QUOTA_EXHAUSTED",
                    f"余额不足：需要 {est}，剩余 {int(row[0])}", {"balance": int(row[0])})


def _affected(cur) -> int:
    if cur is None:
        return 0
    rc = getattr(cur, "rowcount", None)
    if rc is not None and rc >= 0:
        return int(rc)
    # 某些驱动在 RETURNING 时 rowcount 不可靠，退化用 fetchall 长度
    try:
        return len(cur.fetchall())
    except Exception:  # noqa: BLE001
        return 0


def _is_unique_violation(e: Exception) -> bool:
    name = type(e).__name__
    if name in ("UniqueViolation", "IntegrityError"):
        return True
    msg = str(e).lower()
    return "unique" in msg or "duplicate key" in msg


def _period_start_of(period_end_iso: str) -> str:
    """以 period_end 倒推一个自然月，近似 period_start。用于"本周期已用"统计。"""
    from datetime import timedelta

    end = datetime.strptime(period_end_iso, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)
    start = end - timedelta(days=31)
    return start.strftime("%Y-%m-%dT%H:%M:%SZ")


def _ext_name(stmt: str) -> str:
    """从 `CREATE EXTENSION IF NOT EXISTS vector` 里取扩展名，用于跳过时如实上报。"""
    toks = [t for t in re.split(r"\s+", stmt.strip().rstrip(";")) if t]
    return toks[-1] if toks else stmt[:40]


def _split_sql(script: str) -> list[str]:
    out = []
    for chunk in script.split(";"):
        s = "\n".join(
            ln for ln in chunk.splitlines() if not ln.strip().startswith("--")
        ).strip()
        if s:
            out.append(s)
    return out


def translate_ddl_to_sqlite(pg_ddl: str) -> str:
    """把 PG DDL 翻译成 sqlite DDL。

    刻意不做通用翻译器，只覆盖 001_schema.sql 实际用到的构造；
    遇到未知构造直接报错，避免"静默翻译错"导致验证在假表结构上通过。
    """
    s = re.sub(r"CREATE EXTENSION[^;]*;", "", pg_ddl, flags=re.I)
    # PG 的 ::cast 语法 sqlite 不支持；必须在类型名替换之前剥掉，
    # 否则 '{}'::jsonb 会先变成 '{}'::TEXT 再报 unrecognized token ":"
    s = re.sub(
        r"::\s*(?:jsonb|json|text|varchar|bigint|int8|int4|int|integer|smallint|numeric|timestamptz|timestamp)",
        "", s, flags=re.I,
    )
    s = re.sub(r"BIGSERIAL\s+PRIMARY\s+KEY", "INTEGER PRIMARY KEY AUTOINCREMENT", s, flags=re.I)
    s = re.sub(r"\bJSONB\b", "TEXT", s, flags=re.I)
    s = re.sub(r"\bTIMESTAMPTZ\b", "TEXT", s, flags=re.I)
    s = re.sub(r"\bSMALLINT\b", "INTEGER", s, flags=re.I)
    # sqlite 要求 DEFAULT 后跟表达式时必须加括号：DEFAULT (expr)
    s = re.sub(r"\bnow\(\)", "(strftime('%Y-%m-%dT%H:%M:%SZ','now'))", s, flags=re.I)
    s = re.sub(r"vector\(\d+\)", "TEXT", s, flags=re.I)
    leftover = re.findall(r"\b(?:SERIAL|UUID|GEN_RANDOM_UUID|TSVECTOR|DEFAULT\s+gen_random_uuid\(\))\b", s, flags=re.I)
    if leftover:
        raise SystemExit(f"DDL 含未支持的 PG 构造，需人工扩展翻译器: {sorted(set(leftover))}")
    return s
