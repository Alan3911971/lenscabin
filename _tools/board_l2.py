import json

p = "task_board.lenscabin.json"
raw = json.load(open(p, encoding="utf-8"))
d = raw["tasks"] if isinstance(raw, dict) and "tasks" in raw else raw

tid = "LC-UI-L2-1023"
NOTE = "19:01 开始编译 mod-merchant+mod-admin（L2 第三批：48 表单页 + SaaS 142 页补 layout-v2.css）"

found = False
for t in d:
    if t.get("id") == tid:
        t["status"] = "running"
        t.setdefault("notes", []).append(NOTE)
        found = True
        break

if not found:
    d.append({
        "id": tid,
        "title": "后台 314 页 L2 版式重排（列表/表单/看板三级落地）",
        "status": "running",
        "owner": "WorkBuddy",
        "notes": [
            "L1: layout-v2.css :has() 重解释 Bootstrap 网格（283 页零 DOM 风险）",
            "L2 第一批 orders.html 手工样板 + AI 22 页 token 化 1139 处",
            "L2 第二批 123 页（KPI→pv2-stats / form 卡→筛选面板 / table 卡→列表面板）提交 2097fe5",
            "L2 第三批 48 表单页（pv2-form 1240 / pv2-formfoot 吸附）+ 修 SaaS 142 页漏引 layout-v2.css 提交 ad68c69",
            NOTE,
        ],
    })

json.dump(raw, open(p, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print("saved, tasks =", len(d), "| updated" if found else "| appended")
