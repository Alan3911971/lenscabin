"""用量上行（export → sync）端到端验证。

要证明的不是"代码能跑"，而是**离线优先这条设计真的成立**：

    T1   导出：只有终态账本行（SETTLED/FAILED/REJECTED）进包，RESERVED 不许进
    T2   序号：包号每次 +1，行游标 from_seq = 上一包 to_seq + 1（不重不漏）
    T3   首投：201 APPLIED，出箱标记 ACKED
    T4   重投：同包再来一次 → ALREADY_APPLIED，控制面累计**不翻倍**
    T5   断网：包堆在出箱 attempts 累加但不丢；本地调用不受影响
    T6   恢复：一次补投按 packet_no 升序把积压补齐
    T7   对账：控制面累计 == 各包合计 == 本地账本 SETTLED 实际消耗
    T8   断号：对方收到跳号 → 409 SEQ_GAP，且 Syncer **停在断点不往后投**
    T9   篡改：改包体 / 换签名 → 被拒且**不落库**
    T10  失败：FAILED 行以 refunded_tokens 上报，不计入 model_tokens

跑法：
    python verify/e2e_sync.py                                    # sqlite
    AP_E2E_PG=postgresql://u@h:p  python verify/e2e_sync.py      # 真实 PG，同一套断言
"""

from __future__ import annotations

import json
import os
import shutil
import sys
import tempfile
from datetime import datetime, timedelta, timezone

HERE = os.path.dirname(os.path.abspath(__file__))          # .../verify
ROOT = os.path.dirname(HERE)                               # .../_agent_platform_p0
GW = os.path.join(ROOT, "gateway")                         # agentp 包在这下面
sys.path.insert(0, GW)
sys.path.insert(0, HERE)

import yaml  # noqa: E402
from cryptography.hazmat.primitives import serialization  # noqa: E402
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey  # noqa: E402

from agentp.config import Config  # noqa: E402
from agentp.errors import ApiError  # noqa: E402
from agentp.gate import GateService, TicketManager  # noqa: E402
from agentp.packet import PacketSigner, packet_to_wire, payload_sha256  # noqa: E402
from agentp.store import Store  # noqa: E402
from agentp.syncer import Syncer  # noqa: E402
from agentp.ticket import ClockGuard, PublicKeyRing, issue_ticket  # noqa: E402

from cp_reference_receiver import ControlPlaneServer, ControlPlaneStub  # noqa: E402

SCHEMA = os.path.join(ROOT, "init", "001_schema.sql")
KID = "k2026a"
TENANT = "acme"

PASS = FAIL = 0
FAILED: list[str] = []


def check(name: str, cond: bool, detail: object = "") -> bool:
    global PASS, FAIL
    ok = bool(cond)
    if ok:
        PASS += 1
        print(f"  PASS  {name}" + (f"   {detail}" if detail else ""))
    else:
        FAIL += 1
        FAILED.append(name)
        print(f"  FAIL  {name}   <- {detail}")
    return ok


def iso_after(**kw) -> str:
    dt = datetime.now(timezone.utc) + timedelta(**kw)
    return dt.strftime("%Y-%m-%dT%H:%M:%SZ")


# ---------------------------------------------------------------- 环境

