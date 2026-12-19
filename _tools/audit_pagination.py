"""审计 mod-merchant 里所有 subList 假分页：每处属于哪个 handler、路由是否活跃、有没有内存统计耦合。

为什么需要：
  2026-11-09 改 App 侧假分页时，交接文档写着「后台还有 11 处 subList，属系统性技术债」。
  真要动手才发现不能批量改：
    ① 有的 handler 的 @GetMapping 已被注释掉（dead code），改它纯属浪费；
    ② 有的在同一批 list 上算今日/本周/本月统计，真分页必须同时把聚合改成 SQL，
       否则分页后统计只在当前页上算，会静默算错。
  所以先定性、再决定改哪些。本脚本只读不写。

用法：python _tools/audit_pagination.py [--json]
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "mod-merchant" / "src" / "main" / "java"

METHOD_RE = re.compile(r"^\s*(?:public|private|protected)\s+[\w<>,\[\]\.\s]+\s+(\w+)\s*\(")
MAPPING_RE = re.compile(r"^\s*(@(Get|Post|Put|Delete|Patch|Request)Mapping\b)")
COMMENTED_MAPPING_RE = re.compile(r"^\s*//\s*(@(Get|Post|Put|Delete|Patch|Request)Mapping\b)")
STATS_RE = re.compile(r"stream\(\)\s*\.\s*(filter|map|reduce|count)")
AGG_HINT_RE = re.compile(r"(total|Amount|Count|count|sum)\s*[=+]")


def analyse(path: Path):
    lines = path.read_text(encoding="utf-8", errors="replace").split("\n")
    out = []
    for i, ln in enumerate(lines):
        if "subList(" not in ln:
            continue
        # 向上找方法签名
        method = None
        method_line = None
        for j in range(i, max(-1, i - 120), -1):
            m = METHOD_RE.match(lines[j])
            if m and "subList" not in lines[j]:
                method = m.group(1)
                method_line = j
                break
        # 从方法签名再向上找最近一条 mapping（含被注释的）
        mapping = None
        mapping_commented = False
        for j in range(method_line if method_line is not None else i, max(-1, i - 200), -1):
            if COMMENTED_MAPPING_RE.match(lines[j]):
                mapping = lines[j].strip().lstrip("/").strip()
                mapping_commented = True
                break
            if MAPPING_RE.match(lines[j]):
                mapping = lines[j].strip()
                break
            # 遇到上一个方法签名说明越界了
            if j < (method_line or i) and METHOD_RE.match(lines[j]):
                break
        # 方法体内是否有流式统计
        body_end = i + 60
        body = "\n".join(lines[method_line or i: min(body_end, len(lines))])
        stats = sorted(set(re.findall(r"list\.stream\(\)\s*\.\s*\w+", body)))
        aggregates = sorted(set(re.findall(
            r"long\s+\w*[Cc]ount\s*=|BigDecimal\s+\w*[Aa]mount\s*=|\.reduce\(", body)))

        # subList 不一定是分页：Geo 里 subList(0, min(3,..)) 是用来拼展示文案的。
        # 可靠判据是「这个 handler 有没有 page/size 参数」——没有就没在分页。
        # 注意方法签名常常跨多行（参数一个个换行），必须拼到方法体起始的 { 为止，
        # 只读签名首行会把所有分页 handler 都误判成「非分页」。
        if method_line is None:
            sig = ""
        else:
            sig_lines = []
            for j in range(method_line, min(method_line + 25, len(lines))):
                sig_lines.append(lines[j])
                if "{" in lines[j]:
                    break
            sig = "\n".join(sig_lines)
        # page 参数有 int 也有 Integer（门店页用 Integer 以支持「不传=第1页」），两种都算。
        looks_paged = bool(re.search(r"\b(?:int|Integer)\s+page\b", sig)) \
            or bool(re.search(r"\b(?:int|Integer)\s+size\b", sig))

        out.append({
            "file": str(path.relative_to(ROOT)).replace("\\", "/"),
            "line": i + 1,
            "method": method,
            "mapping": mapping,
            "mapping_commented_out": mapping_commented,
            "looks_paged": looks_paged,
            "stats_on_list": stats,
            "aggregates": aggregates,
        })
    return out


def main():
    rows = []
    for p in sorted(SRC.rglob("*Controller.java")):
        rows.extend(analyse(p))

    active = [r for r in rows if r["mapping"] and not r["mapping_commented_out"]]
    dead = [r for r in rows if r["mapping_commented_out"]]
    unknown = [r for r in rows if not r["mapping"]]
    not_paging = [r for r in rows if not r["looks_paged"]]
    active = [r for r in active if r["looks_paged"]]
    dead = [r for r in dead if r["looks_paged"]]
    with_stats = [r for r in active if r["aggregates"]]

    print("subList 总数: %d（其中 %d 处不是分页，已排除）" % (len(rows), len(not_paging)))
    print("  活跃路由: %d" % len(active))
    print("  路由已注释(dead): %d" % len(dead))
    print("  未找到 mapping: %d" % len(unknown))
    print("  活跃且带内存统计(改真分页需同时改聚合): %d" % len(with_stats))
    print()
    for r in not_paging:
        print("  [非分页] %s:%d %s()  %s" % (r["file"].split("/")[-1], r["line"],
                                              r["method"], r["mapping"] or "—"))
    print()

    for label, group in (("ACTIVE+STATS", with_stats),
                         ("ACTIVE", [r for r in active if r not in with_stats]),
                         ("DEAD", dead),
                         ("UNKNOWN", unknown)):
        if not group:
            continue
        print("== %s ==" % label)
        for r in group:
            print("  %s:%d  %s()  %s" % (r["file"].split("/")[-1], r["line"],
                                          r["method"], r["mapping"] or "—"))
            if r["aggregates"]:
                print("      聚合: %s" % ", ".join(r["aggregates"]))
        print()

    if "--json" in sys.argv:
        print(json.dumps(rows, ensure_ascii=False, indent=1))
    return 0


if __name__ == "__main__":
    sys.exit(main())
