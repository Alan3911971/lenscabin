"""控制面参考收包器（**仅用于验证**，不是生产实现）。

它存在的唯一目的：在还没有 Java 控制面之前，让「出箱→上行→幂等→断号→对账」
这条链路能被**真的跑一遍**，而不是在文档里假装成立。
生产真身是 mod-admin 的 `POST {control_url}/v1/usage/packets`（control_url 到 /agentp/api 为止） + `ap_usage_packet` 表。

严格实现 docs/agent-platform/01 第 5.3 的三条语义：
  201 APPLIED        首次且 packet_no 连续
  200 ALREADY_APPLIED 幂等重放（且 payload_sha256 必须一致，否则是串包/篡改）
  409 SEQ_GAP        断号。★ 停在这等补包，绝不跳过——跳过 = 永久丢账
"""

from __future__ import annotations

import json
import sqlite3
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SCHEMA = """
CREATE TABLE IF NOT EXISTS ap_tenant (
  id INTEGER PRIMARY KEY, code TEXT UNIQUE NOT NULL);
CREATE TABLE IF NOT EXISTS ap_usage_packet (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  tenant_code TEXT NOT NULL,
  packet_no   INTEGER NOT NULL,
  from_seq    INTEGER NOT NULL,
  to_seq      INTEGER NOT NULL,
  payload     TEXT NOT NULL,
  payload_sha256 TEXT NOT NULL,
  signature   TEXT,
  kid         TEXT,
  status      TEXT NOT NULL DEFAULT 'RECEIVED',
  reject_reason TEXT,
  received_at TEXT NOT NULL,
  applied_at  TEXT,
  UNIQUE (tenant_code, packet_no)
);
CREATE TABLE IF NOT EXISTS ap_usage_rollup (
  tenant_code TEXT NOT NULL,
  period      TEXT NOT NULL,
  model_tokens INTEGER NOT NULL DEFAULT 0,
  call_count   INTEGER NOT NULL DEFAULT 0,
  failed_count INTEGER NOT NULL DEFAULT 0,
  last_packet_no INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (tenant_code, period)
);
"""


