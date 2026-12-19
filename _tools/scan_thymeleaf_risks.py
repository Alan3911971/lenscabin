#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""全量扫描 Thymeleaf 模板的已知致死模式：
1. 空 th:* 属性（th:text="" / th:each="x : " 等）-> Could not parse as expression
2. .iterator().next() 选择体 -> 空集合 NoSuchElementException
3. #maps.keySet -> EL1004 Method not found
4. th:action/th:href 等属性值里 ${...?@{... 括号失衡
5. th:fragment="layout" 不存在的片段 / merchant/layout 错误前缀引用
"""
import re, sys, pathlib

ROOTS = [
    pathlib.Path("mod-merchant/src/main/resources/templates"),
    pathlib.Path("mod-admin/src/main/resources/templates"),
    pathlib.Path("mod-site-api/src/main/resources/templates"),
]
TH_ATTRS = ["text", "utext", "value", "action", "href", "src", "each", "if",
            "unless", "selected", "attr", "field", "object", "with", "fragment",
            "replace", "insert", "remove", "classappend", "style"]
ATTR_RE = re.compile(r'\bth:([a-zA-Z\-]+)\s*=\s*"([^"]*)"')

def brace_balance(s):
    """返回 { 深度与是否失衡（只数 ${ @{ 相关的花括号）"""
    depth = 0
    for ch in s:
        if ch == '{':
            depth += 1
        elif ch == '}':
            depth -= 1
    return depth

findings = []
for root in ROOTS:
    if not root.exists():
        continue
    for f in root.rglob("*.html"):
        if ".bak" in f.name:
            continue
        try:
            text = f.read_text(encoding="utf-8-sig")
        except Exception:
            continue
        lines = text.split("\n")
        for i, line in enumerate(lines, 1):
            for m in ATTR_RE.finditer(line):
                attr, val = m.group(1), m.group(2)
                # 1. 空表达式（含 "s : " 这种 trailing 空格迭代体）
                if val == "" or (attr == "each" and val.strip().endswith(":")):
                    findings.append((f, i, "EMPTY-EXPR", line.strip()[:150]))
                    continue
                # 2. iterator().next()
                if ".iterator().next()" in val or ".iterator().next()" in line:
                    findings.append((f, i, "ITER-NEXT", line.strip()[:150]))
                # 3. #maps.keySet
                if "#maps.keySet" in val:
                    findings.append((f, i, "MAPS-KEYSET", line.strip()[:150]))
                # 4. 含 @{ 的 ${...} 表达式括号失衡
                if attr in ("action", "href") and "@{" in val and "${" in val:
                    d = brace_balance(val)
                    if d != 0:
                        findings.append((f, i, "BRACE-UNBALANCED(depth=%d)" % d, line.strip()[:150]))
            # 5. 整行级检查
            if "merchant/layout :: layout" in line:
                findings.append((f, i, "BAD-FRAGMENT-REF", line.strip()[:150]))
            if re.search(r'th:fragment\s*=\s*"layout"', line):
                findings.append((f, i, "LAYOUT-FRAGMENT-DEF", line.strip()[:150]))

print("共 %d 处疑似问题：" % len(findings))
cur = None
for f, i, kind, snippet in findings:
    rel = str(f).replace("\\", "/")
    if rel != cur:
        print("\n### %s" % rel)
        cur = rel
    print("  L%-5d [%s] %s" % (i, kind, snippet))
