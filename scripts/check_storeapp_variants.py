"""静态真值：从 storeapp 真源副本提取 EXTRA 参数变体全集（只读，不联网）。

用途：给 audit_extra_variants.py 的实测分母提供可复跑的静态对照，
      并列出「主理人清单未覆盖」的 data-* 属性，作为诚实边界。

输入：_tmp_app_audit_1112/storeapp/{screens.js,page-biz.js,*.html}
输出：_tmp_app_audit_1112/variants-truth.json
运行：python scripts/check_storeapp_variants.py
"""
import json
import re
import pathlib
import collections

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / "_tmp_app_audit_1112" / "storeapp"
OUT = ROOT / "_tmp_app_audit_1112" / "variants-truth.json"

PAGES = ["home.html", "goods.html", "orders.html", "biz.html", "ai.html"]

# 主理人下发的待覆盖清单（分母）
REQUESTED = {
    "home.html": {
        "seg": ["process", "ship", "refund"], "ertab": ["in"], "tab": ["multi"],
        "cust": ["王女士"], "sft": ["staff", "role"], "syt": ["quota", "dict", "param", "log"],
    },
    "biz.html": {
        "zt": ["members", "settle", "fission", "withdraw", "pay"],
        "tab": ["multi", "first", "wx"], "mktt": ["coupon:rec", "groupbuy:mgr"],
        "seg": ["order", "process", "comment", "refund"], "bnat": ["guide"],
        "ertab": ["in", "out", "stock"], "sft": ["role"], "syt": ["dict", "param", "log"],
    },
    "ai.html": {"tab": ["wx"]},
}


def main():
    screens_js = (SRC / "screens.js").read_text(encoding="utf-8", errors="replace")
    nav = json.loads(re.search(r"var NAV_SCREENS\s*=\s*(\{.*?\});", screens_js, re.S).group(1))
    extra = json.loads(re.search(r"var EXTRA\s*=\s*(\[.*?\]);", screens_js, re.S).group(1))
    extra_keys = [a[5:] for a in extra]  # 去掉 data- 前缀

    biz_js = (SRC / "page-biz.js").read_text(encoding="utf-8", errors="replace")

    def keys(name):
        m = re.search(r"var " + name + r"\s*=\s*\{(.*?)\};", biz_js, re.S)
        return sorted(set(re.findall(r"(\w+)\s*:\s*1", m.group(1)))) if m else []

    # 每个 (页, 参数, 值) 的记录
    cells = collections.defaultdict(lambda: {"elements": 0, "gos": set(), "screens": set(),
                                            "has_go": 0, "no_go": 0})
    private = collections.defaultdict(lambda: collections.defaultdict(set))

    for page in PAGES:
        text = (SRC / page).read_text(encoding="utf-8", errors="replace")
        # 记录每个标签起点之前最近出现的 id="s-xxx"，用于推断所属屏
        screen_at = []
        for m in re.finditer(r'\bid="(s-[A-Za-z0-9_-]+)"', text):
            screen_at.append((m.start(), m.group(1)))

        def screen_of(pos):
            cur = ""
            for start, sid in screen_at:
                if start > pos:
                    break
                cur = sid
            return cur

        for m in re.finditer(r"<([a-zA-Z0-9]+)\b([^>]*?)/?>", text):
            attrs = m.group(2)
            go = re.search(r'\bdata-go="([^"]*)"', attrs)
            go = go.group(1) if go else ""
            hit = {}
            for k in extra_keys:
                v = re.search(r"\bdata-" + k + r'="([^"]*)"', attrs)
                if v:
                    hit[k] = v.group(1)
            # 屏内私有 data-*（不在 screens.js EXTRA 里，不参与路由）
            for k, v in re.findall(r'\b(data-[a-z]+)="([^"]*)"', attrs):
                if k[5:] not in extra_keys and k not in ("data-go", "data-pending", "data-back"):
                    private[page][k].add(v)
            if not hit:
                continue
            scr = screen_of(m.start())
            for k, v in hit.items():
                c = cells[(page, k, v)]
                c["elements"] += 1
                if go:
                    c["gos"].add(go)
                    c["has_go"] += 1
                else:
                    c["no_go"] += 1
                if scr:
                    c["screens"].add(scr)

    rows = []
    for (page, k, v), c in sorted(cells.items()):
        rows.append({
            "page": page, "param": k, "value": v, "elements": c["elements"],
            "gos": sorted(c["gos"]), "screens": sorted(c["screens"]),
            "has_go": c["has_go"], "no_go": c["no_go"],
            "requested": v in REQUESTED.get(page, {}).get(k, []),
        })

    # 清单交叉核对
    cross = []
    for page, d in REQUESTED.items():
        for k, vals in d.items():
            have = {r["value"] for r in rows if r["page"] == page and r["param"] == k}
            cross.append({
                "page": page, "param": k,
                "requested": sorted(vals), "in_source": sorted(have),
                "missing_in_source": sorted(set(vals) - have),
                "extra_in_source": sorted(have - set(vals)),
            })

    # 未列入清单的 EXTRA 属性（诚实边界）
    not_requested = collections.defaultdict(lambda: collections.defaultdict(set))
    for r in rows:
        if not r["requested"]:
            not_requested[r["page"]][r["param"]].add(r["value"])

    result = {
        "evidence": "static",  # 静态推断，非运行时实测
        "source": str(SRC),
        "nav_screens_registered": len(nav),
        "extra_attrs": extra,
        "ready": keys("READY"), "batch3": keys("BATCH3"),
        "variant_total": len(rows),
        "requested_total": sum(len(v) for d in REQUESTED.values() for v in d.values()),
        "by_page": {p: sum(1 for r in rows if r["page"] == p) for p in PAGES},
        "by_param": dict(collections.Counter(r["param"] for r in rows)),
        "cross_check": cross,
        "not_requested": {p: {k: sorted(v) for k, v in d.items()}
                          for p, d in not_requested.items()},
        "private_data_attrs": {p: {k: sorted(v) for k, v in d.items()}
                               for p, d in private.items()},
        "rows": rows,
    }
    OUT.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print("variant_total=%d requested_total=%d" % (result["variant_total"], result["requested_total"]))
    print("by_page=%s" % result["by_page"])
    print("by_param=%s" % result["by_param"])
    for c in cross:
        flag = ""
        if c["missing_in_source"] or c["extra_in_source"]:
            flag = "  <-- DIFF"
        print("  %-11s %-6s req=%d src=%d%s" % (c["page"], c["param"], len(c["requested"]),
                                                len(c["in_source"]), flag))
    print("not_requested=%s" % json.dumps(result["not_requested"], ensure_ascii=False))
    print("private_data_attrs=%s" % json.dumps(result["private_data_attrs"], ensure_ascii=False))
    print("WROTE %s" % OUT)


if __name__ == "__main__":
    main()
