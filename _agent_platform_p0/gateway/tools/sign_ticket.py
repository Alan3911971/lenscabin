#!/usr/bin/env python3
"""控制面签发工具：生成 Ed25519 密钥对、签发配额票。

私钥只存在于控制面，**绝不进交付包、绝不进 git**。交付包只带 <kid>.pem 公钥。

用法：
  # 1. 生成密钥（一次，kid 之后不能改，改了等于换公钥）
  python tools/sign_ticket.py genkey --kid k2026a --out /secure/agentp-keys

  # 2. 签发票
  python tools/sign_ticket.py sign \
      --key /secure/agentp-keys/k2026a.key.pem --kid k2026a \
      --tenant acme --ticket-no T-202611-0001 --rev 7 \
      --ceiling 20000000 \
      --period-start 2026-11-01T00:00:00Z --period-end 2026-12-01T00:00:00Z \
      --grace-until 2026-12-08T00:00:00Z \
      --caps model,tool_read,tool_write \
      --out config/tickets/T-202611-0001.ticket

  # 3. 把 <kid>.pem 公钥放进客户交付包的 config/pubkeys/
"""

from __future__ import annotations

import argparse
import json
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from cryptography.hazmat.primitives import serialization  # noqa: E402
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey  # noqa: E402

from agentp.ticket import CAPS_KEYS, canonical_json, issue_ticket, parse_ticket  # noqa: E402


def cmd_genkey(args) -> int:
    os.makedirs(args.out, exist_ok=True)
    key = Ed25519PrivateKey.generate()
    sec_path = os.path.join(args.out, f"{args.kid}.key.pem")
    pub_path = os.path.join(args.out, f"{args.kid}.pem")
    if os.path.exists(sec_path) and not args.force:
        print(f"私钥已存在: {sec_path}（换 kid 或加 --force）", file=sys.stderr)
        return 1
    with open(sec_path, "wb") as f:
        f.write(key.private_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PrivateFormat.PKCS8,
            encryption_algorithm=serialization.NoEncryption(),
        ))
    os.chmod(sec_path, 0o600)
    with open(pub_path, "wb") as f:
        f.write(key.public_key().public_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PublicFormat.SubjectPublicKeyInfo,
        ))
    print(json.dumps({"kid": args.kid, "private": sec_path, "public": pub_path},
                     ensure_ascii=False, indent=2))
    print("提醒：交付包里只放公钥；私钥权限必须 600 且不进 git。", file=sys.stderr)
    return 0


def cmd_sign(args) -> int:
    with open(args.key, "rb") as f:
        key = serialization.load_pem_private_key(f.read(), password=None)
    if not isinstance(key, Ed25519PrivateKey):
        print("私钥不是 Ed25519", file=sys.stderr)
        return 1

    caps = {k: False for k in CAPS_KEYS}
    for c in (args.caps or "").split(","):
        c = c.strip()
        if not c:
            continue
        if c not in caps:
            print(f"未知 caps: {c}（可选 {','.join(CAPS_KEYS)}）", file=sys.stderr)
            return 1
        caps[c] = True

    payload = {
        "v": 1,
        "tenant": args.tenant,
        "ticket_no": args.ticket_no,
        "rev": int(args.rev),
        "period_start": args.period_start,
        "period_end": args.period_end,
        "grace_until": args.grace_until,
        "ceiling_token": int(args.ceiling),
        "caps": caps,
        "iat": args.iat,
        "exp": args.exp or args.grace_until,
    }
    canonical_json(payload)  # 提前触发浮点/类型校验，别等到数据面才发现
    text = issue_ticket(key, args.kid, payload)

    # 自检：签完立刻按数据面同样的路径验一遍
    kid, back, sig = parse_ticket(text, args.kid)
    key.public_key().verify(sig, __import__("hashlib").sha256(canonical_json(back)).digest())
    assert back["rev"] == int(args.rev)

    if args.out:
        os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
        with open(args.out, "w", encoding="utf-8", newline="\n") as f:
            f.write(text + "\n")
        print(f"已写入 {args.out}（{len(text)} 字节，已自验签）")
    else:
        print(text)
    return 0


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(prog="sign_ticket")
    sub = ap.add_subparsers(dest="cmd", required=True)

    g = sub.add_parser("genkey")
    g.add_argument("--kid", required=True)
    g.add_argument("--out", required=True)
    g.add_argument("--force", action="store_true")

    s = sub.add_parser("sign")
    s.add_argument("--key", required=True)
    s.add_argument("--kid", required=True)
    s.add_argument("--tenant", required=True)
    s.add_argument("--ticket-no", required=True)
    s.add_argument("--rev", required=True, type=int)
    s.add_argument("--ceiling", required=True, type=int)
    s.add_argument("--period-start", required=True)
    s.add_argument("--period-end", required=True)
    s.add_argument("--grace-until", required=True)
    s.add_argument("--caps", default="model")
    s.add_argument("--iat", default=None)
    s.add_argument("--exp", default=None)
    s.add_argument("--out", default=None)

    args = ap.parse_args(argv)
    if args.cmd == "genkey":
        return cmd_genkey(args)
    return cmd_sign(args)


def _iso_now() -> str:
    from datetime import datetime, timezone

    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


if __name__ == "__main__":
    # iat 默认取当前时间；放在这里避免污染上面的 import
    if "--iat" not in sys.argv and len(sys.argv) > 1 and sys.argv[1] == "sign":
        sys.argv += ["--iat", _iso_now()]
    raise SystemExit(main())
