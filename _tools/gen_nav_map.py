"""把交接文档 §4.4 的「屏 → 物理页」归属固化成 _app_v2/_nav_map.json，并与原型实际屏 id 对账。

为什么需要这个文件：
  §4.4 是一张 Markdown 表格，人读得懂，但迁移页面时没有任何东西能校验
  「这一屏到底归哪一页」「有没有哪屏被漏掉」。64 屏靠人盯表格必然会漏
  （本次第一跑就发现 s-mktflow 没被归入任何一页）。
  固化后：迁移脚本、页面骨架、验收清单一律读这一份，单一真源。

用法：
  python _tools/gen_nav_map.py          # 生成并打印对账结果（有差异时退出码 1）
  python _tools/gen_nav_map.py --write  # 确认无差异后写盘
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PREVIEW = ROOT / "_app_full_preview.html"
OUT = ROOT / "_app_v2" / "_nav_map.json"

# 归属依据：docs/App开发交接文档_v1.md §4.4 表格
TABS = [
    {"key": "login", "page": "login.html", "label": "登录", "screens": []},
    {"key": "home", "page": "home.html", "label": "工作台", "screens": [
        "home", "tryon", "members", "member", "order", "me",
        "staff", "sys", "publish", "scanx"]},
    {"key": "goods", "page": "goods.html", "label": "商品", "screens": [
        "goods", "scan", "erp", "aierp", "erpnew"]},
    {"key": "ai", "page": "ai.html", "label": "AI", "screens": [
        "aipick", "chat", "airoster", "aiconf", "agenttask", "monitor",
        "aimember", "wxagent", "wxwork", "ai", "techop"]},
    {"key": "orders", "page": "orders.html", "label": "单据", "screens": [
        "orders", "detail", "pipe", "pipenew", "pipeone", "gate"]},
    {"key": "biz", "page": "biz.html", "label": "经营", "screens": [
        "biz", "bizana", "mkt", "mktflow", "coupon", "seckill", "groupbuy",
        "discount", "pricezone", "mktc", "mktnew", "mktaudit", "mktpub",
        "mktbuy", "mktgap", "box", "boxdraw", "fin", "rec", "paylist",
        "bills", "cash", "revdetail", "revcust", "recdetail", "deco",
        "all", "charge"]},
    {"key": "c", "page": "c-*.html", "label": "C 端承接", "screens": [
        "cact", "cgroup", "corder", "cpaid"]},
]


def main():
    html = PREVIEW.read_text(encoding="utf-8")
    found = sorted(set(re.findall(r'id="s-([A-Za-z0-9_-]+)"', html)))

    declared = []
    dup = []
    for t in TABS:
        for s in t["screens"]:
            if s in declared:
                dup.append(s)
            declared.append(s)

    missing = [s for s in found if s not in declared]       # 原型有、映射没归
    extra = [s for s in declared if s not in found]         # 映射有、原型没有
    declared_set = set(declared)
    covered = [s for s in found if s in declared_set]

    print("原型屏数: %d" % len(found))
    print("映射屏数: %d（去重后 %d）" % (len(declared), len(declared_set)))
    print("重复归属: %s" % ("无" if not dup else dup))
    print("原型有但未归属: %s" % ("无" if not missing else missing))
    print("映射有但原型没有: %s" % ("无" if not extra else extra))
    print("覆盖率: %d/%d" % (len(covered), len(found)))

    if dup or missing or extra:
        return 1

    by_screen = {}
    for t in TABS:
        for s in t["screens"]:
            by_screen["s-" + s] = {"page": t["page"], "tab": t["key"]}

    doc = {
        "version": 1,
        "note": "屏 → 物理页归属，依据 docs/App开发交接文档_v1.md §4.4；"
                "由 _tools/gen_nav_map.py 生成，改归属请改该脚本的 TABS 后重跑。",
        "source": "_app_full_preview.html",
        "tabs": TABS,
        "screens": dict(sorted(by_screen.items())),
    }

    if "--write" in sys.argv:
        OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1) + "\n",
                       encoding="utf-8", newline="\n")
        print("已写入 %s" % OUT)
    else:
        print("（未写盘，加 --write 落盘）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
