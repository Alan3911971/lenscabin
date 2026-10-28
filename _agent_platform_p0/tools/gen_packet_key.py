#!/usr/bin/env python3
"""生成「包签名」专用密钥对（数据面签、控制面验）。

为什么必须单独一把，不能复用 k2026a：
  生产上 k2026a 这一对同时被用作「票」的签名密钥（控制面签票、数据面用
  config/pubkeys/k2026a.pem 验票）。要开用量上行，数据面就必须持有私钥；
  一旦它持有 k2026a.key.pem，它就**能自签配额票** —— 等于自己给自己印额度。
  对自用是越界，对客户部署是致命的。所以包方向必须是独立密钥对。

方向速查（两把钥匙，别混）
  票  ticket：控制面私钥签  → 数据面用 config/pubkeys/<kid>.pem 验
  包  packet：数据面私钥签  → 控制面用 /opt/lenscabin/agentp/pubkeys/<kid>.pem 验

用法
  python tools/gen_packet_key.py                    # 生成 pkt-2026a
  python tools/gen_packet_key.py --kid pkt-2027a     # 轮换用新 kid
  python tools/gen_packet_key.py --force             # 覆盖（会打印旧指纹，慎用）

产物
  secrets/<kid>.key.pem   私钥，只留在数据面，绝不进 git（.gitignore 已忽略）
  keys-packet/<kid>.pem   公钥，交到控制面 /opt/lenscabin/agentp/pubkeys/
                          ★ 文件名就是 kid，两边必须一致
"""
from __future__ import annotations

import argparse
import hashlib
import os
import stat
import sys

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey


def spki_fingerprint(pub_pem: bytes) -> str:
    """公钥 DER(SPKI) 的 sha256 —— 与控制面部署后 `openssl pkey -pubin -outform DER | sha256sum` 一致。"""
    key = serialization.load_pem_public_key(pub_pem)
    der = key.public_bytes(
        encoding=serialization.Encoding.DER,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    return hashlib.sha256(der).hexdigest()


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="生成包签名密钥对（Ed25519）")
    ap.add_argument("--kid", default="pkt-2026a", help="密钥标识 = 公钥文件名（默认 pkt-2026a）")
    ap.add_argument("--priv-dir", default="secrets", help="私钥目录（默认 ./secrets）")
    ap.add_argument("--pub-dir", default="keys-packet", help="公钥目录（默认 ./keys-packet）")
    ap.add_argument("--force", action="store_true", help="覆盖已存在的密钥（轮换/重置时才用）")
    args = ap.parse_args(argv)

    if not args.kid or "/" in args.kid or args.kid.startswith("."):
        print(f"[FAIL] 非法 kid: {args.kid!r}", file=sys.stderr)
        return 2

    priv_path = os.path.join(args.priv_dir, f"{args.kid}.key.pem")
    pub_path = os.path.join(args.pub_dir, f"{args.kid}.pem")

    if os.path.exists(priv_path) and not args.force:
        print(f"[FAIL] 私钥已存在：{priv_path}\n"
              f"       覆盖会作废控制面已部署的公钥（已发出去的包将无法再验签）。\n"
              f"       确认要重新生成请加 --force；只是补公钥请直接拷 keys-packet/。",
              file=sys.stderr)
        return 2

    key = Ed25519PrivateKey.generate()
    priv_pem = key.private_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PrivateFormat.PKCS8,
        encryption_algorithm=serialization.NoEncryption(),
    )
    pub_pem = key.public_key().public_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )

    os.makedirs(args.priv_dir, exist_ok=True)
    os.makedirs(args.pub_dir, exist_ok=True)
    with open(priv_path, "wb") as f:
        f.write(priv_pem)
    with open(pub_path, "wb") as f:
        f.write(pub_pem)

    # 私钥收紧到 600；宿主部署脚本会再改成 640 root:10001（容器 UID 10001 要读）
    try:
        os.chmod(priv_path, stat.S_IRUSR | stat.S_IWUSR)
    except OSError:
        pass  # Windows / 网络盘上可能不支持，交给部署脚本

    fp = spki_fingerprint(pub_pem)
    print(f"kid            = {args.kid}")
    print(f"私钥           = {priv_path}   （只留在数据面，勿进 git）")
    print(f"公钥           = {pub_path}    （交控制面 pubkeys 目录，文件名须为 {args.kid}.pem）")
    print(f"公钥指纹 SPKI  = {fp}")
    print()
    print("下一步：")
    print(f"  1) config 里写 sync.signing_key: /run/secrets/{args.kid}.key.pem")
    print(f"  2) 公钥放到控制面 /opt/lenscabin/agentp/pubkeys/{args.kid}.pem")
    print(f"     校验：openssl pkey -pubin -in /opt/lenscabin/agentp/pubkeys/{args.kid}.pem "
          f"-outform DER | sha256sum   应等于上面的指纹")
    print("  3) 先跑 verify/check_sync_online_preflight.py（零副作用）再切 mode=online")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
