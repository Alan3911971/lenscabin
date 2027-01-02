# -*- coding: utf-8 -*-
"""2027-01-02 任务板：补记备料拍照只读调研与最小改动方案、历史单据逐单核对清单。

纯只读核对结论固化，不改生产数据 / DDL；写回后须重跑 _tools/gen_task_board_md.py（规矩 161）。
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BOARD = ROOT / "task_board.lenscabin.json"
STAMP = "2027-01-02 15:40"

d = json.loads(BOARD.read_text(encoding="utf-8"))
tasks = d["tasks"]
by_id = {t["id"]: t for t in tasks}

# 1) 加工台：把「备料拍照」从模糊 DDL 需求收敛成可一键拍板的最小方案
proc = by_id["LC-APP-PROC-FACTORY-1201"]
proc["updated"] = STAMP
proc["next"] = (
    "备料拍照最小方案（只读调研已出，待用户拍板，未动 DDL）：① lc_spectacle_order 加一列 "
    "prep_photo_url VARCHAR(255) NULL；② 门店送厂时复用已有 App POST /merchant/api/app/ai/upload "
    "上传照片拿 /merchant/ai-files/... 相对地址，随 processing.status='SENT' 写入该列（PC 加工台送厂同样带参）；"
    "③ 工厂端 FactoryPortalController /bench 行 map 下发 prepPhotoUrl，bench.html 卡片加缩略图。"
    "理由：lc_spectacle_order 现无照片列，工厂自建加工单的 lc_proc_factory_job.ocr_image_url 只服务于 "
    "FactoryJobController /ocr/upload 的拍照识别、不随门店订单流转；/merchant/ai-files/** 静态映射与鉴权白名单已就绪，"
    "无需新建表/上传目录/静态映射。拍什么、是否强制、是否随加工单流转到已交件仍需用户确认。"
)
proc.setdefault("notes", []).insert(0, {
    "at": STAMP,
    "by": "workbuddy-agent",
    "msg": (
        "只读调研备料拍照：生产 lc_spectacle_order 无 image/photo/pic 列（仅 picked_up_* 子串命中）；"
        "lc_proc_factory_job 有 ocr_image_url/ocr_text 但仅工厂自建加工单使用；"
        "FactoryJobController /ocr/upload 与 MerchantAppAiController /ai/upload 落同一 /opt/lenscabin/uploads/ai 根目录，"
        "MerchantWebConfig 已放行 /merchant/ai-files/**；FactoryPortalController.bench 卡片无照片预览。"
        "已收敛为单列 + 复用上传 + 工厂卡片缩略图的最小方案，未动任何生产代码/DDL。"
    ),
})

# 2) 本轮只读核对清单作为 done 条目入账，便于跨会话检索
item = dict(
    id="LC-LEGACY-DOC-READONLY-AUDIT-0102",
    title="历史单据与旧订单只读逐单核对清单 + 备料拍照最小改动方案（不动库存/DDL）",
    status="done", priority="P2", owner="workbuddy-agent",
    created_at="2027-01-02 15:40", updated=STAMP, progress="100",
    tags=["只读核对", "历史单据", "备料拍照", "决策材料", "2027-01-02"],
    summary=(
        "生产只读核对：入库单 3 张 PENDING（#1/#2 为 2026-09-13「测试供应商」各 13 品×100=1300 件，"
        "#4 为 2026-11-15 文本解析草稿 15 件），三单均无 lc_store_inventory_log 流水、从未入账；"
        "盘点单 2 张未完成（#1 DRAFT、#2 IN_PROGRESS，均商品 12 systemQty=160 / actualQty=160 / diff=0）；"
        "订单 #150/#151 为 2026-12-30 22:29 两张 PENDING 单，各 ¥562.00，单号 GO202612302229462162 / GO202612302229465966。"
        "建议默认：3 张入库测试单作废不确认（确认会凭空加 2615 件）；2 张盘点零差异可关单；"
        "#150/#151 待用户决定收款或作废。同期输出备料拍照最小方案（单列 + 复用上传 + 工厂卡片缩略图）。"
    ),
    next="无（均待用户拍板；本轮只读，未改库存、未动 DDL、未改生产）",
    evidence=[
        "生产 SQL 实证：lc_inbound_order PENDING #1/#2/#4 的 items_json 与 total_amount；"
        "lc_store_inventory_log 共 16 条，remark 命中三张 RK 单号 0 条",
        "生产 SQL 实证：lc_stocktake #1 DRAFT / #2 IN_PROGRESS 均 diff=0；"
        "lc_spectacle_order #150 GO202612302229462162 / #151 GO202612302229465966 均 PENDING / 562.00",
        "源码实证：lc_spectacle_order 无照片列；lc_proc_factory_job.ocr_image_url 仅工厂自建单；"
        "MerchantWebConfig /merchant/ai-files/** 已放行；FactoryPortalController.bench 卡片无照片字段",
    ],
)
if item["id"] not in by_id:
    tasks.append(item)
d["updated_at"] = STAMP
BOARD.write_text(json.dumps(d, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print("BOARD_OK total=", len(tasks), "undone=", sum(1 for t in tasks if t["status"] != "done"))
