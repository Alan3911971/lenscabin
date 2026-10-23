#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
L2 结构升级器（列表页通用）
------------------------------------------------------------
只做三类确定性改动，全部是「类名替换 + 插入面板头」，不重排嵌套：

  A. KPI 卡片行  <div class="row g-3 mb-*"> + 每格 .fs-4 大数字
     → <div class="pv2-stats"> + <div class="pv2-stat">（重建，属性原样搬运）
  B. 含 <form> 的卡片 → pv2-panel pv2-filters + 面板头「筛选条件」
  C. 含 <table> 的卡片 → pv2-panel + 面板头「数据列表」，body 改 is-flush
  D. 容器顶部插入 pv2-head（标题取 ${pageTitle}，摘要由上一步的指标自动拼）

红线：不删任何 th:* / id / name / onclick；格式化改动越少越好。
任何一步匹配不上就整文件跳过（不写盘），交给人手工。
用法： python _tools/l2_auto.py <file> [...]   （--dry 只报告）
"""
import re
import sys

TAG_RE = re.compile(r"<div\b[^>]*>|</div>", re.I)


def match_close(src, open_end):
    """从 open_end（开标签之后）起，返回配对 </div> 的起始下标"""
    depth = 1
    for m in TAG_RE.finditer(src, open_end):
        if m.group(0).lower().startswith("</"):
            depth -= 1
            if depth == 0:
                return m.start()
        else:
            depth += 1
    raise ValueError("div 未配平")


def attr(src, name):
    m = re.search(name + r'\s*=\s*"([^"]*)"', src)
    return m.group(1) if m else ""


def find_divs(src):
    """返回 [(start, open_end, close_start, close_end, tag_text)]"""
    out = []
    for m in re.finditer(r"<div\b[^>]*>", src, re.I):
        try:
            c = match_close(src, m.end())
        except ValueError:
            continue
        out.append((m.start(), m.end(), c, c + 6, m.group(0)))
    return out


def top_children(src, s, e):
    """src[s:e] 内第一层 <div> 子块"""
    kids = []
    depth = 0
    i = s
    while i < e:
        m = TAG_RE.search(src, i)
        if not m or m.start() >= e:
            break
        if m.group(0).lower().startswith("</"):
            depth -= 1
            i = m.end()
            continue
        if depth == 0:
            cs = match_close(src, m.end())
            kids.append((m.start(), m.end(), cs, cs + 6))
            i = cs + 6
            continue
        depth += 1
        i = m.end()
    return kids


def line_indent(src, pos):
    ls = src.rfind("\n", 0, pos) + 1
    return re.match(r"[ \t]*", src[ls:pos]).group(0)


def convert_kpi_row(src, s, open_end, close_start):
    """把一个 KPI 行改成 pv2-stats；失败返回 None"""
    ind = line_indent(src, s)
    kids = top_children(src, open_end, close_start)
    if not kids:
        return None
    stats = []
    for (ks, koe, kcs, kce) in kids:
        cell = src[koe:kcs]
        # 值：class 含 fs-4 的单行 div
        vm = re.search(r'<div\b[^>]*class="[^"]*\bfs-4\b[^"]*"[^>]*>(.*?)</div>', cell, re.S)
        if not vm:
            return None
        vtag, vinner = vm.group(0)[: vm.group(0).index(">") + 1], vm.group(1)
        if re.search(r"<div\b", vinner, re.I):   # 允许 <span>/<b> 等行内元素
            return None
        # 标签：值之前第一个纯文本 div
        pre = cell[: vm.start()]
        lm = None
        for cand in re.finditer(r"<div\b([^>]*)>", pre):
            end = pre.find("</div>", cand.end())
            if end < 0:
                continue
            txt = pre[cand.end():end]
            if "<" in txt:      # 非叶子节点，跳过
                continue
            lm = (cand.group(1), txt)
        if not lm or "th:" in lm[0]:
            return None
        label = lm[1].strip()
        vcls = attr(vtag, "class")
        tone = ""
        if "text-danger" in vcls:
            tone = " is-accent"
        elif "text-success" in vcls:
            tone = " is-ok"
        # 保留除 class / 颜色 style 以外的属性（th:text 必须原样搬走）
        raw = vtag[4:-1]
        raw = re.sub(r'class\s*=\s*"[^"]*"', "", raw)
        raw = re.sub(r'style\s*=\s*"[^"]*color[^"]*"', "", raw)
        attrs = re.sub(r"\s+", " ", raw).strip()
        i2, i4 = ind + "  ", ind + "    "
        stats.append(
            f'{i2}<div class="pv2-stat">\n'
            f'{i4}<span class="pv2-stat-lbl">{label}</span>\n'
            f'{i4}<span class="pv2-stat-val{tone}"{(" " + attrs) if attrs else ""}>{vinner}</span>\n'
            f"{i2}</div>"
        )
    return '<div class="pv2-stats">\n' + "\n".join(stats) + "\n" + ind + "</div>"


def upgrade(path, dry=False):
    src = open(path, encoding="utf-8-sig", newline="").read()
    cr = "\r" if "\r\n" in src else ""
    body = src.replace("\r\n", "\n")
    log = []

    if "pv2-head" in body:
        return f"{path}: 已有 pv2-head，跳过", False

    # ---- A. KPI 行 ----
    kpi_labels = []
    for (s, oe, cs, ce, tag) in find_divs(body):
        cls = attr(tag, "class")
        if not re.fullmatch(r"row g-3( mb-\d)?", cls.strip()):
            continue
        inner = body[oe:cs]
        if "fs-4" not in inner or inner.count('class="col-') < 2:
            continue
        new = convert_kpi_row(body, s, oe, cs)
        if not new:
            return f"{path}: KPI 行结构不符合预期，跳过（需手工）", False
        for m in re.finditer(r'<span class="pv2-stat-lbl">(.*?)</span>\s*<span class="pv2-stat-val[^"]*"[^>]*>(.*?)</span>', new, re.S):
            kpi_labels.append((m.group(1), m.group(2)))
        body = body[:s] + new + body[ce:]
        log.append("统计卡→指标带")
        break

    # ---- B. 筛选卡片 ----
    for (s, oe, cs, ce, tag) in find_divs(body):
        ind = line_indent(body, s)
        cls = attr(tag, "class")
        if "card" not in cls.split() or "pv2-panel" in cls:
            continue
        inner = body[oe:cs]
        if "<form" not in inner:
            continue
        if "method=\"post\"" in inner.lower():   # 保存类表单，不当作筛选
            continue
        # 直接子级 card-body
        m = re.match(r'\s*<div\b[^>]*class="([^"]*)"[^>]*>', inner)
        if not m or "card-body" not in m.group(1):
            continue
        head = ('<div class="pv2-panel-hd">'
                '<span class="pv2-panel-title"><i class="fas fa-filter"></i>筛选条件</span></div>')
        new_cls = "pv2-panel pv2-filters"
        newtag = re.sub(r'class="[^"]*"', f'class="{new_cls}"', tag, count=1)
        body_inner = inner[:m.start()] + re.sub(r'class="[^"]*"', 'class="pv2-panel-bd"', m.group(0), count=1) + inner[m.end():]
        body = body[:s] + newtag + "\n" + ind + "  " + head + body_inner + body[cs:]
        log.append("筛选卡→面板")
        break

    # ---- C. 列表卡片 ----
    for (s, oe, cs, ce, tag) in find_divs(body):
        ind = line_indent(body, s)
        cls = attr(tag, "class")
        if "card" not in cls.split() or "pv2-panel" in cls:
            continue
        inner = body[oe:cs]
        if "<table" not in inner:
            continue
        m = re.match(r'\s*<div\b[^>]*class="([^"]*)"[^>]*>', inner)
        # 已有 card-header 的卡片：表头本身可用，只换外壳、压平 body 内边距
        if m and "card-header" in m.group(1):
            newtag = re.sub(r'class="[^"]*"', 'class="pv2-panel"', tag, count=1)
            rest = re.sub(r'class="card-body[^"]*"', 'class="pv2-panel-bd is-flush"', inner, count=1)
            body = body[:s] + newtag + rest + body[cs:]
            log.append("列表卡→面板（沿用原卡头）")
            break
        if not m or "card-body" not in m.group(1):
            continue
        head = ('<div class="pv2-panel-hd">'
                '<span class="pv2-panel-title"><i class="fas fa-list"></i>数据列表</span></div>')
        newtag = re.sub(r'class="[^"]*"', 'class="pv2-panel"', tag, count=1)
        flushed = 'class="pv2-panel-bd is-flush"'
        body_inner = inner[:m.start()] + re.sub(r'class="[^"]*"', flushed, m.group(0), count=1) + inner[m.end():]
        body = body[:s] + newtag + "\n" + ind + "  " + head + body_inner + body[cs:]
        log.append("列表卡→面板")
        break

    # ---- D. 页头 ----
    cm = re.search(r'<div\b[^>]*class="[^"]*\bpv2\b[^"]*"[^>]*>', body)
    if not cm:
        return f"{path}: 找不到 pv2 容器，跳过", False
    lookahead = body[cm.end():cm.end() + 1800]
    has_title = bool(
        re.search(r"<h1\b", lookahead, re.I)
        or re.search(r'class="[^"]*\b(page-header|page-toolbar|hero)\b', lookahead)
    )
    if not has_title:
        cind = line_indent(body, cm.start())
        m2 = re.search(r"\n([ \t]*)<", body[cm.end():])
        if m2:
            cind = m2.group(1)          # 与容器内首个元素对齐
        # 标题沿用模板自己的 header(...) 实参：不少页面用字面量，${pageTitle} 在这些页里是空的
        hd = re.search(r"layout\s*::\s*header\((.*?)\)\s*\}", body[:cm.start()], re.S)
        expr = hd.group(1).strip() if hd else "${pageTitle}"
        head = (
            "\n" + cind + '<div class="pv2-head">\n'
            + cind + '  <div class="pv2-head-titles">\n'
            + cind + '    <h1 class="pv2-title" th:text="' + expr + '">页面</h1>\n'
            + cind + "  </div>\n"
            + cind + "</div>\n"
        )
        body = body[:cm.end()] + head + body[cm.end():]
        log.append("插入页头")
    else:
        log.append("页面自带页头（不插 pv2-head）")

    if dry:
        return f"{path}: [dry] " + "、".join(log), False
    open(path, "w", encoding="utf-8-sig", newline="").write(body.replace("\n", cr + "\n") if cr else body)
    return f"{path}: " + "、".join(log), True


if __name__ == "__main__":
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    dry = "--dry" in sys.argv
    for p in args:
        msg, _ = upgrade(p, dry)
        print(msg)
