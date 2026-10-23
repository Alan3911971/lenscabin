#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
L2 表单页升级器
------------------------------------------------------------
表单页与列表页结构不同（没有 KPI 带、没有表格），能通用化的只有三件事：

  A. 页头 pv2-head —— 页面自带标题（<h1> / .page-header / .page-toolbar / .form-kpi /
     .page-head / .hero）时跳过，避免双标题
  B. 容器加 pv2-form —— 表单页正文最大宽收到 1240px，字段不会被拉到 2000px 宽
  C. 提交行加 pv2-formfoot —— 长表单保存/返回按钮吸附底部，不用滚到底才看见

红线：只加类名与插入节点，不动 name/id/th:*；modal 里的表单不加吸附条。
用法： python _tools/l2_form.py <file> [...]   （--dry 只报告）
"""
import re
import sys

TAG_RE = re.compile(r"<div\b[^>]*>|</div>", re.I)
TITLE_HINT = re.compile(r'class="[^"]*\b(page-header|page-toolbar|form-kpi|page-head|hero)\b')


def match_close(src, open_end):
    depth = 1
    for m in TAG_RE.finditer(src, open_end):
        if m.group(0).lower().startswith("</"):
            depth -= 1
            if depth == 0:
                return m.start()
        else:
            depth += 1
    raise ValueError("unbalanced")


def line_indent(src, pos):
    ls = src.rfind("\n", 0, pos) + 1
    return re.match(r"[ \t]*", src[ls:pos]).group(0)


def upgrade(path, dry=False):
    src = open(path, encoding="utf-8-sig", newline="").read()
    cr = "\r" if "\r\n" in src else ""
    body = src.replace("\r\n", "\n")
    log = []

    cm = re.search(r'<div\b[^>]*class="[^"]*\bpv2\b[^"]*"[^>]*>', body)
    if not cm:
        return f"{path}: 无 pv2 容器，跳过", False

    # ---- B. 容器加 pv2-form ----
    tag = cm.group(0)
    if "pv2-form" not in tag:
        newtag = re.sub(r'class="([^"]*)"', lambda m: f'class="{m.group(1)} pv2-form"', tag, count=1)
        body = body[:cm.start()] + newtag + body[cm.end():]
        log.append("表单宽度收敛")

    # ---- C. 提交行吸附 ----
    if "pv2-formfoot" not in body:
        hits = [m.start() for m in re.finditer(r'type="submit"', body)]
        if hits:
            pos = hits[-1]
            # 向上找最近的、直接挂在 <form> 下的 div
            starts = [(m.start(), m.end()) for m in re.finditer(r"<div\b[^>]*>", body[:pos])]
            row = None
            for (s, e) in reversed(starts):
                try:
                    c = match_close(body, e)
                except ValueError:
                    continue
                if c > pos:                      # 这个 div 包住了按钮
                    seg_between = body[s:e]
                    if "modal" in seg_between.lower():
                        break
                    row = (s, e, c)
                else:
                    break
            if row:
                s, e, c = row
                seg_before = body[max(0, s - 3000):s]
                if "modal" not in seg_before[-1500:].lower() and 'class="modal' not in seg_before:
                    newtag = re.sub(r'class="([^"]*)"', lambda m: f'class="{m.group(1)} pv2-formfoot"', body[s:e], count=1)
                    body = body[:s] + newtag + body[e:]
                    log.append("提交条吸附")
            else:
                # 裸按钮：整行包一层 pv2-formfoot（成对插入，div 配平不变）
                bpos = body.rfind("<button", 0, pos)
                bend = body.find("</button>", pos)
                if bpos >= 0 and bend > 0 and "modal" not in body[max(0, bpos - 1500):bpos].lower():
                    ls = body.rfind("\n", 0, bpos) + 1
                    le = body.find("\n", bend)
                    le = len(body) if le < 0 else le
                    ind = re.match(r"[ \t]*", body[ls:bpos]).group(0)
                    line = body[ls:le]
                    body = body[:ls] + ind + '<div class="pv2-formfoot">' + line.strip() + "\n" + ind + "</div>" + body[le:]
                    log.append("提交条吸附（新增操作条）")

    # ---- A. 页头 ----
    cm2 = re.search(r'<div\b[^>]*class="[^"]*\bpv2\b[^"]*"[^>]*>', body)
    look = body[cm2.end():cm2.end() + 1800]
    if "pv2-head" in body:
        log.append("已有页头")
    elif re.search(r"<h1\b", look, re.I) or TITLE_HINT.search(look):
        log.append("自带页头（不插）")
    else:
        ind = line_indent(body, cm2.start())
        m2 = re.search(r"\n([ \t]*)<", body[cm2.end():])
        if m2:
            ind = m2.group(1)
        hd = re.search(r"layout\s*::\s*header\((.*?)\)\s*\}", body[:cm2.start()], re.S)
        expr = hd.group(1).strip() if hd else "${pageTitle}"
        head = (
            "\n" + ind + '<div class="pv2-head">\n'
            + ind + '  <div class="pv2-head-titles">\n'
            + ind + '    <h1 class="pv2-title" th:text="' + expr + '">页面</h1>\n'
            + ind + "  </div>\n"
            + ind + "</div>\n"
        )
        body = body[:cm2.end()] + head + body[cm2.end():]
        log.append("插入页头")

    if not log:
        return f"{path}: 无需改动", False
    if dry:
        return f"{path}: [dry] " + "、".join(log), False
    open(path, "w", encoding="utf-8-sig", newline="").write(body.replace("\n", cr + "\n") if cr else body)
    return f"{path}: " + "、".join(log), True


if __name__ == "__main__":
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    dry = "--dry" in sys.argv
    for p in args:
        print(upgrade(p, dry)[0])
