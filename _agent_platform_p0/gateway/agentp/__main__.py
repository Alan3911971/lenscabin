"""CLI 入口：serve / healthcheck / load-ticket / sweep / status。

healthcheck 是给容器 healthcheck 用的，语义要稳：
  - 配置错、DB 不可达、配额桶缺失 -> exit 1（compose 不把流量切过来）
  - 票过期/缺失 -> exit 0 + 警告（否则容器会进重启循环，而只读降级本身是设计行为）
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time

from .config import load_config
from .errors import ApiError
from .gate import GateService, TicketManager
from .store import Store, iso
from .ticket import ClockGuard, PublicKeyRing

DEFAULT_SCHEMA = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                              "..", "init", "001_schema.sql")


def _schema_path() -> str:
    p = os.environ.get("AP_SCHEMA") or DEFAULT_SCHEMA
    return os.path.normpath(p)


def _resolve_dsn(explicit: str | None = None) -> str:
    """DSN 装配顺序：显式参数 > AP_DSN > AP_PG_PASSWORD_FILE 拼装 > sqlite 兜底。

    用 AP_PG_PASSWORD_FILE 而不是把口令塞进环境变量：环境变量会出现在
    `docker inspect` 与容器的 /proc/1/environ 里，属于明文泄露。
    """
    if explicit:
        return explicit
    dsn = os.environ.get("AP_DSN")
    if dsn:
        return dsn
    pw_file = os.environ.get("AP_PG_PASSWORD_FILE")
    if pw_file and os.path.exists(pw_file):
        with open(pw_file, "r", encoding="utf-8") as f:
            pw = f.read().strip()
        from urllib.parse import quote

        host = os.environ.get("AP_PG_HOST", "pg")
        port = os.environ.get("AP_PG_PORT", "5432")
        user = os.environ.get("AP_PG_USER", "agentp")
        db = os.environ.get("AP_PG_DB", "agentp")
        return f"postgresql://{user}:{quote(pw)}@{host}:{port}/{db}"
    return "sqlite:////var/lib/agentp/agentp.db"


def bootstrap(cfg_path: str | None = None, dsn: str | None = None,
              require_ticket: bool = True):
    config = load_config(cfg_path)
    dsn = _resolve_dsn(dsn)
    store = Store(dsn)
    store.ensure_schema(_schema_path())

    # ---- 配置版本单调校验（== 且内容不同也必须拒）----
    cur = store.config_version("platform")
    fp = json.dumps({"fingerprint": config.fingerprint}, separators=(",", ":"))
    if cur:
        cur_ver, cur_val = cur
        if config.version < cur_ver:
            raise SystemExit(
                f"配置 version={config.version} 小于库中 {cur_ver}，拒收。"
                "回滚配置必须同时提升 version，否则旧配置会静默覆盖新策略。"
            )
        if config.version == cur_ver and config.fingerprint not in cur_val:
            raise SystemExit(
                f"配置 version={config.version} 与库中同版本但内容不同，拒收。"
                "同一版本两份内容 = 典型的事故形态（供应商被另一份配置反超）。"
            )
    store.put_config("platform", fp, config.version, "BUNDLE")

    keyring = PublicKeyRing(os.environ.get("AP_PUBKEY_DIR", "/etc/agentp/pubkeys"))
    clock = ClockGuard(config.quota.clock_skew_tolerance_s)
    tickets = TicketManager(config, store, keyring, clock)
    res = tickets.load_from_dir(os.environ.get("AP_TICKET_DIR", "/etc/agentp/tickets"))
    if require_ticket:
        snap = store.bucket(config.tenant)
        if snap is None and not res.get("applied"):
            print("[gw] 警告：未加载有效配额票且无本地桶，所有调用将被拒绝"
                  f"（公钥 kid={keyring.kids}，错误={res.get('errors')}）", file=sys.stderr)
    gate = GateService(config, store, tickets, clock)
    return config, store, gate, res


# ---------------------------------------------------------------- commands

def cmd_serve(args) -> int:
    from .server import make_server

    config, store, gate, res = bootstrap(args.config, args.dsn)
    print(f"[gw] tenant={config.tenant} config_version={config.version} "
          f"fp={config.fingerprint[:12]} ticket={res.get('applied')}", flush=True)
    if res.get("errors"):
        for e in res["errors"]:
            print(f"[gw] 拒收票: {e}", file=sys.stderr, flush=True)
    srv = make_server(gate, config.gateway.listen)
    host, port = srv.server_address[:2]
    print(f"[gw] listening on {host}:{port}", flush=True)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        srv.server_close()
    return 0


def cmd_healthcheck(args) -> int:
    try:
        config, store, gate, res = bootstrap(args.config, args.dsn, require_ticket=False)
    except SystemExit as e:
        print(f"[healthcheck] FAIL 启动校验不通过: {e}", file=sys.stderr)
        return 1
    except Exception as e:  # noqa: BLE001
        print(f"[healthcheck] FAIL {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    snap = store.bucket(config.tenant)
    if snap is None:
        print("[healthcheck] FAIL 配额桶不存在（未加载过任何有效票）", file=sys.stderr)
        return 1
    st = gate.status()
    tk = st["ticket"]
    if tk is None:
        print("[healthcheck] WARN 无有效票，服务处于只读", file=sys.stderr)
    elif tk["degraded"] != "ok":
        print(f"[healthcheck] WARN 票状态={tk['degraded']} "
              f"period_end={tk['period_end']} grace_until={tk['grace_until']}", file=sys.stderr)
    print(json.dumps({"ok": True, "balance": snap["balance"], "degraded":
                      None if tk is None else tk["degraded"]}, ensure_ascii=False))
    return 0


def cmd_load_ticket(args) -> int:
    config, store, gate, res = bootstrap(args.config, args.dsn)
    print(json.dumps(res, ensure_ascii=False, indent=2))
    return 0 if res.get("applied") else 2


def cmd_sweep(args) -> int:
    config, store, gate, res = bootstrap(args.config, args.dsn, require_ticket=False)
    out = store.sweep_reserved(config.tenant, config.gateway.reserved_sweep_after_s)
    print(json.dumps(out, ensure_ascii=False))
    return 0


def cmd_status(args) -> int:
    config, store, gate, res = bootstrap(args.config, args.dsn, require_ticket=False)
    print(json.dumps(gate.status(), ensure_ascii=False, indent=2))
    return 0


def _load_signer(config, label: str = "export"):
    """加载数据面签名密钥。

    没配就不签名并 WARN —— **但不允许从环境变量兜底**：
    platform.yaml 是单一真源（铁律 1），一旦开了 env 口子，
    生产排查时就永远弄不清"到底哪把密钥在签"。
    """
    from .packet import PacketSigner

    pem_path = config.sync.signing_key
    if not pem_path:
        print(f"[{label}] WARN sync.signing_key 未配置，本包不签名；"
              "控制面若强制验签会拒收。", file=sys.stderr)
        return None
    # ★ kid 从文件名推导，不用 tenant：
    #   控制面按 kid 选公钥（kid = 公钥文件名去扩展名）。若把 tenant 当 kid，
    #   线上永远对不上 → 全程靠"单公钥兼容"勉强能过，一旦加第二把钥匙就全挂。
    #   `pkt-2026a.key.pem` → `pkt-2026a`。
    stem = os.path.basename(pem_path)
    for suffix in (".pem", ".key"):
        if stem.endswith(suffix):
            stem = stem[: -len(suffix)]
    with open(pem_path, "rb") as f:
        return PacketSigner.from_pem(f.read(), stem)


def cmd_export(args) -> int:
    """把未导出的终态账本行打成用量包，落出箱表。没新行就是 no-op（退出码 0）。"""
    config, store, gate, res = bootstrap(args.config, args.dsn, require_ticket=False)
    store.ensure_outbox_columns()
    signer = _load_signer(config)
    made = []
    # ★ 循环导出：一次打到 BATCH_LIMIT 行就停，剩下的留在下一包，
    #   绝不因为"攒够一个大包"无限增长内存
    for _ in range(args.max_packets):
        out = store.build_usage_packet(config.tenant, max_rows=args.max_rows, signer=signer)
        if out is None:
            break
        made.append({"packet_no": out["packet_no"], "from_seq": out["from_seq"],
                     "to_seq": out["to_seq"], "rows": out["rows"],
                     "model_tokens": out["payload"]["totals"]["model_tokens"],
                     "call_count": out["payload"]["totals"]["call_count"],
                     "signed": out["signature"] is not None})
    print(json.dumps({"exported": len(made), "packets": made}, ensure_ascii=False, indent=2))
    store.close()
    return 0


def cmd_sync(args) -> int:
    """把出箱表里没 ACK 的包按序补投到控制面。"""
    config, store, gate, res = bootstrap(args.config, args.dsn, require_ticket=False)
    store.ensure_outbox_columns()
    url = config.sync.control_url
    if not url:
        print("[sync] FAIL platform.yaml 的 sync.control_url 未配置，拒绝上行"
              "（不允许用环境变量或命令行悄悄覆盖，见单一真源铁律）", file=sys.stderr)
        return 2
    if config.sync.mode != "online":
        print(f"[sync] 跳过：sync.mode={config.sync.mode}，本机只导出不出网。"
              f"包已留在出箱表，客户侧确认允许出网后把 mode 改成 online。")
        return 0

    # ★ 明文只允许打本机（联调用）。用量包虽已签名（改不了内容），
    #   但走明文等于把"哪个租户、发了多少量、什么节奏"摊给链路上任何人。
    from urllib.parse import urlparse

    host = (urlparse(url).hostname or "").lower()
    if urlparse(url).scheme != "https" and host not in ("127.0.0.1", "localhost", "::1"):
        print(f"[sync] FAIL control_url={url} 不是 https（仅回环允许明文）。"
              f"签了名的包走明文仍会泄露租户/用量元数据。", file=sys.stderr)
        return 2

    # ★ 强制要求签名密钥：控制面一律验签，未签名包必然 401；
    #   而 401 会累加 attempts，涨满上限后队头卡死（升序投递，后面全停）。
    #   所以宁可在这里拒绝启动，也不要把一批注定 401 的包发出去。
    signer = _load_signer(config, label="sync")
    if signer is None:
        print("[sync] FAIL sync.mode=online 但 sync.signing_key 未配置：拒绝启动。"
              "控制面强制验签，无签名包一律 401 并累加 attempts。", file=sys.stderr)
        return 2

    from .syncer import Syncer

    timeout = args.timeout if args.timeout is not None else config.sync.request_timeout_s
    sy = Syncer(store, config.tenant, url, timeout=timeout, signer=signer)
    if args.forever:
        def _on(rounds, out):
            print(f"[sync] round={rounds} {json.dumps(out.as_dict(), ensure_ascii=False)}",
                  flush=True)
        sy.run_forever(interval=args.interval, max_rounds=args.rounds, on_round=_on)
        store.close()
        return 0
    out = sy.sync_once(limit=args.limit)
    print(json.dumps(out.as_dict(), ensure_ascii=False, indent=2))
    store.close()
    return 0 if out.ok else 1


def cmd_outbox(args) -> int:
    """看上行积压。断网排障第一件事就是看这个：PENDING 堆了多少、卡在第几号。"""
    config, store, gate, res = bootstrap(args.config, args.dsn, require_ticket=False)
    store.ensure_outbox_columns()
    print(json.dumps(store.outbox_stats(config.tenant), ensure_ascii=False, indent=2))
    store.close()
    return 0


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(prog="agentp")
    ap.add_argument("--config", default=None, help="platform.yaml 路径")
    ap.add_argument("--dsn", default=None, help="postgres://... 或 sqlite:///path")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("serve")
    sub.add_parser("healthcheck")
    sub.add_parser("load-ticket")
    sub.add_parser("sweep")
    ps = sub.add_parser("status", help="票/桶/供应商状态")
    ps.add_argument("--json", action="store_true", help="（保留）默认已是 JSON")

    pe = sub.add_parser("export", help="把未导出的终态账本行打成用量包")
    pe.add_argument("--max-rows", type=int, default=500, help="单包最多聚合多少账本行")
    pe.add_argument("--max-packets", type=int, default=1, help="本次最多生成几个包")

    psy = sub.add_parser("sync", help="按序把出箱的包上投到控制面")
    psy.add_argument("--limit", type=int, default=50)
    psy.add_argument("--timeout", type=float, default=None, help="覆盖 sync.request_timeout_s（仅排障）")
    psy.add_argument("--forever", action="store_true", help="常驻轮询（容器里用这个）")
    psy.add_argument("--interval", type=float, default=60.0)
    psy.add_argument("--rounds", type=int, default=None, help="常驻模式下跑几轮就退出（测试用）")

    po = sub.add_parser("outbox", help="查看上行积压")

    args = ap.parse_args(argv)
    fn = {
        "serve": cmd_serve,
        "healthcheck": cmd_healthcheck,
        "load-ticket": cmd_load_ticket,
        "sweep": cmd_sweep,
        "status": cmd_status,
        "export": cmd_export,
        "sync": cmd_sync,
        "outbox": cmd_outbox,
    }[args.cmd]
    return fn(args)


if __name__ == "__main__":
    raise SystemExit(main())
