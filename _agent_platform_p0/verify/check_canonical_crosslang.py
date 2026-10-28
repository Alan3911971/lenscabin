"""跨语言 canonical JSON 一致性防线。

为什么必须有这个脚本
--------------------
控制面（Java，mod-admin）与数据面（Python，agentp）对同一个 payload 各自序列化
再比 sha256。两边只要有一个字节不一致，签名就永远验不过，而且两边各自"算对了"，
日志里只看到 PACKET_BAD_SIGNATURE —— 这类问题的排查成本极高（规范 02 开篇
"签了验不过"就是它）。所以不能靠人肉核对注释，必须机器逐字节比对。

做法：本脚本把 PacketCanonicalJson.java 单独编译（不构建整个 jar、不部署），
用 Python 侧同一批 case 生成 Java 构造代码 → 跑 → 比对 sha256。

用法：
  python check_canonical_crosslang.py [--javac PATH] [--java PATH]
  JDK 默认依次找：--javac 参数 / JAVA_HOME / D:\\devtools\\jdk（本机唯一可用 JDK，
  PATH 里的 C:/tools/jdk-17.0.12+7 缺 lib/modules 会静默出 0 退出码）
"""

from __future__ import annotations

import argparse
import hashlib
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve()
P0 = HERE.parents[1]
JAVA_SRC = P0.parent / "mod-admin/src/main/java/com/lenscabin/admin/service/agentp/PacketCanonicalJson.java"

sys.path.insert(0, str(P0 / "gateway"))
from agentp.ticket import canonical_json  # noqa: E402

# --------------------------------------------------------------------------
# 测试用 case：两边必须是同一批（本文件是唯一真源，Java 侧由它生成）
CASES: list[object] = [
    # 0 真实用量包同构（嵌套 list of map，含中文）
    {
        "v": 1, "tenant_code": "lenscabin", "packet_no": 42,
        "from_seq": 410, "to_seq": 419, "row_count": 1,
        "exported_at": "2026-10-28T12:00:00",
        "totals": {"call_count": 1, "failed_count": 0, "model_tokens": 100,
                   "refunded_tokens": 0, "rejected_count": 0},
        "by_model": [{"agent_type": "TRYON", "call_count": 1, "failed_count": 0,
                      "model": "眼镜-试戴助手", "model_tokens": 100,
                      "provider": "ark", "refunded_tokens": 0}],
    },
    # 1 控制字符（\x01 \x1f）+ 引号 + 反斜杠 + 0x7F + emoji
    {"a": 'line1\nline2\ttab"q"\\b\\/',
     "b": "\x01\x1f \x7f",
     "c": "\U0001F600中文"},
    # 2 键序无关 + 大小写/下划线混排
    {"zebra": 1, "alpha": 2, "Zebra": 3, "_x": 4,
     "nest": {"y": 1, "x": 2, "X": 3, "B": 4, "a": 5}},
    # 3 大整数（>2^53）/ 布尔 / null / 空集
    {"big": 9007199254740993, "t": True, "f": False, "n": None,
     "empty": [], "em": {}},
]


def java_literal(obj) -> str:
    """把 Python 对象生成为 Java 表达式（m(...) / l(...) 辅助方法，允许 null 值）。"""
    if obj is None:
        return "null"
    if obj is True:
        return "Boolean.TRUE"
    if obj is False:
        return "Boolean.FALSE"
    if isinstance(obj, bool):
        return "Boolean.TRUE" if obj else "Boolean.FALSE"
    if isinstance(obj, int):
        if -(2 ** 31) <= obj < 2 ** 31:
            return str(obj)
        if -(2 ** 63) <= obj < 2 ** 63:
            return f"{obj}L"
        return f'new java.math.BigInteger("{obj}")'
    if isinstance(obj, float):
        raise SystemExit("case 里出现浮点：本脚本刻意不测浮点（两边都应拒绝，见 FloatReject）")
    if isinstance(obj, str):
        out = []
        for ch in obj:
            o = ord(ch)
            if ch == '"':
                out.append('\\"')
            elif ch == "\\":
                out.append("\\\\")
            elif ch == "\n":
                out.append("\\n")
            elif ch == "\r":
                out.append("\\r")
            elif ch == "\t":
                out.append("\\t")
            elif o < 0x20:
                out.append(f"\\u{o:04x}")
            else:
                out.append(ch)  # 非 ASCII 原样（javac -encoding UTF-8）
        return '"' + "".join(out) + '"'
    if isinstance(obj, dict):
        parts = []
        for k, v in obj.items():
            parts.append(java_literal(k))
            parts.append(java_literal(v))
        return "m(" + ", ".join(parts) + ")"
    if isinstance(obj, (list, tuple)):
        return "l(" + ", ".join(java_literal(v) for v in obj) + ")"
    raise SystemExit(f"case 含不支持的类型: {type(obj)}")