class Env:
    """一个独立数据面实例（config / 密钥 / 库 都是本用例私有的）。"""

    def __init__(self, name: str):
        self.dir = tempfile.mkdtemp(prefix=f"apsync_{name}_")
        self.tickets = os.path.join(self.dir, "tickets")
        self.pubkeys = os.path.join(self.dir, "pubkeys")
        os.makedirs(self.tickets)
        os.makedirs(self.pubkeys)

        self.pg_admin = os.environ.get("AP_E2E_PG", "").strip().rstrip("/")
        self.is_pg = bool(self.pg_admin)
        if self.is_pg:
            import psycopg
            self.pg_db = f"aps_{name}_{os.urandom(3).hex()}"
            with psycopg.connect(self.pg_admin, autocommit=True) as c:
                c.execute(f'DROP DATABASE IF EXISTS "{self.pg_db}"')
                c.execute(f'CREATE DATABASE "{self.pg_db}"')
            self.dsn = f"{self.pg_admin}/{self.pg_db}"
        else:
            self.pg_db = ""
            self.dsn = "sqlite:///" + os.path.join(self.dir, "ap.db").replace("\\", "/")

        # 控制面签票的私钥（票 = 控制面 → 数据面）
        self.key = Ed25519PrivateKey.generate()
        with open(os.path.join(self.pubkeys, f"{KID}.pem"), "wb") as f:
            f.write(self.key.public_key().public_bytes(
                encoding=serialization.Encoding.PEM,
                format=serialization.PublicFormat.SubjectPublicKeyInfo))

        # 数据面上行签包的私钥（包 = 数据面 → 控制面）。方向相反，绝不共用上面那把
        self.dp_key = Ed25519PrivateKey.generate()
        self.dp_pem = os.path.join(self.dir, "dp_sign.pem")
        with open(self.dp_pem, "wb") as f:
            f.write(self.dp_key.private_bytes(
                encoding=serialization.Encoding.PEM,
                format=serialization.PrivateFormat.PKCS8,
                encryption_algorithm=serialization.NoEncryption()))
        self.dp_pub_dir = os.path.join(self.dir, "dp_pub")
        os.makedirs(self.dp_pub_dir)
        with open(os.path.join(self.dp_pub_dir, f"{KID}.pem"), "wb") as f:
            f.write(self.dp_key.public_key().public_bytes(
                encoding=serialization.Encoding.PEM,
                format=serialization.PublicFormat.SubjectPublicKeyInfo))
        self.signer = PacketSigner(self.dp_key, KID)

        self.cfg_path = os.path.join(self.dir, "platform.yaml")
        self.raw = {
            "version": 1,
            "tenant": TENANT,
            "gateway": {"listen": "127.0.0.1:0", "request_timeout_ms": 30000,
                        "max_est_tokens_per_request": 8192, "reserved_sweep_after_s": 60},
            "quota": {"on_expired": "read_only", "clock_skew_tolerance_s": 300,
                      "on_over_estimate": "charge_actual"},
            "providers": [{"name": "mock-a", "kind": "mock", "model_default": "mock-1",
                           "concurrency": 32, "queue_max": 128, "queue_timeout_ms": 5000,
                           "mock_delay_ms": 0, "mock_actual_tokens": 3,
                           "mock_fail_rate": 0.0,
                           "breaker": {"error_rate": 0.99, "window_s": 60, "open_s": 1}}],
            "model_policy": {"default": {"primary": "mock-a"},
                             "agents": {"CONTENT_CREATE": {"primary": "mock-a",
                                                           "max_tokens": 512}}},
            "tools": {"enabled": ["crm.read_contact"], "exec_enabled": False,
                      "egress_enabled": False},
            "sync": {"mode": "online", "packet_max_rows": 500, "packet_interval_s": 300,
                     "signing_key": self.dp_pem, "request_timeout_s": 5.0},
        }
        self.write_cfg()

    def write_cfg(self) -> None:
        with open(self.cfg_path, "w", encoding="utf-8") as f:
            yaml.safe_dump(self.raw, f, allow_unicode=True, sort_keys=False)

    def ticket(self, rev: int = 7, ceiling: int = 100000) -> str:
        payload = {
            "v": 1, "tenant": TENANT, "ticket_no": f"T-{rev:04d}", "rev": rev,
            "period_start": iso_after(days=-1), "period_end": iso_after(days=30),
            "grace_until": iso_after(days=37), "ceiling_token": ceiling,
            "caps": {"model": True, "tool_read": True, "tool_write": False,
                     "tool_exec": False, "egress": False},
            "iat": iso_after(minutes=-1), "exp": iso_after(days=37),
        }
        return issue_ticket(self.key, KID, payload)

    def boot(self) -> "Env":
        self._store = Store(self.dsn)
        # 本机是官方 PG 裸包没装 pgvector；生产镜像自带。只旁路这一种缺失，且必须说出来
        self._store.ensure_schema(SCHEMA, allow_missing_extensions=self.is_pg)
        if self._store.missing_extensions:
            print(f"  NOTE  后端缺扩展已跳过：{self._store.missing_extensions}"
                  f"（生产镜像自带，不影响账本断言）")
        self._store.ensure_outbox_columns()
        with open(os.path.join(self.tickets, "t.ticket"), "w",
                  encoding="utf-8", newline="\n") as f:
            f.write(self.ticket())
        self.rebuild()
        return self

    def rebuild(self) -> None:
        """按当前 self.raw 重建 Config / TicketManager / GateService。

        改了 provider 的 mock_fail_rate 之后**必须**重建，否则"配置改了但实例里还是旧的"
        —— 这种假阳性比直接报错更危险。
        """
        self.write_cfg()
        cfg = Config(self.raw, self.cfg_path)
        clock = ClockGuard(cfg.quota.clock_skew_tolerance_s)
        tm = TicketManager(cfg, self._store, PublicKeyRing(self.pubkeys), clock)
        res = tm.load_from_dir(self.tickets)
        self._cfg = cfg
        self._tm = tm
        self._gate = GateService(cfg, self._store, tm, clock)
        if not res.get("applied"):
            raise RuntimeError(f"票未生效，后续断言无意义：{res.get('errors')}")

    def store(self) -> Store:
        return self._store

    def gate(self) -> GateService:
        return self._gate

    # -------------------------------------------------- 直连 SQL 辅助
    def query(self, sql: str, params: tuple = ()) -> list:
        return self._store._conn().execute(sql, params).fetchall()

    def exec(self, sql: str, params: tuple = ()) -> None:
        conn = self._store._conn()
        conn.execute(sql, params)
        conn.commit()

    def cleanup(self) -> None:
        try:
            self._store.close()
        except Exception:  # noqa: BLE001
            pass
        if self.is_pg and self.pg_db:
            try:
                import psycopg
                with psycopg.connect(self.pg_admin, autocommit=True) as c:
                    c.execute(f'DROP DATABASE IF EXISTS "{self.pg_db}"')
            except Exception as err:  # noqa: BLE001
                print(f"  WARN  删测试库失败：{err}")
        shutil.rmtree(self.dir, ignore_errors=True)