class ControlPlaneStub:
    def __init__(self, pubkeys_dir: str | None = None, db_path: str = ":memory:"):
        self.db = sqlite3.connect(db_path, check_same_thread=False)
        self.db.executescript(SCHEMA)
        self.db.execute("PRAGMA busy_timeout=30000")
        self.lock = threading.Lock()
        self.verifiers = {}
        self.require_signature = True
        if pubkeys_dir:
            from agentp.packet import load_verifier
            self.verifiers = load_verifier(pubkeys_dir)
        self.rejected: list[dict] = []

    # ------------------------------------------------------------ 收包
    def apply(self, wire: dict) -> tuple[int, dict]:
        tenant = wire.get("tenant_code")
        no = wire.get("packet_no")
        payload = wire.get("payload")
        sha = wire.get("payload_sha256")
        sig = wire.get("signature")
        kid = wire.get("kid")

        if not tenant or no is None or payload is None:
            return 400, {"code": "BAD_REQUEST", "reason": "缺 tenant_code/packet_no/payload"}

        from agentp.packet import payload_sha256, verify_signature

        real_sha = payload_sha256(payload)
        if sha and sha != real_sha:
            self.rejected.append({"packet_no": no, "code": "PACKET_SHA_MISMATCH"})
            return 409, {"code": "PACKET_SHA_MISMATCH",
                         "reason": "包体已被改动：重算摘要与携带摘要不一致"}

        if self.require_signature:
            if not sig:
                self.rejected.append({"packet_no": no, "code": "PACKET_BAD_SIGNATURE"})
                return 401, {"code": "PACKET_BAD_SIGNATURE", "reason": "包未签名"}
            if kid and kid not in self.verifiers and len(self.verifiers) == 1:
                kid = next(iter(self.verifiers))  # 验证场景简化：单密钥免 kid 标注
            key = self.verifiers.get(kid) if kid else None
            if key is None and len(self.verifiers) == 1:
                key = next(iter(self.verifiers.values()))
            if key is None:
                self.rejected.append({"packet_no": no, "code": "PACKET_BAD_SIGNATURE"})
                return 401, {"code": "PACKET_BAD_SIGNATURE", "reason": f"未知 kid={kid}"}
            try:
                verify_signature(key, payload, sig)
            except ValueError as e:
                self.rejected.append({"packet_no": no, "code": "PACKET_BAD_SIGNATURE"})
                return 401, {"code": "PACKET_BAD_SIGNATURE", "reason": str(e)}

        with self.lock:
            row = self.db.execute(
                "SELECT payload_sha256, status FROM ap_usage_packet WHERE tenant_code=? AND packet_no=?",
                (tenant, no),
            ).fetchone()
            if row:
                if row[0] != real_sha:
                    return 409, {"code": "PACKET_SHA_MISMATCH",
                                 "reason": "同号包被重复提交但内容不同，疑似重放攻击或串号"}
                return 200, {"packet_no": no, "status": "ALREADY_APPLIED"}

            last = self.db.execute(
                "SELECT MAX(packet_no) FROM ap_usage_packet WHERE tenant_code=?", (tenant,)
            ).fetchone()[0]
            expected = 1 if last is None else int(last) + 1
            if int(no) != expected:
                # ★ 断号：只停在这一包，不收更后面的。
                #   留意 accept_* 这类"宽容"开关一律不做：宽容 = 静默丢账。
                return 409, {"code": "SEQ_GAP", "expected": expected, "got": int(no)}

            now = _now()
            self.db.execute(
                "INSERT INTO ap_usage_packet (tenant_code, packet_no, from_seq, to_seq, "
                "payload, payload_sha256, signature, kid, status, received_at, applied_at) "
                "VALUES (?,?,?,?,?,?,?,?, 'APPLIED', ?, ?)",
                (tenant, no, wire.get("from_seq", 0), wire.get("to_seq", 0),
                 json.dumps(payload, ensure_ascii=False), real_sha, sig, kid, now, now),
            )
            self._rollup(tenant, payload.get("exported_at", "")[:10] or "1970-01-01", payload)
            self.db.commit()
            return 201, {"packet_no": no, "status": "APPLIED"}

    def _rollup(self, tenant: str, period: str, payload: dict) -> None:
        t = payload.get("totals") or {}
        pstart = payload.get("exported_at", "")[:7]
        period = (pstart + "-01") if pstart else period
        self.db.execute(
            "INSERT INTO ap_usage_rollup (tenant_code, period, model_tokens, call_count, "
            "failed_count, last_packet_no) VALUES (?,?,?,?,?,?) "
            "ON CONFLICT(tenant_code, period) DO UPDATE SET "
            "model_tokens = model_tokens + excluded.model_tokens, "
            "call_count = call_count + excluded.call_count, "
            "failed_count = failed_count + excluded.failed_count, "
            "last_packet_no = excluded.last_packet_no",
            (tenant, period, int(t.get("model_tokens", 0)), int(t.get("call_count", 0)),
             int(t.get("failed_count", 0)), int(payload.get("packet_no", 0))),
        )

    # ------------------------------------------------------------ 对账视角
    def totals(self, tenant: str) -> dict:
        row = self.db.execute(
            "SELECT COALESCE(SUM(model_tokens),0), COALESCE(SUM(call_count),0), "
            "COALESCE(SUM(failed_count),0), COALESCE(MAX(last_packet_no),0) "
            "FROM ap_usage_rollup WHERE tenant_code=?", (tenant,),
        ).fetchone()
        cnt = self.db.execute(
            "SELECT COUNT(*) FROM ap_usage_packet WHERE tenant_code=?", (tenant,)).fetchone()[0]
        return {"model_tokens": int(row[0]), "call_count": int(row[1]),
                "failed_count": int(row[2]), "last_packet_no": int(row[3]),
                "packet_rows": int(cnt)}


def _now() -> str:
    from agentp.store import iso
    return iso()


class _Handler(BaseHTTPRequestHandler):
    stub: "ControlPlaneStub"

    def log_message(self, *a):  # 静音：验证脚本的输出要干净
        pass

    def do_POST(self):  # noqa: N802
        if self.path.rstrip("/") != "/v1/usage/packets":
            self._out(404, {"code": "NOT_FOUND", "path": self.path})
            return
        n = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(n) if n else b"{}"
        try:
            wire = json.loads(raw.decode("utf-8"))
        except json.JSONDecodeError as e:
            self._out(400, {"code": "BAD_REQUEST", "reason": f"JSON 解析失败: {e}"})
            return
        try:
            code, body = self.stub.apply(wire)
        except Exception as e:  # noqa: BLE001
            code, body = 500, {"code": "INTERNAL", "reason": f"{type(e).__name__}: {e}"}
        self._out(code, body)

    def do_GET(self):  # noqa: N802
        if self.path.startswith("/internal/totals/"):
            tenant = self.path.rsplit("/", 1)[-1]
            self._out(200, self.stub.totals(tenant))
            return
        self._out(404, {"code": "NOT_FOUND"})

    def _out(self, code: int, body: dict) -> None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


class ControlPlaneServer:
    def __init__(self, stub: ControlPlaneStub, port: int = 0):
        cls = type("H", (_Handler,), {"stub": stub})
        self.httpd = ThreadingHTTPServer(("127.0.0.1", port), cls)
        self.port = self.httpd.server_address[1]
        self.url = f"http://127.0.0.1:{self.port}"
        self._t = threading.Thread(target=self.httpd.serve_forever, daemon=True)

    def start(self) -> "ControlPlaneServer":
        self._t.start()
        return self

    def stopped(self) -> int:
        """停服但**保留端口已被占用不可复用**不重要；这里只是把线程停掉模拟断网。"""
        self.httpd.shutdown()
        self.httpd.server_close()
        self._t.join(timeout=5)
        return self.port
