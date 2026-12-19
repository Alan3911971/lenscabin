#!/usr/bin/env python3
"""sync 上线预检 —— **零副作用**地证明「链路通、钥匙被接受、包号对齐」。

为什么需要它
------------
把 sync.mode 从 export 改成 online，是不可逆方向的动作：一旦发出真包，
控制面的 (tenant, packet_no) 序列就前进了，重来只能靠人工清库。
而这条链路有四个独立环节都可能错，且错法各不相同（域名没放行 / nginx 没路由 /
租户没登记 / 私钥与已部署公钥不是一对 / 跨语言 canonical 不一致）。
在生产上"先发一个真包试试"来验证，是把排障成本推到最贵的位置。

三个探针，全部在**落库之前**被拒，所以不写任何数据：
  P1 垃圾签名探针   期望 401  → 证明路由、TLS、租户登记、摘要口径都对，且验签真在生效
  P2 真签名+超号探针 期望 409 SEQ_GAP → 证明**这把私钥被接受**（验签在断号检查之前）
  P3 号段对齐       从 P2 的报错里抠出 expected=N，与本地下一个包号比对

为什么 P2 用"超号"而不是"正确号"：正确号会真的落库（201），
而断号检查在验签之后 —— 所以"409 SEQ_GAP"恰恰是签名通过的最强证据，
且不产生任何写入，这是这个脚本的核心技巧。

用法（推荐在数据面同款网络的临时容器里跑，才验证得到容器的出网能力）
  cd _agent_platform_p0
  docker run --rm --network agent-platform-dp_ext \\
    -v "$PWD/verify:/w:ro" -v "$PWD/secrets/pkt-2026a.key.pem:/k.key.pem:ro" \\
    agentp/gateway:0.1.0 python /w/check_sync_online_preflight.py \\
      --base-url https://lenscabin.com/agentp/api --tenant lenscabin \\
      --key /k.key.pem --expect-next-no 1

  # 或在能直连公网的机器上跑（只证明"这台机器"通，不能代表容器内能出网）
  python verify/check_sync_online_preflight.py --base-url ... --key ... --tenant ...

退出码：0 全绿可切；1 有阻塞项；2 用法/本地配置错。
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(HERE), "gateway"))
# 容器内跑（python /w/xxx.py）时 sys.path[0] 是脚本目录 /w，cwd（/app/gateway）不进
# sys.path —— 不补就 ModuleNotFoundError: agentp（2026-10-28 真机踩过）
for _cand in (os.getcwd(), "/app/gateway"):
    if _cand and os.path.isdir(os.path.join(_cand, "agentp")):
        sys.path.insert(0, _cand)
        break

from agentp.packet import PacketSigner, build_payload, packet_to_wire  # noqa: E402
from agentp.ticket import b64u_encode, canonical_json  # noqa: E402

# 探针用的包号：刻意取极大值，保证落在"断号"分支而不是"幂等 ALREADY_APPLIED"分支
# （后者会回 200，看不出签名是否通过）。
PROBE_PACKET_NO = 999_999_999

OK = "\033[32mPASS\033[0m"
NO = "\033[31mFAIL\033[0m"
WARN = "\033[33mWARN\033[0m"


class Http:
    """直连 HTTP 客户端：**显式禁用环境代理**。

    踩过的坑：宿主/容器里若有 http_proxy 指向内网代理，urllib 默认会走它，
    表现为"域名明明可达却 502/超时"，而 curl --noproxy 又是好的 —— 极难定位。
    这里宁愿让需要代理的人显式 --use-env-proxy，也不要默认被劫持。
    """

    def __init__(self, timeout: float, use_env_proxy: bool = False):
        handlers = []
        if not use_env_proxy:
            handlers.append(urllib.request.ProxyHandler({}))
        self._opener = urllib.request.build_opener(*handlers)
        self.timeout = timeout

    def post_json(self, url: str, body: dict) -> tuple[int, dict, str]:
        raw = json.dumps(body, ensure_ascii=False).encode("utf-8")
        req = urllib.request.Request(
            url, data=raw, method="POST",
            headers={"Content-Type": "application/json; charset=utf-8"},
        )
        try:
            with self._opener.open(req, timeout=self.timeout) as resp:
                text = resp.read().decode("utf-8", "replace")
                return resp.status, _parse(text), text
        except urllib.error.HTTPError as e:
            text = e.read().decode("utf-8", "replace") if e.fp else ""
            return e.code, _parse(text), text
        except Exception as e:  # noqa: BLE001 —— 网络/DNS/TLS 全归到"不可达"
            raise ConnectionError(f"{type(e).__name__}: {e}") from e


def _parse(text: str) -> dict:
    try:
        v = json.loads(text or "{}")
        return v if isinstance(v, dict) else {}
    except json.JSONDecodeError:
        return {}


def _msg(body: dict) -> str:
    """取人能看懂的那句话。

    控制面（Java）把细节放在 message 里；参考收包器放在 reason / error 里；
    最差还有 code。三处都看，避免"报错存在但脚本看不到"。
    """
    for k in ("message", "error", "reason", "code"):
        v = body.get(k)
        if v:
            return str(v)
    return "(no detail)"


def kid_from_path(path: str) -> str:
    """与控制面一致：kid = 公钥文件名去扩展名；私钥文件名再剥一层 .key。"""
    stem = os.path.basename(path)
    for suffix in (".pem", ".key"):
        if stem.endswith(suffix):
            stem = stem[: -len(suffix)]
    return stem


def spki_fingerprint_of_private(pem: bytes) -> str:
    import hashlib

    from cryptography.hazmat.primitives import serialization

    key = serialization.load_pem_private_key(pem, password=None)
    der = key.public_key().public_bytes(
        encoding=serialization.Encoding.DER,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    return hashlib.sha256(der).hexdigest()


def make_payload(tenant: str, packet_no: int) -> dict:
    """形状与真实包同构（含嵌套 list-of-map 与中文）。

    刻意带中文与嵌套结构：跨语言 canonical 的差异几乎都藏在这两处
    （非 ASCII 转义策略、键序、浮点）。探针若只发纯 ASCII 扁平结构，
    等于没测到真正会炸的地方。
    """
    rows = [(1, "run-1", "TRYON", "gateway", "ark", "眼镜-试戴助手",
             100, 100, "SETTLED", "2026-10-28T00:00:00", "2026-10-28T00:00:01")]
    return build_payload(tenant, packet_no, 1, 1, rows, "2026-10-28T00:00:00")


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="sync 上线预检（零副作用）")
    ap.add_argument("--base-url", required=True,
                    help="控制面 API 根，如 https://lenscabin.com/agentp/api")
    ap.add_argument("--tenant", required=True)
    ap.add_argument("--key", required=True, help="包签名私钥 PEM，如 secrets/pkt-2026a.key.pem")
    ap.add_argument("--expect-next-no", type=int, default=1,
                    help="本地下一个包号（出箱游标+1），用于与远端 expected 对齐")
    ap.add_argument("--timeout", type=float, default=15.0)
    ap.add_argument("--use-env-proxy", action="store_true", help="显式允许 http_proxy（默认禁用）")
    args = ap.parse_args(argv)

    base = args.base_url.rstrip("/")
    url = f"{base}/v1/usage/packets"
    kid = kid_from_path(args.key)
    results: list[tuple[str, bool]] = []

    def rec(name: str, ok: bool, detail: str = "") -> bool:
        results.append((name, ok))
        print(f"{OK if ok else NO}  {name}" + (f"\n        {detail}" if detail else ""))
        return ok

    print(f"目标   {url}")
    print(f"租户   {args.tenant}")
    print(f"密钥   {args.key}   (kid={kid})")

    # ---------------- P0 本地自检 ----------------
    if not os.path.exists(args.key):
        print(f"{NO}  私钥不存在：{args.key}")
        return 2
    pem = open(args.key, "rb").read()
    try:
        signer = PacketSigner.from_pem(pem, kid)
        fp = spki_fingerprint_of_private(pem)
    except Exception as e:  # noqa: BLE001
        print(f"{NO}  私钥无法加载（必须是 Ed25519 PKCS8 PEM）：{e}")
        return 2
    print(f"{OK}  P0 私钥可加载，kid={kid}")
    print(f"       公钥指纹 SPKI sha256 = {fp}")
    print("       ↑ 与控制面对照：openssl pkey -pubin -in "
          f"/opt/lenscabin/agentp/pubkeys/{kid}.pem -outform DER | sha256sum")

    p1 = make_payload(args.tenant, PROBE_PACKET_NO)
    p2 = make_payload(args.tenant, PROBE_PACKET_NO)
    same = canonical_json(p1) == canonical_json(p2)
    rec("P0b canonical 可重复（同输入同字节）", same)

    if not base.startswith("https://") and not base.startswith("http://127.0.0.1"):
        rec("P0c control_url 必须是 https（仅回环允许明文）", False,
            "用量包虽已签名，走明文仍泄露租户/用量元数据")

    http = Http(args.timeout, args.use_env_proxy)

    # ---------------- P1 垃圾签名探针 ----------------
    print("\n--- P1 垃圾签名探针（期望 401；不写库）---")
    garbage = b64u_encode(os.urandom(64))  # 结构合法、密码学无效
    try:
        code, body, text = http.post_json(url, packet_to_wire(p1, garbage, kid))
    except ConnectionError as e:
        rec("P1 控制面可达", False, f"连不上：{e}\n        "
            "查：① 客户/本机出网白名单是否含该域名 ② DNS ③ nginx location /agentp/ 是否已配")
        return 1

    msg = _msg(body)  # message/error/reason/code 四处都看（控制面用 reason 字段）
    blob = f"{body.get('code', '')} {msg}"  # 机器码在 code、人话在 reason，拼一起判
    if code == 401:
        if "UNKNOWN_KID" in blob:
            rec("P1 公钥已部署（kid 可识别）", False,
                f"控制面不认识 kid={kid}：把公钥放到 "
                f"/opt/lenscabin/agentp/pubkeys/{kid}.pem 并重启 admin（验签器在构造期加载目录）")
        elif "KID_REQUIRED" in blob:
            rec("P1 kid 透传正确", False,
                "控制面已有多把公钥但包里没带 kid —— 数据面代码过旧（需更新到带 kid 的版本）")
        elif "NO_TRUSTED_KEYS" in blob:
            rec("P1 公钥目录可用", False,
                "控制面可信公钥为 0：检查 agentp.pubkeys.dir 与目录内容（fail closed 生效中）")
        else:
            rec("P1 路由/TLS/租户/摘要口径全通，且验签在生效", True,
                f"401 {msg or '(无 message)'} —— 垃圾签名被拒，符合预期")
    elif code == 409 and "PACKET_SHA_MISMATCH" in blob:
        rec("P1 跨语言 canonical 一致", False,
            "两边 sha256(canonical) 不一致：Java PacketCanonicalJson 与 Python canonical_json "
            "出现分歧。这是最贵的错（真包会被当改包拒收），先用 "
            "verify/check_canonical_crosslang.py 定位")
    elif code == 404:
        rec("P1 租户已在控制面登记", False,
            f"TENANT_UNKNOWN：先在控制面 ap_tenant 插入 code='{args.tenant}'")
    elif code == 400:
        rec("P1 报体形状与控制面一致", False, f"400 {msg or text[:200]}")
    elif code == 429:
        rec("P1 未被 nginx 限流", False, "429：limit_req 触发，稍后重试即可（不影响结论）")
    elif code in (200, 201):
        rec("P1 控制面拒绝无效签名", False,
            f"!! {code} —— 控制面接受了垃圾签名，这是安全漏洞，立即停，不要切 mode")
    else:
        rec("P1 控制面语义符合预期", False, f"HTTP {code}: {text[:300]}")

    if not results[-1][1]:
        return _summary(results)

    # ---------------- P2 真签名 + 超号探针 ----------------
    print("\n--- P2 真签名 + 超号探针（期望 409 SEQ_GAP；不写库）---")
    sig = signer.sign(p1)
    try:
        code, body, text = http.post_json(url, packet_to_wire(p2, sig, kid))
    except ConnectionError as e:
        rec("P2 控制面可达", False, f"连不上：{e}")
        return _summary(results)

    msg = _msg(body)  # message/error/reason/code 四处都看（控制面用 reason 字段）
    blob = f"{body.get('code', '')} {msg}"
    if code == 409 and "SEQ_GAP" in blob:
        rec("P2 私钥被控制面接受（签名通过验签）", True,
            f"409 SEQ_GAP：{msg} —— 断号检查在验签之后，所以这条报错本身就是"
            "「签名已通过」的证据")
        # 从 "断号：expected=N, got=M" 里抠 expected
        expected = None
        # 别用 split+startswith：reason 前面常黏着中文冒号（"断号：expected=1"），
        # startswith 会失配 —— 直接正则抠数字（2026-10-28 真机踩过）
        m = re.search(r"expected=(\d+)", msg)
        if m:
            expected = int(m.group(1))
        if expected is None:
            rec("P3 远端号段可解析", False, f"报错里没找到 expected=N：{msg!r}")
        else:
            rec("P3 本地下一包号与远端期望一致", expected == args.expect_next_no,
                f"远端 expected={expected}，本地 --expect-next-no={args.expect_next_no}"
                + ("" if expected == args.expect_next_no else
                   "  ★ 不一致：先跑 `python -m agentp outbox` 看积压与游标；"
                   "若远端已收过包而本地游标回退，说明本地库被恢复过，"
                   "此时上行会一直 SEQ_GAP，需人工对齐（不要清远端表）"))
    elif code == 401:
        rec("P2 私钥与已部署公钥配对", False,
            f"401 {msg} —— 私钥签的包被拒。若 P1 已通过（公钥存在），说明这对不是同一对："
            f"比对指纹 {fp} 与控制面 {kid}.pem")
    elif code in (200, 201):
        rec("P2 断号检查生效", False,
            f"!! {code} —— 超号包被接受，说明断号检查失效或该号已被写入，"
            "这是账本完整性问题，立即停，不要切 mode")
    else:
        rec("P2 控制面语义符合预期", False, f"HTTP {code}: {text[:300]}")

    return _summary(results)


def _summary(results: list[tuple[str, bool]]) -> int:
    bad = [n for n, ok in results if not ok]
    print("\n" + "=" * 60)
    if bad:
        print(f"{NO}  预检未通过，阻塞项 {len(bad)}：")
        for n in bad:
            print(f"     - {n}")
        print("   结论：**不要切 sync.mode=online**（会白烧 attempts，涨满后队头卡死）。")
        return 1
    print(f"{OK}  预检全绿：链路可达、验签生效、私钥被接受、包号对齐。")
    print("   可以切 mode=online，但务必先备份 outbox 游标，且首轮只投 1 个包观察。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
