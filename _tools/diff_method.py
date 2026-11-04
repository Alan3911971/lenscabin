#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""单方法归一化字节码 diff（配合 compare_prod_bytecode.py 定位最后一公里差异）。
用法: python _tools/diff_method.py --prod <prod classes> --local <local classes> --class <FQCN> --method <关键字>
"""
import argparse
import difflib
import sys

sys.path.insert(0, __file__.rsplit("\\", 1)[0].rsplit("/", 1)[0])
from compare_prod_bytecode import javap_methods  # noqa: E402


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--prod", required=True)
    ap.add_argument("--local", required=True)
    ap.add_argument("--class", dest="cls", required=True)
    ap.add_argument("--method", required=True)
    a = ap.parse_args()
    pm = javap_methods(a.cls, a.prod)
    lm = javap_methods(a.cls, a.local)
    hits = [k for k in pm if a.method in k]
    if not hits:
        print("生产侧找不到方法: " + a.method)
        return 1
    for k in hits:
        print("##### " + k)
        for line in difflib.unified_diff(pm[k], lm.get(k, []), "prod", "local", lineterm="", n=3):
            print(line)
    return 0


if __name__ == "__main__":
    sys.exit(main())
