import json
from pathlib import Path

ROOT = Path(r"Y:/")
P = ROOT / "task_board.lenscabin.json"
STAMP = "2027-01-02 16:55"

d = json.loads(P.read_text(encoding="utf-8"))
by_id = {x["id"]: x for x in d["tasks"]}

# 1) 加工台最后 5% 收口
t = by_id.get("LC-APP-PROC-FACTORY-1201")
if t:
    t["status"] = "done"
    t["progress"] = "100"
    t["updated"] = STAMP
    t["next"] = "无（备料拍照已按最小方案上线；生产 jar 24292998… / DEPLOY_TS=20270102-165042）"
    t["summary"] = (t.get("summary", "") +
        " | 2027-01-02 16:55 用户「全部做完」授权后按最小方案上线：lc_spectacle_order 仅加 prep_photo_url VARCHAR(255) NULL；"
        "App 加工台「拍备料照」复用 AppApi.aiUploadImage 随 SENT 提交，后端校验 /merchant/ai-files/ 相对路径并拦截 ..；"
        "工厂作业台 toRows 下发 + bench.html 卡片缩略图（点图看大图）。契约 PrepPhotoFlowTest 4 条，全量单测 863 项 0 失败。")
    t.setdefault("evidence", []).insert(0,
        "[2027-01-02 16:55] DDL _ops/sql/change-20270102-04-prep-photo-url.sql 已执行；"
        "jar 24292998… DEPLOY_TS=20270102-165042，active/NRestarts=0；"
        "生产 App 加工台实图 _demo_prep_app.png 可见 19 组「拍备料照 + 派单送厂」，overflow=0，PAGE_ERRORS=[]。")

add = [
    {
        "id": "LC-LEGACY-DOCS-CLOSE-0102",
        "title": "历史测试/草稿单作废与零差异盘点关单 + #150/#151 收口",
        "status": "done", "priority": "P2", "owner": "workbuddy-agent",
        "created_at": STAMP, "updated": STAMP, "progress": "100",
        "tags": ["历史单据", "库存不变", "用户授权", "2027-01-02"],
        "summary": "用户「全部做完」授权后，按 _ops/sql/change-20270102-03-legacy-docs-close.sql 单事务执行：入库 #1/#2/#4 → CANCELLED（3 张，从未入账，避免凭空加 2615 件）；盘点 #1/#2 → COMPLETED（2 张，diff=0 不改账面）；订单 #150/#151 双表 → CANCELLED（各 ¥562，库存流水 #31~#38 净归零）。库存流水 sum(quantity) 前后恒为 -2，账面库存零变化。",
        "next": "无（PENDING_INBOUND=0、UNFINISHED_STOCKTAKE=0、PENDING_150_151=0）",
        "evidence": [
            "生产全库备份 /opt/lenscabin/backup/db/db-lenscabin_com-20270102_161459.sql.gz（1,970,086B）",
            "门禁 APPROVED=1 CHANGE_TYPE=db FAIL=0 / WARN×2；_ops/close_legacy_docs_20270102.py 验收 INV_LOG_SUM_BEFORE=AFTER=-2",
            "生产实图 _demo_inbound_closed.png：待审核 0、已取消 3",
        ],
    },
    {
        "id": "LC-APK-V1014-PUBLISH-0102",
        "title": "v1.0.14 APK 上传 /apk/ 与版本清单发布",
        "status": "done", "priority": "P2", "owner": "workbuddy-agent",
        "created_at": STAMP, "updated": STAMP, "progress": "100",
        "tags": ["APK", "v1.0.14", "用户授权", "2027-01-02"],
        "summary": "按用户书面授权的本机签名基准（5f376c99…0864b3）将 Y:/试镜舱店员端-v1.0.14.apk（md5 9d18ef913c336439c74438057485fb6c，versionCode 15 / versionName 1.0.14）上传生产 /apk/lenscabin-storeapp-1.0.14.apk，并更新 storeapp-version.json（含下拉刷新修复与「签名不同须卸载旧版」提示）。备份旧版本清单与 1.0.13 包。",
        "next": "无（下载链接 https://lenscabin.com/apk/lenscabin-storeapp-1.0.14.apk 已 HTTP 200 可达；小程序提审属微信后台外部动作，需用户本人操作）",
        "evidence": [
            "生产 md5 9d18ef913c336439c74438057485fb6c 与本地逐位一致；HTTP /apk/lenscabin-storeapp-1.0.14.apk=200 468356B、/apk/storeapp-version.json=200",
        ],
    },
]
for item in add:
    if item["id"] not in by_id:
        d["tasks"].append(item)

d["updated_at"] = STAMP
P.write_text(json.dumps(d, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print("TOTAL", len(d["tasks"]))
