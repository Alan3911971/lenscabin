#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""拼装 v4 候选对比总图（SVG）+ HTML 包装（供 Edge 无头截图存档）"""
import pathlib

BASE = pathlib.Path(__file__).resolve().parent.parent  # _app_brand/tech
V4 = BASE / "v4"
CANDS = ["logo_v4_d1.svg", "logo_v4_d2.svg", "logo_v4_d3.svg", "logo_v4_d4.svg"]
NAMES = ["D1 · 渐变玻璃镜舱", "D2 · 六叶光圈快门", "D3 · 细线对焦·亮底", "D4 · 单符号瞳孔舱"]
DESCS = [
    "主推｜品牌蓝渐变 + 玻璃镜片高光，现代科技质感",
    "机械精密感：六叶片快门 + 内六边光圈 + 发光核心",
    "亮底白卡，完全沿用项目细线 token，仅一处荧光对焦点",
    "做减法：六边舱 + 光瞳单符号，无扫描件无对焦框",
]

def load(name):
    txt = (V4 / name).read_text(encoding="utf-8")
    txt = txt.replace('<?xml version="1.0" encoding="UTF-8"?>', "").strip()
    return txt

def embed(name, x, y, size):
    inner = load(name)
    # 去掉外层 svg 标签，换成带定位的
    i0 = inner.index("<svg")
    i1 = inner.index(">", i0) + 1
    body = inner[i1: inner.rindex("</svg>")]
    return (f'<svg x="{x}" y="{y}" width="{size}" height="{size}" '
            f'viewBox="0 0 108 108" xmlns="http://www.w3.org/2000/svg">{body}</svg>')

XS = [40, 430, 820, 1210]
parts = []
parts.append('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1600 780" width="1600" height="780">')
parts.append('<rect width="1600" height="780" fill="#0a1526"/>')
parts.append('<text x="40" y="56" font-family="Segoe UI,Microsoft YaHei,sans-serif" font-size="30" font-weight="700" fill="#eef2fe">LensCabin 试镜舱 · 科技感 Logo 第四轮候选（v4）</text>')
parts.append('<text x="40" y="88" font-family="Segoe UI,Microsoft YaHei,sans-serif" font-size="15" fill="#7f9cc9">四个方向互相拉开：玻璃渐变 / 机械光圈 / 浅色细线 / 单符号极简 ｜ 拍板前不落资源不打包</text>')
for k, (name, cname, desc) in enumerate(zip(CANDS, NAMES, DESCS)):
    x = XS[k]
    parts.append(embed(name, x, 115, 300))
    weight = "700" if k == 0 else "600"
    color = "#7fe7ff" if k == 0 else "#eef2fe"
    tag = "　主推" if k == 0 else ""
    parts.append(f'<text x="{x}" y="448" font-family="Segoe UI,Microsoft YaHei,sans-serif" font-size="21" font-weight="{weight}" fill="{color}">{cname}{tag}</text>')
    parts.append(f'<text x="{x}" y="476" font-family="Segoe UI,Microsoft YaHei,sans-serif" font-size="13.5" fill="#8aa5d0">{desc}</text>')
    parts.append(embed(name, x, 495, 56))
    parts.append(embed(name, x + 70, 519, 32))
    parts.append(f'<text x="{x+118}" y="540" font-family="Segoe UI,Microsoft YaHei,sans-serif" font-size="12" fill="#5f7ba8">← 56px / 32px 桌面实际观感</text>')
parts.append('<text x="40" y="640" font-family="Segoe UI,Microsoft YaHei,sans-serif" font-size="14" fill="#7f9cc9">色值来源：品牌 token #3056d3/#2647b8/#eef2fe/#c7d5f8/#f6f6f8/#ffffff + 第三版已许可科技族 #22d3ee/#38bdf8/#60a5fa/#0b1e3a/#071122 ｜ 无被否自造色</text>')
parts.append("</svg>")

out_svg = V4 / "候选对比_v4.svg"
out_svg.write_text("\n".join(parts), encoding="utf-8")

html = ('<!DOCTYPE html><html><head><meta charset="utf-8">'
        '<style>html,body{margin:0;padding:0;background:#0a1526;}</style></head><body>'
        + "\n".join(parts) + "</body></html>")
(V4 / "_sheet_v4.html").write_text(html, encoding="utf-8")
print("written:", out_svg, len("\n".join(parts)), "bytes")
