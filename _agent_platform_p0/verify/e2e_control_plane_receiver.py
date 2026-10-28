r"""控制面收包端（mod-admin /agentp/api/v1/usage/packets）真身验证。

被测对象是 **Java 控制面**，不再是 cp_reference_receiver.py（那是纯验证替身）。
本脚本用数据面同源密钥（PacketSigner）构造真实签名的用量包打 HTTP 接口，
断言规范 01 §5.3 的全部语义与拒绝路径。

前置（一次性，运维执行）：
  1) db/agent_platform_control_plane.sql 三张表已建；
  2) INSERT INTO ap_tenant (code, note) VALUES ('<tenant>', 'e2e');
  3) 数据面公钥已放到 agentp.pubkeys.dir（默认 ./agentp/pubkeys），
     与 --kid 对应，例如 k2026a.pem；mod-admin 已部署并加载。

用法：
  python e2e_control_plane_receiver.py --base-url http://127.0.0.1:8089 \
      --tenant lenscabin --kid k2026a --key ../../keys-control/k2026a.key.pem \
      [--start-no 1]

  生产走 nginx 时：--base-url https://lenscabin.com/agentp/api

对账（T12，可选）：--mysql-cmd "<能执行 SQL 的命令模板，{} 处替换 SQL>"
  例：--mysql-cmd "ssh -i <key> -p 5366 root@121.229.160.2 \"mysql -ulenscabin_com -p\\\"\$PW\\\" lenscabin_com -e \\\"{}\\\"\""
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import json
import subprocess
import sys
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "gateway"))

from agentp.packet import PacketSigner, payload_sha256  # noqa: E402


def make_payload(tenant: str, no: int, *, exported_at: str = "2026-10-28T12:00:00") -> dict:
    return {
        "v": 1,
        "tenant_code": tenant,
        "packet_no": no,
        "from_seq": no * 10,
        "to_seq": no * 10 + 9,
        "row_count": 1,
        "exported_at": exported_at,
        "totals": {"call_count": 1, "failed_count": 0, "model_tokens": 100 * no,
                   "refunded_tokens": 0, "rejected_count": 0},
        "by_model": [{"provider": "ark", "model": "doubao-test", "agent_type": "TRYON",
                      "call_count": 1, "model_tokens": 100 * no,
                      "failed_count": 0, "refunded_tokens": 0}],
    }


def post(base: str, wire: dict, tenant_header: str | None = None) -> tuple[int, dict]:
    body = json.dumps(wire, ensure_ascii=False).encode("utf-8")
    headers = {"Content-Type": "application/json"}
    if tenant_header:
        headers["X-Tenant"] = tenant_header
    req = urllib.request.Request(f"{base.rstrip('/')}/v1/usage/packets",
                                 data=body, headers=headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8") if e.fp else "{}"
        try:
            return e.code, json.loads(raw or "{}")
        except json.JSONDecodeError:
            return e.code, {}


def signed_wire(signer: PacketSigner, payload: dict, kid: str | None) -> dict:
    return {
        "tenant_code": payload["tenant_code"],
        "packet_no": payload["packet_no"],
        "from_seq": payload["from_seq"],
        "to_seq": payload["to_seq"],
        "payload": payload,
        "payload_sha256": payload_sha256(payload),
        "signature": signer.sign(payload),
        "kid": kid,
    }


class Checker:
    def __init__(self):
        self.passed = 0
        self.failed = 0

    def check(self, name: str, ok: bool, detail: str = "") -> None:
        mark = "PASS" if ok else "FAIL"
        print(f"[{mark}] {name}" + (f"  {detail}" if detail and not ok else ""))
        self.passed += ok
        self.failed += not ok


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--base-url", required=True)
    ap.add_argument("--tenant", required=True)
    ap.add_argument("--kid", required=True)
    ap.add_argument("--key", required=True, help="数据面 Ed25519 私钥 PEM")
    ap.add_argument("--start-no", type=int, default=1,
                    help="起始包号；脚本按 start..start+4 连发 5 个新包，须与控制面当前 MAX(packet_no) 衔接")
    ap.add_argument("--mysql-cmd", default=None,
                    help="对账用 SQL 执行命令模板，{} 处替换 SQL（可选）")
    args = ap.parse_args()

    signer = PacketSigner.from_pem(Path(args.key).read_bytes(), args.kid)
    c = Checker()
    s = args.start_no

    # ---- T1 首包 → 201 APPLIED ------------------------------------------
    p1 = make_payload(args.tenant, s)
    code, body = post(args.base_url, signed_wire(signer, p1, args.kid))
    c.check("T1 首包 201 APPLIED", code == 201 and body.get("status") == "APPLIED",
            f"{code} {body}")

    # ---- T2 幂等重放 → 200 ALREADY_APPLIED -------------------------------
    code, body = post(args.base_url, signed_wire(signer, p1, args.kid))
    c.check("T2 重放 200 ALREADY_APPLIED",
            code == 200 and body.get("status") == "ALREADY_APPLIED", f"{code} {body}")

    # ---- T3 同号不同内容 → 409 PACKET_SHA_MISMATCH ------------------------
    p1b = make_payload(args.tenant, s)
    p1b["totals"]["model_tokens"] += 1  # 内容变了，sha/签名沿用旧包（真实攻击形态）
    wire = signed_wire(signer, p1, args.kid)  # wire 里的 sha/签名还是 p1 的
    wire["payload"] = p1b
    code, body = post(args.base_url, wire)
    c.check("T3 同号异内容 409 PACKET_SHA_MISMATCH",
            code == 409 and body.get("code") == "PACKET_SHA_MISMATCH", f"{code} {body}")

    # ---- T4 跳号 → 409 SEQ_GAP -------------------------------------------
    code, body = post(args.base_url, signed_wire(signer, make_payload(args.tenant, s + 2), args.kid))
    c.check("T4 跳号 409 SEQ_GAP",
            code == 409 and body.get("code") == "SEQ_GAP", f"{code} {body}")

    # ---- T5 补齐断号 → 201；T6 后续包恢复 → 201 ---------------------------
    code, body = post(args.base_url, signed_wire(signer, make_payload(args.tenant, s + 1), args.kid))
    c.check("T5 补包 201", code == 201 and body.get("status") == "APPLIED", f"{code} {body}")
    code, body = post(args.base_url, signed_wire(signer, make_payload(args.tenant, s + 2), args.kid))
    c.check("T6 续号 201", code == 201 and body.get("status") == "APPLIED", f"{code} {body}")

    # ---- T7 摘要与签名一致但 payload 被换 → 401（验签挡住）-----------------
    p3b = make_payload(args.tenant, s + 3)
    p3b["totals"]["model_tokens"] = 999999
    wire = signed_wire(signer, make_payload(args.tenant, s + 3), args.kid)
    wire["payload"] = p3b                       # payload 换掉
    wire["payload_sha256"] = payload_sha256(p3b)  # 攻击者重算摘要（sha 自洽）
    wire["signature"] = signer.sign(make_payload(args.tenant, s + 3))  # 签名还是原 payload 的
    code, body = post(args.base_url, wire)
    c.check("T7 摘要自洽但签名不符 401 PACKET_BAD_SIGNATURE",
            code == 401 and body.get("code") == "PACKET_BAD_SIGNATURE", f"{code} {body}")

    # ---- T8 未签名 → 401 --------------------------------------------------
    wire = signed_wire(signer, make_payload(args.tenant, s + 3), args.kid)
    wire["signature"] = None
    code, body = post(args.base_url, wire)
    c.check("T8 未签名 401", code == 401 and body.get("code") == "PACKET_BAD_SIGNATURE",
            f"{code} {body}")

    # ---- T9 未知租户 → 404 TENANT_UNKNOWN ---------------------------------
    code, body = post(args.base_url, signed_wire(signer, make_payload("ghost-tenant", s + 3), args.kid))
    c.check("T9 未知租户 404 TENANT_UNKNOWN",
            code == 404 and body.get("code") == "TENANT_UNKNOWN", f"{code} {body}")

    # ---- T10 缺字段 → 400 --------------------------------------------------
    wire = signed_wire(signer, make_payload(args.tenant, s + 3), args.kid)
    wire.pop("packet_no")
    code, body = post(args.base_url, wire)
    c.check("T10 缺 packet_no 400", code == 400 and body.get("code") == "BAD_REQUEST",
            f"{code} {body}")

    # ---- T11 未知 kid → 401（即使单公钥部署）-------------------------------
    wire = signed_wire(signer, make_payload(args.tenant, s + 3), args.kid)
    wire["kid"] = "ghost-kid"
    code, body = post(args.base_url, wire)
    c.check("T11 未知 kid 401", code == 401 and body.get("code") == "PACKET_BAD_SIGNATURE",
            f"{code} {body}")

    # ---- T13 并发同号包 → 恰好一个 201、其余 200，绝不 5xx -------------------
    # 这一条专门验「租户行锁是否真的在事务里生效」：JdbcTemplate 与 JPA 混用时，
    # 若 SELECT ... FOR UPDATE 没跑在同一个事务/连接上，锁立刻释放等于没锁，
    # 5 个并发会一起通过幂等查重，然后第 2~5 个 INSERT 撞 UNIQUE 抛 DuplicateKey → 500。
    # 所以判据不是"有没有报错"，而是"一个 201 + 其余 200 ALREADY_APPLIED + 零 5xx"。
    wire13 = signed_wire(signer, make_payload(args.tenant, s + 3), args.kid)
    with ThreadPoolExecutor(max_workers=5) as ex:
        results = list(ex.map(lambda _: post(args.base_url, wire13), range(5)))
    codes = [r[0] for r in results]
    c.check("T13 并发同号：恰好一个 201、其余 200、无 5xx",
            codes.count(201) == 1 and set(codes) <= {200, 201}, f"codes={codes}")

    # ---- T12 rollup 对账（可选）--------------------------------------------
    if args.mysql_cmd:
        sql = ("SELECT period, model_tokens, call_count, last_packet_no FROM ap_usage_rollup "
               f"WHERE tenant_code='{args.tenant}' ORDER BY period")
        out = subprocess.run(args.mysql_cmd.format(sql), shell=True,
                             capture_output=True, text=True, timeout=60)
        expected_tokens = 100 * (s + (s + 1) + (s + 2) + (s + 3))  # T1+T5+T6+T13 四包成功落账
        ok = str(expected_tokens) in out.stdout
        c.check("T12 rollup 汇总含本轮成功包的 model_tokens（并发包不得重复计入）", ok,
                f"stdout={out.stdout!r} stderr={out.stderr!r}")
    else:
        print("[SKIP] T12 rollup 对账（未给 --mysql-cmd）")

    print(f"\n== 控制面收包端 e2e：{c.passed} 通过 / {c.failed} 失败 ==")
    return 1 if c.failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
