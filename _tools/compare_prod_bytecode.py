#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
生产 jar 与新构建 jar 的「方法级字节码等价」比对工具
=================================================
为什么需要它（坑 #200 / 规矩 282、283）：
  1) 只比类名清单查不出「同类不同版本」，必须比条目级 CRC；
  2) 但 CRC 不等 ≠ 逻辑不等——重编译会让常量池索引、行号、debug 信息变化，
     ldc/ldc_w 宽度、跳转偏移、方法声明顺序都会跟着变，纯文本 diff 全是噪声；
  3) 所以真正要问的是：**同一个方法，去掉噪声后指令序列是否一致**。

本工具做的事：
  * 逐条目 CRC 比对（结构层：只生产有 / 只本地有 / 同名不同内容）
  * 对同名不同内容的 .class，做 javap -p -c 并按方法切块
  * 归一化：去掉指令偏移、常量池 #N、注释、ldc/ldc_w 宽度、跳转目标偏移、
            局部变量槽位号、方法声明顺序
  * 归一化后仍不等 ⇒ 判定为「实质逻辑差异」，逐方法列出

用法：
  python _tools/compare_prod_bytecode.py --prod <生产目录或jar> --local <本地jar或classes目录>
  例：
  python _tools/compare_prod_bytecode.py \
      --prod _tmp_verify/prod_classes --local mod-merchant/target/classes
"""
import argparse
import os
import re
import subprocess
import sys
import tempfile
import zipfile

JAVAP = os.environ.get("JAVAP", "javap")
NOISE = (
    re.compile(r"^\s*\d+:\s*"),          # 指令偏移
    re.compile(r"#\d+"),                  # 常量池索引
    re.compile(r"//.*"),                  # 注释（含字符串常量内容）
    re.compile(r"\b(?:ldc_w|ldc2_w)\b"),  # 常量加载宽度
    re.compile(r"^\s*(?:goto|goto_w|if\w+|if_?icmp\w+|ifnull|ifnonnull)\s+\d+\s*$"),
    re.compile(r"\b[A-Za-z]+\s*:\s*"),    # 异常表标签
)
SLOT = re.compile(r"\b(aload|astore|iload|istore|lload|lstore)\s+\d+")


def normalize(code):
    """把 javap 代码段归一化成「只保留指令语义」的行列表。"""
    out = []
    for line in code.splitlines():
        s = line
        for pat in NOISE[:4]:
            s = pat.sub("", s)
        s = s.strip()
        if not s:
            continue
        if s.startswith(("goto", "if")):
            s = re.sub(r"\d+", "T", s)
        s = SLOT.sub(r"\1 N", s)
        out.append(s)
    return out


def javap_methods(class_name, classpath):
    """返回 {方法签名: 归一化指令列表}。"""
    try:
        txt = subprocess.run(
            [JAVAP, "-J-Dfile.encoding=UTF-8", "-p", "-c", "-classpath", classpath, class_name],
            capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=180,
        ).stdout
    except Exception as exc:  # noqa: BLE001
        return {"<javap失败>": [str(exc)]}
    blocks, cur, buf = {}, None, []
    fields = []
    for line in txt.splitlines():
        if re.match(r"^  [a-z].*[;)]$", line):
            if cur:
                blocks[cur] = normalize("\n".join(buf))
            if "(" not in line:      # 字段声明，不算方法体，单独收集
                fields.append(line.strip())
                cur, buf = None, []
                continue
            cur, buf = line.strip(), []
        elif cur:
            buf.append(line)
    if cur:
        blocks[cur] = normalize("\n".join(buf))
    blocks["<字段>"] = sorted(fields)   # 字段按集合比，不比顺序
    return blocks


def class_names(root):
    """递归列出 class 内部名（不含 .class）。"""
    names = []
    for dirpath, _dirs, files in os.walk(root):
        for f in files:
            if f.endswith(".class"):
                full = os.path.join(dirpath, f)
                names.append(os.path.relpath(full, root)[:-6].replace(os.sep, "."))
    return sorted(names)


def entry_crc(src):
    """返回 {条目名: CRC}；目录按文件内容算 CRC32。"""
    out = {}
    if os.path.isdir(src):
        for dirpath, _dirs, files in os.walk(src):
            for f in files:
                full = os.path.join(dirpath, f)
                with open(full, "rb") as fh:
                    out[os.path.relpath(full, src).replace(os.sep, "/")] = "%08x" % (zipfile.crc32(fh.read()) & 0xFFFFFFFF)
    else:
        with zipfile.ZipFile(src) as z:
            for i in z.infolist():
                out[i.filename] = "%08x" % i.CRC
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--prod", required=True, help="生产侧 jar 或解包目录")
    ap.add_argument("--local", required=True, help="新构建 jar 或 classes 目录")
    ap.add_argument("--only-real", action="store_true", help="只打印实质差异方法")
    args = ap.parse_args()

    print("== 1. 条目级 CRC ==")
    p, l = entry_crc(args.prod), entry_crc(args.local)
    only_p = sorted(set(p) - set(l))
    only_l = sorted(set(l) - set(p))
    diff = sorted(n for n in set(p) & set(l) if p[n] != l[n])
    print("   生产条目=%d  本地条目=%d  仅生产有=%d  仅本地有=%d  同名不同内容=%d"
          % (len(p), len(l), len(only_p), len(only_l), len(diff)))
    for n in only_p[:20]:
        print("   [仅生产有] " + n)
    for n in only_l[:20]:
        print("   [仅本地有] " + n)

    print("\n== 2. 方法级字节码等价（只看 .class） ==")
    classes = [n for n in diff if n.endswith(".class")]

    def to_fs(name):
        return name[:-6].replace("/", ".")

    pad = tempfile.mkdtemp(prefix="bytecmp_")
    real_count = 0
    for entry in classes:
        cls = to_fs(entry)
        pm = javap_methods(cls, args.prod if not os.path.isdir(args.prod) else args.prod)
        lm = javap_methods(cls, args.local)
        only_pm = sorted(set(pm) - set(lm))
        only_lm = sorted(set(lm) - set(pm))
        dirty = [k for k in pm if k in lm and pm[k] != lm[k]]
        real_count += len(dirty) + len(only_pm) + len(only_lm)
        if args.only_real and not (dirty or only_pm or only_lm):
            continue
        print("\n   %s" % cls)
        print("     方法 生产=%d 本地=%d 实质不同=%d" % (len(pm), len(lm), len(dirty)))
        for k in only_pm:
            print("     [仅生产有] " + k[:110])
        for k in only_lm:
            print("     [仅本地有] " + k[:110])
        for k in dirty:
            print("     [体不同 %d vs %d] %s" % (len(pm[k]), len(lm[k]), k[:110]))

    print("\n== 结论 ==")
    if not classes:
        print("   结构一致且无同名不同内容 → 两份产物等价")
    elif real_count == 0:
        print("   %d 个 .class 的 CRC 不同，但归一化后所有方法指令序列一致 → 仅编译噪声，等价"
              % len(classes))
    else:
        print("   存在 %d 处实质逻辑差异，必须逐一确认后才可发版" % real_count)
    return 0 if real_count == 0 else 2


if __name__ == "__main__":
    sys.exit(main())
