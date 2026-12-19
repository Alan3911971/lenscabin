import json

p = "task_board.lenscabin.json"
raw = json.load(open(p, encoding="utf-8"))
d = raw["tasks"] if isinstance(raw, dict) and "tasks" in raw else raw

tid = "LC-UI-L2-1023"
notes = [
    "已部署 2026-10-23 19:26（备份 20261023-192646），19:48 补一次 admin（修 product-form 空表达式）",
    "类清单 merchant 232/232、admin 187/187 零丢失；提交 1a071ff，GitHub+NAS 双推",
    "验收（规矩156三段）：109 商户路由+73 SaaS 路由逐页 200 且 100% 含 layout-v2.css；"
    "两个 CSS 均 200/19355B 与 jar 一致；浏览器 computedStyle：SaaS .pv2-form=1240px、.pv2-formfoot=flex、昼夜配色正确、console 0 错",
    "自引入缺陷已修：product-form 的 pv2-title th:text=\"\"（空表达式整页 500）",
    "既有 500 未修（待用户决定）：admin/store-quota、quota-model、store/tryon-dashboard、"
    "store/frames/form|list（SpEL）；admin/store/content-form、store/promotion-form（th:action 缺 }）；"
    "merchant/quota/store-pricing|store-purchases（引用不存在的 layout :: layout 片段）；"
    "admin/product-form 约 30 处空 th:*（半成品页）",
]

for t in d:
    if t.get("id") == tid:
        t["status"] = "done"
        t["notes"] = notes
        break
else:
    d.append({"id": tid, "title": "后台 314 页 L2 版式重排", "status": "done",
              "owner": "WorkBuddy", "notes": notes})

json.dump(raw, open(p, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print("board updated")