JAVA_MAIN = """import com.lenscabin.admin.service.agentp.PacketCanonicalJson;
import java.security.MessageDigest;
import java.util.*;

public class CanonCases {{
    static Map<String,Object> m(Object... kv) {{
        Map<String,Object> r = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) r.put((String) kv[i], kv[i + 1]);
        return r;
    }}
    static List<Object> l(Object... v) {{ return new ArrayList<>(Arrays.asList(v)); }}

    public static void main(String[] a) throws Exception {{
        List<Object> cases = new ArrayList<>();
{case_adds}
        for (int i = 0; i < cases.size(); i++) {{
            byte[] c = PacketCanonicalJson.canonical(cases.get(i));
            byte[] d = MessageDigest.getInstance("SHA-256").digest(c);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            System.out.println(i + ":" + sb);
        }}
    }}
}}
"""


def find_jdk(explicit_javac: str | None) -> tuple[str, str]:
    if explicit_javac:
        d = Path(explicit_javac)
        exe = ".exe" if os.name == "nt" else ""
        return str(d / f"javac{exe}"), str(d / f"java{exe}")
    cands: list[Path] = []
    if os.environ.get("JAVA_HOME"):
        cands.append(Path(os.environ["JAVA_HOME"]) / "bin")
    cands.append(Path(r"D:\devtools\jdk\bin"))
    for c in cands:
        exe = ".exe" if os.name == "nt" else ""
        if (c / f"javac{exe}").exists() and (c / f"java{exe}").exists():
            return str(c / f"javac{exe}"), str(c / f"java{exe}")
    found = shutil.which("javac")
    if found:
        return found, str(Path(found).with_name("java" + (".exe" if os.name == "nt" else "")))
    raise SystemExit("找不到 JDK：用 --javac 指定 bin 目录（本机为 D:\\devtools\\jdk\\bin）")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--javac", default=None, help="JDK bin 目录")
    args = ap.parse_args()
    if not JAVA_SRC.exists():
        raise SystemExit(f"找不到 {JAVA_SRC}")
    javac, java = find_jdk(args.javac)

    work = Path(tempfile.mkdtemp(prefix="canon_xlang_"))
    try:
        pkg = work / "com/lenscabin/admin/service/agentp"
        pkg.mkdir(parents=True)
        shutil.copy(JAVA_SRC, pkg / "PacketCanonicalJson.java")
        case_adds = "\n".join(f"        cases.add({java_literal(c)});" for c in CASES)
        (work / "CanonCases.java").write_text(JAVA_MAIN.format(case_adds=case_adds),
                                              encoding="utf-8")

        r = subprocess.run([javac, "-d", str(work), "-encoding", "UTF-8",
                            str(pkg / "PacketCanonicalJson.java"), str(work / "CanonCases.java")],
                           capture_output=True, text=True, encoding="utf-8", errors="replace")
        if r.returncode != 0:
            print("[FAIL] javac 编译失败：\n" + (r.stdout or "") + (r.stderr or ""))
            return 1

        r = subprocess.run([java, "-Dfile.encoding=UTF-8", "-cp", str(work), "CanonCases"],
                           capture_output=True, text=True, encoding="utf-8", errors="replace")
        if r.returncode != 0:
            print("[FAIL] java 运行失败：\n" + (r.stdout or "") + (r.stderr or ""))
            return 1

        java_digests = {}
        for line in r.stdout.strip().splitlines():
            idx, digest = line.split(":", 1)
            java_digests[int(idx)] = digest.strip()

        passed = failed = 0
        for i, case in enumerate(CASES):
            py = hashlib.sha256(canonical_json(case)).hexdigest()
            jv = java_digests.get(i)
            if py == jv:
                print(f"[PASS] case{i} {py[:16]}…")
                passed += 1
            else:
                print(f"[FAIL] case{i}\n  python={py}\n  java  ={jv}")
                failed += 1
        print(f"\n== 跨语言 canonical 一致性：{passed} 通过 / {failed} 失败 ==")
        return 1 if failed else 0
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    raise SystemExit(main())
