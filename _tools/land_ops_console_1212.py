# -*- coding: utf-8 -*-
"""把 V2 作战台版面层（v2-ops-console.css）挂到生产 head（幂等，apply/verify/rollback）

方式：对每个已引用 design-v2-system.css 的模板，在其后**紧邻**插入一行 link。
      行尾风格按原文件保持（layout.html 纯 CRLF，其余纯 LF）。
跳过：h5/store-staff-console（自有移动端皮肤，非本层适用范围）。
"""
import re, shutil, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TPL = ROOT / "mod-merchant/src/main/resources/templates/merchant"
BAK = ROOT / "_backups/v2-ops-console-20261212"
CSS = ROOT / "mod-merchant/src/main/resources/static/merchant/v2-ops-console.css"
SKIP = {"h5/store-staff-console.html"}

ANCHOR_RE = re.compile(r'^(\s*)<link[^>]*design-v2-system\.css[^>]*>\s*$', re.M)
LINE = '<link rel="stylesheet" th:href="@{/static/merchant/v2-ops-console.css}">'


def targets():
    return [p for p in sorted(TPL.rglob("*.html"))
            if "design-v2-system.css" in p.read_text(encoding="utf-8")
            and p.relative_to(TPL).as_posix() not in SKIP]


def apply():
    changed = []
    for p in targets():
        rel = p.relative_to(TPL).as_posix()
        raw = p.read_bytes()
        crlf = raw.count(b"\r\n") > 0 and raw.count(b"\n") == raw.count(b"\r\n")
        text = raw.decode("utf-8")
        if "v2-ops-console.css" in text:
            print("  SKIP %-40s already" % rel)
            continue
        # bytes 级定位：在锚点所在行的行尾换行之后插入，行尾风格随原文件
        key = b"design-v2-system.css"
        i = raw.find(key)
        if i < 0:
            print("  !!   %-40s anchor not found" % rel)
            continue
        j = raw.find(b"\n", i)
        if j < 0:
            print("  !!   %-40s no line end" % rel)
            continue
        line_start = raw.rfind(b"\n", 0, i) + 1
        indent = b""
        k = line_start
        while raw[k:k+1] in (b" ", b"\t"):
            indent += raw[k:k+1]; k += 1
        nl = b"\r\n" if crlf else b"\n"
        ins = indent + LINE.encode("utf-8")
        new_raw = raw[:j + 1] + ins + nl + raw[j + 1:]
        b = BAK / rel
        b.parent.mkdir(parents=True, exist_ok=True)
        if not b.exists():
            shutil.copy2(p, b)
        p.write_bytes(new_raw)
        changed.append(rel)
        print("  OK   %-40s %s" % (rel, "CRLF" if crlf else "LF"))
    return changed


def verify():
    ok = bad = 0
    for p in targets():
        rel = p.relative_to(TPL).as_posix()
        raw = p.read_bytes()
        crlf = raw.count(b"\r\n") > 0 and raw.count(b"\n") == raw.count(b"\r\n")
        text = raw.decode("utf-8")
        n = text.count("v2-ops-console.css")
        # 必须在 design-v2-system 之后（层叠顺序）
        i_sys = text.find("design-v2-system.css")
        i_ops = text.find("v2-ops-console.css")
        good = (n == 1 and i_ops > i_sys and (b"\n" not in raw.replace(b"\r\n", b"") if crlf
                else b"\r\n" not in raw))
        print("  %s %-40s n=%d after=%s %s" % ("PASS" if good else "FAIL", rel, n,
                                               i_ops > i_sys, "CRLF" if crlf else "LF"))
        ok += good
        bad += (not good)
    print("VERIFY %d PASS / %d FAIL" % (ok, bad))
    return bad == 0


def rollback():
    for b in BAK.rglob("*.html"):
        rel = b.relative_to(BAK).as_posix()
        shutil.copy2(b, TPL / rel)
        print("  restored", rel)


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "verify"
    print("=== CSS bytes:", CSS.stat().st_size)
    if mode == "apply":
        ch = apply()
        print("\nCHANGED", len(ch))
        verify()
    elif mode == "verify":
        verify()
    elif mode == "rollback":
        rollback()
