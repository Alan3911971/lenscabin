#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成浏览器可看的「发版门禁 3e 存量失效单测清单」。

数据来源（只读，不跑 Maven、不改任何测试代码）：
  - scripts/test-baseline.txt                  已登记的 65 条基线失败
  - */target/surefire-reports/TEST-*.xml     上一轮 `mvn -B -fae test -DskipTests=false` 的真实报告

用法：python scripts/gen_test_baseline_report.py
产出：scripts/test-baseline-report.html
"""
from __future__ import annotations

import collections
import glob
import html
import pathlib
import xml.etree.ElementTree as ET
from datetime import datetime

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASELINE = ROOT / "scripts" / "test-baseline.txt"
OUT = ROOT / "scripts" / "test-baseline-report.html"

CAT = {
    "A": ("路由 404", "MockMvc 期望 200 / 3xx，实得 404。测试 URL 与 Controller 真实映射已漂移。"),
    "B": ("切片上下文", "@WebMvcTest / ApplicationContext 加载失败，缺 entityManagerFactory 等 Bean。"),
    "C": ("断言过时", "实现早已改（token 32→16），断言未跟。"),
    "D": ("待定位", "未匹配到已知模式，需要人工看堆栈。"),
    "UNKNOWN": ("报告缺失", "本次 surefire 报告中未找到该用例，可能是报告过期或被清理。"),
}

BATCH = [
    ("批次 1", "C", "1 条 · 零业务风险", "只改断言期望值（32→16），不动任何生产代码；改完立刻从 test-baseline.txt 删这一行，棘轮收紧一格。", "先修"),
    ("批次 2", "A", "53 条 · 需逐个核对路由", "禁止把期望值改成 404 来「修好」测试——那等于让测试接受接口不存在。正确做法是先比对每个 Controller 的 @RequestMapping 与测试里的 URL，确认是路径变更还是接口真缺，再统一改测试 URL 或补接口。", "主体"),
    ("批次 3", "B", "11 条 · 上下文成本高", "@WebMvcTest 切片缺 Bean。需补 @MockBean 或改 @SpringBootTest，容易牵连同一模块内其它用例，放最后单独一批验。", "最后"),
]

CSS = """
*{box-sizing:border-box;margin:0;padding:0}
body{font-family:-apple-system,BlinkMacSystemFont,'Segoe UI','Noto Sans SC','Microsoft YaHei',sans-serif;
     background:#f8f7f5;color:#1a1a1a;line-height:1.65;padding:32px 20px 64px}
.wrap{max-width:1080px;margin:0 auto}
header{margin-bottom:26px}
h1{font-size:24px;font-weight:700;letter-spacing:-.3px}
.sub{font-size:13px;color:#6b6b6b;margin-top:6px}
h2{font-size:16px;font-weight:700;margin:30px 0 12px;padding-left:10px;border-left:3px solid #1a1a1a}
.cards{display:grid;grid-template-columns:repeat(4,1fr);gap:12px;margin-top:18px}
.card{background:#fff;border:1px solid #e5e5e5;border-radius:12px;padding:16px 18px}
.card .n{font-size:26px;font-weight:700;line-height:1.2}
.card .l{font-size:12px;color:#6b6b6b;margin-top:4px}
.catgrid{display:grid;grid-template-columns:repeat(3,1fr);gap:12px}
.catcard{background:#fff;border:1px solid #e5e5e5;border-radius:12px;padding:16px 18px}
.catcard .top{display:flex;align-items:baseline;gap:8px}
.catcard .badge{font-size:11px;font-weight:700;border-radius:5px;padding:2px 7px;color:#fff}
.catcard .cnt{font-size:20px;font-weight:700}
.catcard .name{font-size:13px;font-weight:600;margin-top:6px}
.catcard .desc{font-size:12px;color:#6b6b6b;margin-top:6px;line-height:1.6}
.batch{background:#fff;border:1px solid #e5e5e5;border-radius:12px;padding:16px 18px;margin-bottom:10px}
.batch .h{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.batch .t{font-size:14px;font-weight:700}
.batch .meta{font-size:12px;color:#6b6b6b}
.pill{font-size:11px;border-radius:20px;padding:2px 10px;border:1px solid #d8d8d4;color:#444}
.pill.first{background:#1a1a1a;color:#fff;border-color:#1a1a1a}
.batch p{font-size:12.5px;color:#444;margin-top:9px;line-height:1.75}
.group{background:#fff;border:1px solid #e5e5e5;border-radius:12px;margin-bottom:12px;overflow:hidden}
.group>h3{font-size:13px;font-weight:700;padding:12px 16px;background:#faf9f7;border-bottom:1px solid #e5e5e5;
          display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.mod{font-size:11px;font-weight:600;color:#6b6b6b;border:1px solid #ddd;border-radius:4px;padding:1px 6px}
.gcount{font-size:11px;color:#9a9a9a;font-weight:400}
table{width:100%;border-collapse:collapse;font-size:12.5px}
td{padding:9px 16px;border-top:1px solid #f0efec;vertical-align:top}
tr:first-child td{border-top:none}
td.m{width:42%}
td.k{width:44px}
td.c{width:118px}
code{font-family:'SFMono-Regular',Consolas,monospace;font-size:12px;word-break:break-all}
.tag{font-size:10px;font-weight:700;border-radius:4px;padding:1px 5px;color:#fff;background:#b3322a}
.tag.E{background:#b7791f}
.cat{font-size:11px;border-radius:4px;padding:1px 6px;background:#f0f0ee;color:#444;white-space:nowrap}
.cat.A{background:#fbe9e7;color:#a12b22}
.cat.B{background:#fff3e0;color:#8a5a00}
.cat.C{background:#e8f0fb;color:#1f4e93}
details summary{cursor:pointer;color:#6b6b6b;font-size:12px;outline:none}
details pre{white-space:pre-wrap;word-break:break-all;background:#faf9f7;border:1px solid #eee;
            border-radius:6px;padding:10px;margin-top:8px;font-size:11px;color:#444;max-height:260px;overflow:auto}
.rules{background:#fff;border:1px solid #e5e5e5;border-radius:12px;padding:16px 20px}
.rules li{font-size:12.5px;color:#444;margin:7px 0 7px 18px;line-height:1.7}
.rules code{background:#f0f0ee;padding:1px 5px;border-radius:4px}
footer{margin-top:26px;font-size:11.5px;color:#9a9a9a;text-align:center}
@media(max-width:760px){.cards,.catgrid{grid-template-columns:repeat(2,1fr)}td.m{width:auto}}
"""


def load_baseline():
    ids = []
    for line in BASELINE.read_text(encoding="utf-8").splitlines():
        s = line.strip()
        if not s or s.startswith("#") or s.startswith("---"):
            continue
        ids.append(s)
    return ids


def load_failures():
    out = {}
    for p in glob.glob(str(ROOT / "*/target/surefire-reports/TEST-*.xml")):
        try:
            root = ET.parse(p).getroot()
        except ET.ParseError:
            continue
        for tc in root.iter("testcase"):
            node = tc.find("failure")
            kind = "F"
            if node is None:
                node = tc.find("error")
                kind = "E"
            if node is None:
                continue
            key = (tc.get("classname") or "") + "#" + (tc.get("name") or "")
            raw = (node.get("message") or "").strip()
            out[key] = {
                "kind": kind,
                "type": node.get("type") or "",
                "message": raw.splitlines()[0][:220] if raw else "(无 message)",
                "full": raw[:1200],
                "report": pathlib.Path(p).name,
            }
    return out


def classify(f):
    if not f:
        return "UNKNOWN"
    m = (f["message"] + " " + f["type"]).lower()
    if "404" in m:
        return "A"
    if "applicationcontext" in m or "nosuchbeandefinition" in m or "entitymanagerfactory" in m:
        return "B"
    if "expected: <32>" in m or ("32" in m and "16" in m):
        return "C"
    return "D"


def module_of(cls):
    if ".api." in cls:
        return "mod-site-api"
    if ".admin." in cls:
        return "mod-admin"
    return "其它"


def main():
    ids = load_baseline()
    fails = load_failures()
    rows = []
    for key in ids:
        cls, _, method = key.partition("#")
        f = fails.get(key)
        rows.append({"key": key, "cls": cls, "method": method,
                     "cat": classify(f), "mod": module_of(cls), "f": f})

    cnt = collections.Counter(r["cat"] for r in rows)
    mods = collections.Counter(r["mod"] for r in rows)
    kinds = collections.Counter((r["f"] or {}).get("kind", "-") for r in rows)
    classes = len({r["cls"] for r in rows})
    now = datetime.now().strftime("%Y-%m-%d %H:%M")

    p = []
    p.append("<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"UTF-8\">")
    p.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1.0\">")
    p.append("<title>LensCabin 发版门禁 3e · 存量失效单测清单</title>")
    p.append("<style>" + CSS + "</style></head><body><div class=\"wrap\">")
    p.append("<header><h1>发版门禁 3e · 存量失效单测清单</h1>")
    p.append("<div class=\"sub\">LC-TEST-REPAIR-1111　|　生成 " + now +
             "　|　数据来自 scripts/test-baseline.txt 与 56 份 surefire 报告（2026-11-11 23:49–23:50 全量 <code>mvn -B -fae test -DskipTests=false</code>）</div></header>")

    p.append("<div class=\"cards\">")
    for n, label in [(len(rows), "已登记失败"), (str(kinds.get("F", 0)) + "F + " + str(kinds.get("E", 0)) + "E", "failure / error"),
                     (str(mods.get("mod-site-api", 0)) + " + " + str(mods.get("mod-admin", 0)), "site-api + admin"),
                     (classes, "涉及测试类")]:
        p.append("<div class=\"card\"><div class=\"n\">" + html.escape(str(n)) +
                 "</div><div class=\"l\">" + html.escape(label) + "</div></div>")
    p.append("</div>")

    p.append("<h2>根因分三类（真实失败消息归类，不是猜测）</h2><div class=\"catgrid\">")
    colors = {"A": "#b3322a", "B": "#b7791f", "C": "#1f4e93"}
    for c in ("A", "B", "C"):
        name, desc = CAT[c]
        p.append("<div class=\"catcard\"><div class=\"top\">" +
                 "<span class=\"badge\" style=\"background:" + colors[c] + "\">" + c + "</span>" +
                 "<span class=\"cnt\">" + str(cnt.get(c, 0)) + " 条</span></div>" +
                 "<div class=\"name\">" + name + "</div><div class=\"desc\">" + desc + "</div></div>")
    p.append("</div>")

    p.append("<h2>修复批次建议</h2>")
    for tag, cat, meta, desc, order in BATCH:
        first = " pill first" if order == "先修" else ""
        p.append("<div class=\"batch\"><div class=\"h\"><span class=\"t\">" + tag + " · 根因 " + cat +
                 "</span><span class=\"pill" + first + "\">" + order + "</span>" +
                 "<span class=\"meta\">" + meta + "</span></div><p>" + html.escape(desc) + "</p></div>")

    p.append("<h2>逐条明细（按测试类分组，点消息可展开原文）</h2>")
    groups = collections.OrderedDict()
    for r in sorted(rows, key=lambda x: (x["mod"], x["cls"], x["method"])):
        groups.setdefault((r["mod"], r["cls"]), []).append(r)
    for (mod, cls), items in groups.items():
        short = cls.split(".")[-1]
        p.append("<div class=\"group\"><h3>" + html.escape(short) +
                 "<span class=\"mod\">" + mod + "</span><span class=\"gcount\">" +
                 str(len(items)) + " 条 · " + html.escape(cls) + "</span></h3><table>")
        for r in items:
            f = r["f"] or {}
            tagcls = "" if f.get("kind") == "F" else " E"
            summary = html.escape(f.get("message", "报告中未找到该用例"))
            detail = html.escape(f.get("type", "") + "\n" + f.get("full", "") +
                                 "\n\n报告：" + f.get("report", "无"))
            p.append("<tr><td class=\"m\"><code>" + html.escape(r["method"]) + "</code></td>" +
                     "<td class=\"k\"><span class=\"tag" + tagcls + "\">" + html.escape(f.get("kind", "?")) + "</span></td>" +
                     "<td class=\"c\"><span class=\"cat " + r["cat"] + "\">" + r["cat"] + " " + CAT[r["cat"]][0] + "</span></td>" +
                     "<td><details><summary>" + summary + "</summary><pre>" + detail +
                     "</pre></details></td></tr>")
        p.append("</table></div>")

    p.append("<h2>操作纪律</h2><ul class=\"rules\">")
    for line in [
        "每修好一条，就从 <code>scripts/test-baseline.txt</code> 删除对应行，棘轮自动收紧一格，<b>不允许回退</b>。",
        "真值只认 <code>mvn -B -fae test -DskipTests=false</code>：默认 <code>mvn test</code> 在 site-api 失败后会把后面 4 个模块 SKIP，admin 的 44 条根本不跑，棘轮会漏报。",
        "门禁 <code>scripts/check-test-gate.py</code> 对「报告缺失 / 报告过期 / 检查器异常 / 出现基线外新失败」一律否决发版；本页只是配合材料，不参与判定。",
        "<b>本轮只生成本清单：未改任何测试代码、未跑编译、未动生产。</b>按项目铁律，编译部署需你明确授权。",
        "本页由 <code>scripts/gen_test_baseline_report.py</code> 生成；基线删行后重跑该脚本即可刷新。",
    ]:
        p.append("<li>" + line + "</li>")
    p.append("</ul>")
    p.append("<footer>LensCabin · 发版门禁 3e 棘轮基线 · 本页为只读配合材料</footer>")
    p.append("</div></body></html>")

    OUT.write_text("\n".join(p), encoding="utf-8")
    print("生成", OUT, OUT.stat().st_size, "B")
    print("用例", len(rows), "| 分类", dict(cnt), "| 模块", dict(mods), "| 测试类", classes)
    missing = [r["key"] for r in rows if not r["f"]]
    print("报告中未找到的用例数 =", len(missing))
    for k in missing[:10]:
        print("   ", k)
    assert len(rows) == 65, "基线条数不是 65，请核对 test-baseline.txt"
    assert not missing, "有用例在 surefire 报告里找不到，报告可能过期"


if __name__ == "__main__":
    main()
