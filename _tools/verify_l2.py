#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
L2 重排校验器
对每个改了版式的 Thymeleaf 模板，与 git HEAD 版本比对，确认：
  1. id / name / onclick / th:* 属性「多重集合」只增不减（可新增，绝不允许丢）
  2. 结构性标签数量不减（form/table/tr/td/th/input/select/option/button/a/script）
  3. div / table / form / select 的开闭配平与 HEAD 一致（都是 0 或都是同一差值）
用法： python _tools/verify_l2.py <file1> [file2 ...]
"""
import subprocess
import sys
import re
from collections import Counter

ATTRS = ("id", "name", "onclick", "href", "action", "type", "value")
TAGS = ("form", "table", "tr", "td", "th", "input", "select", "option", "button", "a", "script", "textarea")
PAIRS = ("div", "table", "form", "select", "textarea", "tr", "ul")


_HEAD_CACHE = {}


def load_heads(paths):
    """一次 git cat-file --batch 取回所有 HEAD 版本，避免逐文件起进程（160 文件会超时）"""
    req = "".join(f"HEAD:{p}\n" for p in paths).encode()
    res = subprocess.run(["git", "cat-file", "--batch"], input=req, capture_output=True).stdout
    i = 0
    for p in paths:
        nl = res.find(b"\n", i)
        if nl < 0:
            break
        head = res[i:nl].decode("utf-8", "ignore")
        i = nl + 1
        if head.endswith("missing") or " " not in head:
            _HEAD_CACHE[p] = None
            continue
        size = int(head.rsplit(" ", 1)[1])
        _HEAD_CACHE[p] = res[i:i + size].decode("utf-8-sig", "ignore")
        i += size + 1


def head_text(path):
    if path in _HEAD_CACHE:
        return _HEAD_CACHE[path]
    try:
        return subprocess.run(["git", "show", f"HEAD:{path}"], capture_output=True,
                              check=True).stdout.decode("utf-8-sig")
    except subprocess.CalledProcessError:
        return None


def attr_counter(s):
    c = Counter()
    for a in ATTRS:
        for m in re.finditer(r'\b' + a + r'\s*=\s*"([^"]*)"', s):
            c[f'{a}={m.group(1)}'] += 1
    for m in re.finditer(r'\b(th:[a-zA-Z]+)\s*=\s*"([^"]*)"', s):
        c[m.group(1) + "=" + m.group(2)] += 1
    return c


def tag_counter(s):
    return Counter({t: len(re.findall(r"<" + t + r"[\s>]", s)) for t in TAGS})


def balance(s):
    out = {}
    for t in PAIRS:
        out[t] = len(re.findall(r"<" + t + r"[\s>]", s)) - len(re.findall(r"</" + t + r">", s))
    return out


def main(files):
    load_heads(files)
    bad = 0
    for path in files:
        old = head_text(path)
        new = open(path, encoding="utf-8-sig").read()
        print(f"\n=== {path} ===")
        if old is None:
            print("  跳过：HEAD 中不存在（新文件）")
            continue
        ok = True

        oa, na = attr_counter(old), attr_counter(new)
        lost = {k: oa[k] - na.get(k, 0) for k in oa if oa[k] - na.get(k, 0) > 0}
        added = sum(na.values()) - sum(oa.values())
        # 允许「被更长的表达式取代」：新版本里同一属性的某个表达式包含旧表达式全文
        superseded = {}
        for k in list(lost):
            name, _, val = k.partition("=")
            probe = [v for v in (val, val.strip("'"), val.split("'")[0]) if len(v) > 3]
            if any(p and p in x.split("=", 1)[1] for p in probe for x in na if "=" in x and x.split("=", 1)[0] == name):
                superseded[k] = lost.pop(k)
        if lost:
            ok = False
            print(f"  [X] 丢失属性 {len(lost)} 项：")
            for k, v in list(lost.items())[:12]:
                print(f"        -{v}  {k[:110]}")
        else:
            extra = f"，{len(superseded)} 项被更长表达式取代" if superseded else ""
            print(f"  [OK] 属性无丢失（id/name/onclick/href/action/th:* 共 {sum(oa.values())} 项，新增 {added}{extra}）")
            for k in superseded:
                print(f"        ~ {k[:110]}")

        ot, nt = tag_counter(old), tag_counter(new)
        dec = {k: ot[k] - nt[k] for k in ot if ot[k] - nt[k] > 0}
        if dec:
            ok = False
            print(f"  [X] 结构标签减少：{dec}")
        else:
            print("  [OK] 结构标签无减少：" + " ".join(f"{k}={nt[k]}" for k in ("form", "table", "tr", "td", "input", "select", "button", "script")))

        ob, nb = balance(old), balance(new)
        if ob != nb:
            ok = False
            print(f"  [X] 标签配平变化 HEAD={ob} NEW={nb}")
        else:
            print(f"  [OK] 标签配平一致（div 差值 {nb['div']}）")

        if not ok:
            bad += 1
    print(f"\n==== 结果：{len(files) - bad}/{len(files)} 通过 ====")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