def one_call(env: Env, i: int, max_tokens: int = 8) -> dict:
    """走一次完整闸门调用（预扣 → 供应商 → 结算），落一条 SETTLED 账本行。"""
    return env.gate().chat(
        TENANT, f"R{i}", None,
        {"agent_type": "CONTENT_CREATE", "source": "PIPELINE",
         "messages": [{"role": "user", "content": f"c{i}"}],
         "max_tokens": max_tokens})


def outbox_row(env: Env, packet_no: int) -> dict:
    """取出箱里某一包的原始行（payload 还原成 dict）。"""
    rows = env.query(
        f"SELECT id, packet_no, payload, signature FROM dp_usage_outbox "
        f"WHERE tenant_code={env.store().q} AND packet_no={env.store().q}",
        (TENANT, packet_no))
    if not rows:
        return {}
    payload = rows[0][2] if isinstance(rows[0][2], dict) else json.loads(rows[0][2])
    return {"id": int(rows[0][0]), "packet_no": int(rows[0][1]),
            "payload": payload, "signature": rows[0][3]}


# ---------------------------------------------------------------- 用例

def main() -> int:
    print("=" * 78)
    print("Agent 平台 · 用量上行（export → sync）端到端验证")
    print(f"后端 = {'PostgreSQL' if os.environ.get('AP_E2E_PG') else 'sqlite'}"
          f"   （设 AP_E2E_PG 可在真实 PG 上跑同一套断言）")
    print("=" * 78)

    env = Env("cp").boot()
    stub = None
    cp = None
    cp_alive = False

    try:
        # ---------------- T1 / T2
        print("\n── T1/T2 导出内容与序号连续性")
        for i in range(6):
            one_call(env, i)
        pk1 = env.store().build_usage_packet(TENANT, signer=env.signer)
        check("T1.1 有包产出", pk1 is not None,
              f"packet_no={pk1['packet_no'] if pk1 else None}")
        check("T1.2 6 条调用全部进包", pk1["rows"] == 6, f"rows={pk1['rows']}")
        check("T1.3 包体只含脱敏聚合，不含对话原文",
              "c0" not in json.dumps(pk1["payload"], ensure_ascii=False))
        check("T2.1 首个包号 = 1", pk1["packet_no"] == 1, f"no={pk1['packet_no']}")
        check("T2.2 行游标闭合 [1,6]", pk1["from_seq"] == 1 and pk1["to_seq"] == 6,
              f"[{pk1['from_seq']},{pk1['to_seq']}]")

        # RESERVED 是"钱扣住了还没定论"，导出它等于把未结算的钱当成已消耗报上去
        env.store().reserve_and_record(TENANT, "STUCK-1", None, "CONTENT_CREATE", None,
                                       "mock-a", "mock-1", 10)
        check("T1.4 RESERVED 行被排除（无新终态行则不造空包）",
              env.store().build_usage_packet(TENANT, signer=env.signer) is None)

        # ---------------- T3 / T4
        print("\n── T3/T4 首次投递与幂等重放")
        stub = ControlPlaneStub(env.dp_pub_dir)
        cp = ControlPlaneServer(stub).start()
        cp_alive = True
        print(f"  [参考收包器] {cp.url}")
        sy = Syncer(env.store(), TENANT, cp.url, timeout=5.0)
        out1 = sy.sync_once()
        check("T3.1 首次投递被收下（201 APPLIED）", out1.applied == [1], f"{out1.as_dict()}")
        st1 = env.store().outbox_stats(TENANT)
        check("T3.2 包状态置为 ACKED", st1.get("ACKED", {}).get("count") == 1, f"{st1}")
        after_first = stub.totals(TENANT)

        # 把已 ACKED 的包退回待投，模拟"我方又重发了一次同一个包"
        env.exec(f"UPDATE dp_usage_outbox SET status='PENDING' "
                 f"WHERE packet_no={env.store().q}", (1,))
        out2 = sy.sync_once()
        check("T4.1 重投返回 ALREADY_APPLIED 而非再次 APPLIED",
              out2.already == [1] and not out2.applied, f"{out2.as_dict()}")
        after_replay = stub.totals(TENANT)
        check("T4.2 控制面累计未翻倍（幂等生效）",
              after_replay["model_tokens"] == after_first["model_tokens"],
              f"{after_first['model_tokens']} vs {after_replay['model_tokens']}")
        check("T4.3 控制面该包号只存了一行记录",
              after_replay["packet_rows"] == 1, f"rows={after_replay['packet_rows']}")

        # ---------------- T5 / T6
        print("\n── T5/T6 断网堆积与恢复补齐")
        dead_port = cp.stopped()          # 停服 = 模拟控制面不可达
        cp_alive = False
        dead = Syncer(env.store(), TENANT, f"http://127.0.0.1:{dead_port}", timeout=0.8)
        for i in range(6, 10):
            one_call(env, i)              # 断网期间本地照常扣费记账

        made: list[int] = []
        while True:
            p = env.store().build_usage_packet(TENANT, max_rows=2, signer=env.signer)
            if p is None:
                break
            made.append(p["packet_no"])
        check("T5.1 断网期间仍能离线打包", len(made) >= 2, f"packets={made}")

        out3 = dead.sync_once()
        check("T5.2 投递失败被记录（不是静默吞掉）", len(out3.failed) == 1, f"{out3.as_dict()}")
        st2 = env.store().outbox_stats(TENANT)
        check("T5.3 失败包退回 PENDING，未丢失也未误标成功",
              st2.get("PENDING", {}).get("max_no") == made[-1],
              f"pending={st2.get('PENDING')}")
        attempts = int(env.query(
            f"SELECT attempts FROM dp_usage_outbox WHERE tenant_code={env.store().q} "
            f"AND packet_no={env.store().q}", (TENANT, made[0]))[0][0])
        check("T5.4 失败计入 attempts（运维能看到重试次数）", attempts >= 1,
              f"attempts={attempts}")

        cp = ControlPlaneServer(stub).start()     # 同一个 stub = 同一份已收记录
        cp_alive = True
        sy = Syncer(env.store(), TENANT, cp.url, timeout=5.0)
        rounds, last = 0, None
        while rounds < 10:
            last = sy.sync_once()
            rounds += 1
            if last.ok and not last.applied and not last.already:
                break
        check("T6.1 恢复后积压全部补齐且无失败", last.ok, f"rounds={rounds} {last.as_dict()}")
        st3 = env.store().outbox_stats(TENANT)
        check("T6.2 所有包均 ACKED", st3.get("ACKED", {}).get("count") == len(made) + 1,
              f"acked={st3.get('ACKED')} 期望={len(made) + 1}")
        check("T6.3 出箱无残留待投/在途",
              "PENDING" not in st3 and "SENT" not in st3, f"{st3}")

        # ---------------- T7
        print("\n── T7 三方对账（控制面 / 各包合计 / 本地账本）")
        cp_tot = stub.totals(TENANT)
        q = env.store().q
        local = int(env.query(
            f"SELECT COALESCE(SUM(actual_tokens),0) FROM dp_quota_ledger "
            f"WHERE tenant_code={q} AND state='SETTLED'", (TENANT,))[0][0])
        check("T7.1 控制面累计 == 本地账本 SETTLED 实际消耗",
              cp_tot["model_tokens"] == local, f"cp={cp_tot['model_tokens']} local={local}")
        pkt_sum = 0
        for r in env.query(f"SELECT payload FROM dp_usage_outbox WHERE tenant_code={q}",
                           (TENANT,)):
            pl = r[0] if isinstance(r[0], dict) else json.loads(r[0])
            pkt_sum += int(pl["totals"]["model_tokens"])
        check("T7.2 控制面累计 == 各包合计",
              cp_tot["model_tokens"] == pkt_sum, f"cp={cp_tot['model_tokens']} pkt={pkt_sum}")
        cur = env.store().outbox_stats(TENANT)["_cursor"]
        check("T7.3 双方最后包号一致（无断号、无重复）",
              cur["last_packet_no"] == cp_tot["last_packet_no"],
              f"dp={cur['last_packet_no']} cp={cp_tot['last_packet_no']}")
        reserved = int(env.query(
            f"SELECT COUNT(*) FROM dp_quota_ledger WHERE tenant_code={q} "
            f"AND state='RESERVED'", (TENANT,))[0][0])
        check("T7.4 那条 RESERVED 仍未上行（钱没结算就不许报）", reserved == 1,
              f"reserved={reserved}")

        # ---------------- T8
        print("\n── T8 断号：控制面 409 SEQ_GAP，且我方停在断点")
        last_no = cur["last_packet_no"]
        env.exec(f"UPDATE dp_usage_outbox SET status='PENDING' "
                 f"WHERE packet_no={env.store().q}", (last_no,))
        fresh_stub = ControlPlaneStub(env.dp_pub_dir)   # 空控制面：下一个期望包号是 1
        fresh_cp = ControlPlaneServer(fresh_stub).start()
        out4 = Syncer(env.store(), TENANT, fresh_cp.url, timeout=5.0).sync_once()
        check("T8.1 跳号被控制面挡下（Syncer 收到 409 记为 gap）",
              out4.gap_at == last_no and not out4.applied, f"{out4.as_dict()}")
        check("T8.2 我方停在断点，没有继续投更后面的包",
              len(out4.failed) == 0 and len(out4.applied) == 0, f"{out4.as_dict()}")
        check("T8.3 空控制面什么都没落库（不丢账也不误收）",
              fresh_stub.totals(TENANT)["packet_rows"] == 0, f"{fresh_stub.totals(TENANT)}")
        # ★ 验签在查重/查序之前 —— 想测到 SEQ_GAP 分支，包本身得是合法签名的，
        #   否则只会先撞上 401。这不是控制面苛刻，是没有签名的包根本不配进入业务判断。
        fake = {"v": 1, "tenant_code": TENANT, "packet_no": 9,
                "from_seq": 1, "to_seq": 1, "row_count": 0,
                "exported_at": iso_after(), "totals": {}, "by_model": []}
        code, body = fresh_stub.apply(
            {"tenant_code": TENANT, "packet_no": 9, "from_seq": 1, "to_seq": 1,
             "payload": fake, "payload_sha256": payload_sha256(fake),
             "signature": env.signer.sign(fake), "kid": KID})
        check("T8.4 文档 5.3 语义：期望 1 却来了别的号 → SEQ_GAP",
              code == 409 and body.get("code") == "SEQ_GAP", f"{code} {body}")
        fresh_cp.stopped()
        env.exec(f"UPDATE dp_usage_outbox SET status='ACKED' "
                 f"WHERE packet_no={env.store().q}", (last_no,))

        # ---------------- T9
        print("\n── T9 篡改与伪造签名")
        good = outbox_row(env, 1)
        tampered = json.loads(json.dumps(good["payload"]))
        tampered["totals"]["model_tokens"] = 999999999
        # ★ 要撞到「同号不同内容」这条分支，包必须**签名有效**（用真私钥重签），
        #   否则会先被验签挡在 401 —— 测的是同一把锁的另一个环节。
        #   真实场景对应的是：数据面自己出了 bug，把同一个包号发了两次且内容不同。
        tampered_sig = env.signer.sign(tampered)
        code, body = stub.apply({"tenant_code": TENANT, "packet_no": 1,
                                 "from_seq": tampered["from_seq"],
                                 "to_seq": tampered["to_seq"],
                                 "payload": tampered,
                                 "payload_sha256": payload_sha256(tampered),
                                 "signature": tampered_sig, "kid": KID})
        check("T9.1 同号但内容不同被拒（SHA_MISMATCH）",
              code == 409 and body.get("code") == "PACKET_SHA_MISMATCH", f"{code} {body}")
        check("T9.2 篡改没有被写进控制面",
              stub.totals(TENANT)["model_tokens"] == cp_tot["model_tokens"],
              f"{stub.totals(TENANT)}")
        code, body = fresh_stub.apply({"tenant_code": TENANT, "packet_no": 1,
                                       "from_seq": 1, "to_seq": 1,
                                       "payload": tampered,
                                       "payload_sha256": payload_sha256(tampered),
                                       "signature": good["signature"], "kid": KID})
        check("T9.3 换掉内容沿用旧签名 → 验签失败被拒（401）",
              code == 401 and body.get("code") == "PACKET_BAD_SIGNATURE", f"{code} {body}")

        # ---------------- T10
        print("\n── T10 失败调用：退款单独上报，不计入消耗")
        bal_before = int(env.store().bucket(TENANT)["balance"])
        env.raw["providers"][0]["mock_fail_rate"] = 1.0
        env.rebuild()
        err = None
        try:
            one_call(env, 200)
        except ApiError as e:
            err = e.code
        check("T10.1 provider 全失败时闸门抛出明确错误", err is not None, f"code={err}")
        q = env.store().q
        row = env.query(
            f"SELECT state, est_tokens, actual_tokens FROM dp_quota_ledger "
            f"WHERE tenant_code={q} AND request_id={q}", (TENANT, "R200"))
        check("T10.2 账本行落到终态 FAILED（不会永远挂 RESERVED）",
              bool(row) and row[0][0] == "FAILED", f"{row}")
        bal_after = int(env.store().bucket(TENANT)["balance"])
        check("T10.3 失败不扣费：预扣已原额退回", bal_after == bal_before,
              f"{bal_before} -> {bal_after}")

        pkf = None
        while True:
            x = env.store().build_usage_packet(TENANT, signer=env.signer)
            if x is None:
                break
            pkf = x
        if pkf is None:
            check("T10.4 拿到含失败行的包", False, "无包产出")
        else:
            tot = pkf["payload"]["totals"]
            check("T10.4 失败行以 refunded_tokens 上报且 > 0",
                  tot["refunded_tokens"] > 0 and tot["failed_count"] > 0, f"{tot}")
            check("T10.5 失败不计入 model_tokens（不虚增消耗）",
                  tot["model_tokens"] == 0, f"{tot}")
            code, body = stub.apply({"tenant_code": TENANT, "packet_no": pkf["packet_no"],
                                     "from_seq": pkf["from_seq"], "to_seq": pkf["to_seq"],
                                     "payload": pkf["payload"],
                                     "payload_sha256": payload_sha256(pkf["payload"]),
                                     "signature": pkf["signature"], "kid": KID})
            check("T10.6 含退款的包能被正常收下", code == 201, f"{code} {body}")
            check("T10.7 失败调用不增加控制面的 token 累计",
                  stub.totals(TENANT)["model_tokens"] == cp_tot["model_tokens"],
                  f"{stub.totals(TENANT)}")

        # ---------------- T11 投递时签名（补签历史包 / kid 透传）
        # 这三条对应两个真实会踩的坑：①导出时没配 signing_key 的包以 signature=NULL
        # 落库，若只在导出时签，这批包永远 401 且 attempts 涨满后队头永久卡死；
        # ②wire 里 kid 恒为 None，一旦控制面加第二把公钥（轮换/多实例），
        # 所有在飞的包立刻变 KID_REQUIRED 被拒 —— 等于"加钥匙"变成全量断服。
        print("\n── T11 投递时签名与 kid 透传")
        wire_kid = packet_to_wire({"tenant_code": TENANT, "packet_no": 1,
                                   "from_seq": 1, "to_seq": 1}, "sig", "pkt-2026a")
        check("T11.1 wire 带 kid（多公钥共存的前提）", wire_kid.get("kid") == "pkt-2026a",
              f"kid={wire_kid.get('kid')!r}")
        check("T11.2 不传 kid 时保持兼容（None 走单公钥路径）",
              packet_to_wire({"tenant_code": TENANT, "packet_no": 1,
                              "from_seq": 1, "to_seq": 1}, "sig").get("kid") is None)

        # 让队头确定：先把遗留的待投包标成已 ACK，避免"测的是别的包"
        env.exec("UPDATE dp_usage_outbox SET status='ACKED' WHERE status <> 'ACKED'")
        # T10 把 mock 失败率调成 100% 了，这里要先复原（配置改了不 rebuild 就是假阳性）
        env.raw["providers"][0]["mock_fail_rate"] = 0.0
        env.rebuild()
        one_call(env, 99)
        pk_unsigned = env.store().build_usage_packet(TENANT, signer=None)
        row_u = outbox_row(env, pk_unsigned["packet_no"]) if pk_unsigned else {}
        check("T11.3 不传 signer 导出的包确实没有签名（可复现的隐患）",
              row_u.get("signature") is None, f"signature={row_u.get('signature')!r}")

        no_key = Syncer(env.store(), TENANT, cp.url, timeout=5.0)  # 无 signer
        out_nokey = no_key.sync_once()
        attempts_after = env.query(
            f"SELECT attempts FROM dp_usage_outbox WHERE packet_no={env.store().q}",
            (pk_unsigned["packet_no"],))[0][0] if pk_unsigned else None
        check("T11.4 无密钥时本地拒绝投递（不发出去白挨 401）",
              out_nokey.failed and "签名" in out_nokey.failed[0][1],
              f"{out_nokey.as_dict()}")
        check("T11.5 拒绝投递不累加 attempts（否则涨满后队头永久卡死）",
              attempts_after == 0, f"attempts={attempts_after}")

        with_key = Syncer(env.store(), TENANT, cp.url, timeout=5.0, signer=env.signer)
        out_signed = with_key.sync_once()
        check("T11.6 带 signer 时投递时补签成功（历史未签名包能救回来）",
              out_signed.applied == [pk_unsigned["packet_no"]], f"{out_signed.as_dict()}")
        row_fixed = outbox_row(env, pk_unsigned["packet_no"])
        expected_sig = env.signer.sign(row_fixed["payload"])
        check("T11.7 库里的签名被回填成实际发出的那一份（审计口径一致）",
              row_fixed.get("signature") == expected_sig,
              f"回填={str(row_fixed.get('signature'))[:16]}… 期望={expected_sig[:16]}…")
        check("T11.8 补签不改包体（摘要不变，控制面不会当成改包）",
              payload_sha256(row_fixed["payload"]) == payload_sha256(
                  pk_unsigned["payload"]))

    finally:
        try:
            if cp is not None and cp_alive:
                cp.stopped()
        except Exception:  # noqa: BLE001
            pass
        env.cleanup()

    print("\n" + "=" * 78)
    print(f"结果：PASS={PASS}  FAIL={FAIL}")
    if FAILED:
        print("失败项：" + ", ".join(FAILED))
    print("=" * 78)
    return 0 if FAIL == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
