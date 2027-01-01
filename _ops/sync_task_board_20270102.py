# -*- coding: utf-8 -*-
"""2027-01-02 任务板收口：纠正加工台滞后（多厂选厂已上线）+ 补记 2027-01-01/02 完成项。

真源 task_board.lenscabin.json；写回后须重跑 _tools/gen_task_board_md.py 生成工作面板.md（规矩 161）。
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BOARD = ROOT / "task_board.lenscabin.json"
STAMP = "2027-01-02 00:50"

d = json.loads(BOARD.read_text(encoding="utf-8"))
tasks = d["tasks"]
by_id = {t["id"]: t for t in tasks}

# 1) 纠正 LC-APP-PROC-FACTORY-1201 滞后：门店多厂选厂已上线，仅剩备料拍照
proc = by_id["LC-APP-PROC-FACTORY-1201"]
proc["title"] = "加工台业务模型纠偏：本店自加工 → 加工厂作业台（前端语义、工厂端账号/商家绑定、门店多厂选厂均已上线；仅剩备料拍照）"
proc["progress"] = 95
proc["updated"] = STAMP
proc["next"] = (
    "仅剩「备料拍照」（需新增附件/照片表 DDL，且拍什么、给谁看、是否随加工单流转须用户确认口径，未获确认不动 DDL）。"
    "门店多厂选厂已于 2027-01-02 实证闭环：MerchantAppProcFactoryController GET /merchant/api/app/proc-factories "
    "+ MerchantAppWriteController 送厂 procFactoryId 归属校验 + processing.html 选厂下拉，生产 jar 与静态层 md5 一致；勿重复排查。"
)
proc.setdefault("evidence", []).insert(
    0,
    f"[{STAMP}] 实证多厂选厂已上线：生产 jar 含 MerchantAppProcFactoryController.class；"
    "processing.html md5 25dd4f6843261dcc27148b8b7194ff2d 与本地一致，含 AppApi.procFactories() 与 body.procFactoryId；"
    "生产 lc_proc_factory_bind 有 2 条 ACTIVE 绑定（store 1 默认厂、store 4 非默认，明视加工厂）。"
)
proc["tags"] = [x for x in proc.get("tags", []) if x != "面板滞后已纠正"] + ["面板滞后已纠正", "多厂选厂已上线"]

# 2) 补记 2027-01-01 / 01-02 已完成的关键任务
NEW = [
    dict(
        id="LC-APP-GOODS-V5-0101",
        title="店员端 App 商品页改 v5 浅色工具台 + 概览卡均衡 + 库存作业四键与新增商品抽屉",
        status="done", priority="P1", owner="pixelui-designer",
        created_at="2027-01-01", updated="2027-01-01 13:28", progress="100",
        tags=["已上线", "店员端App", "商品页", "v5浅色工具台", "库存作业", "2027-01-01"],
        summary=(
            "用户「商品重新设计」→「位置需要均衡」→「商品44旁增加新增商品，搜索上增加入库、出库、盘点」→「加」补进销存。"
            "新增 goods-v5.css（仅 #s-goods 作用域），修共享 .ledger div 后代选择器命中 .n/.l 把概览卡撑到 107.6px 的问题（实测 66px）；"
            "四键固定 入库(data-go=erpnew,doc=in) → 出库(doc=out) → 盘点(data-go=scan) → 进销存(data-go=erp)；"
            "新增商品抽屉独立脚本 page-goods-add.js，遮罩 fixed 覆盖底部导航，标签照走 AppApi.aiUploadImage + POST /products/quick-create。"
        ),
        next="无（已闭环）",
        evidence=["StoreAppGoodsV5VisualTest 7/7；版本戳 20270101goodsops3，生产 md5 对齐、HTTP 200、Playwright 实图复核"],
    ),
    dict(
        id="LC-APP-GOODS-STORE-SCOPE-0101",
        title="商品 44 条按门店隔离：商家库同步 + 本店新建，不含其它门店新建",
        status="done", priority="P1", owner="workbuddy-agent",
        created_at="2027-01-01", updated="2027-01-01 14:11", progress="100",
        tags=["已上线", "门店隔离", "source_store_id", "DDL", "2027-01-01"],
        summary=(
            "lc_merchant_product 加 source_store_id BIGINT NULL（NULL=商家库同步全店可见，非NULL=建档门店ID仅本店可见）+ 索引；"
            "存量 44 条全 NULL；三个 App 建档入口写当前 storeId；读取与权限统一 sourceStoreId IS NULL OR = :storeId；商家后台仍按 factoryId 看全量。"
        ),
        next="无（已闭环；生产尚无其它门店新建样本，由 JPQL 语义、写入口与 5 条契约共同保证）",
        evidence=["StoreAppGoodsStoreScopeTest 5/5；门禁 db/java PASS；jar 25f5c562… / DEPLOY_TS=20270101-140951"],
    ),
    dict(
        id="LC-APP-ERPNEW-V5-0101",
        title="建单页三页签 v5 浅色工具台 + 入库双视图与带图选品 + 入库确认语义分离 + 出库双视图",
        status="done", priority="P1", owner="pixelui-designer",
        created_at="2027-01-01", updated="2027-01-01 20:46", progress="100",
        tags=["已上线", "店员端App", "入库", "出库", "双视图", "v5浅色工具台", "2027-01-01"],
        summary=(
            "erpnew-v5.css 统一 #s-erpnew 三页签；入库/出库均加「单据/新建」双视图，提交成功自动落本页只读列表，"
            "选品改两列带图商品卡（/products 补 image=main_image）。确认入库移出新建入库页、唯一留在 #s-erp「待确认入库」，"
            "与商品上架语义分离；出库双视图只读查单、顶部常驻「去进销存看出库单 ›」，不伪造 App 确认出库按钮。"
        ),
        next="无（已闭环）",
        evidence=[
            "StoreAppErpNewV5VisualTest 7 + StoreAppInboundV2VisualTest 5 + StoreAppOutboundV2VisualTest 3",
            "生产实测入库 RK202701011513103833 / RK202701011702517783 / RK202701011809040932 库存 155→158",
            "只读复核 _ops/app_outbound_v2_readonly_check.py 全 PASS；jar aa8fe6df… / DEPLOY_TS=20270101-183721",
        ],
    ),
    dict(
        id="LC-AUTO-OUTBOUND-0101",
        title="订单自动出库：手动开单/发货成功/提货成功/AI开单，按订单号两层幂等",
        status="done", priority="P0", owner="workbuddy-agent",
        created_at="2027-01-01", updated="2027-01-01 22:34", progress="100",
        tags=["已上线", "自动出库", "幂等", "库存", "AI开单", "2027-01-01"],
        summary=(
            "新增 AutoOutboundService，六处挂载（App POST /orders、/ship、/orders/{id}/complete、/ai/confirm；"
            "后台 OrderService.createGuideOrder、OrderService.ship）；单据层 related_order_no 唯一索引 + 明细层同店同单号 OUTBOUND 流水去重；"
            "只扣 lc_order_item.frame_id/lens_id 中真实商品 ID，纯文字不臆造，库存不足照扣为负并如实记流水，异常只 warn。"
            "补 itemsOf 同号异表 ID 冲突防护（生产 73 条 lc_spectacle_order.id=lc_order.id 但单号不同）。"
        ),
        next="无（已闭环）",
        evidence=[
            "AutoOutboundServiceTest 9 + AutoOutboundTriggerTest 4；jar 0cc014c2… / DEPLOY_TS=20270101-223453",
            "生产验收 _ops/verify_auto_outbound.py：订单 #152 / GO202701012153215139 自动出库 CK202701012153210388、库存 10→9，发货/提货幂等跳过",
        ],
    ),
    dict(
        id="LC-MANUAL-OUTBOUND-APPROVAL-0101",
        title="手动出库单审批扣库存闭环 + 与自动出库三层互斥",
        status="done", priority="P0", owner="workbuddy-agent",
        created_at="2027-01-01", updated="2027-01-01 23:52", progress="100",
        tags=["已上线", "手动出库", "审批", "库存", "三层互斥", "2027-01-01"],
        summary=(
            "新增 ManualOutboundApprovalService.approve/reject：UPDATE ... WHERE id=? AND status='PENDING' 原子闸门 + 按 itemsJson 扣库存 + 写 OUTBOUND 流水；"
            "PC MerchantOutboundController 加 /approve 与 /reject（canAccess 门店范围校验），outbounds.html 仅 PENDING 显示「审核出库 / 驳回」。"
            "三层互斥：uk_lc_oo_related_order_no → approve 查同关联单号有效单 → 明细层已扣流水去重。"
        ),
        next="无（已闭环）",
        evidence=[
            "ManualOutboundApprovalServiceTest 6 + ManualOutboundApprovalVisualTest 3；全量单测 305 项 0 失败",
            "jar c3919ba2… / DEPLOY_TS=20270101-234502；_ops/verify_manual_outbound_approval.py ALL_PASS（CK1798818426141 库存 8→7、CK1798818617248 驳回库存不变）",
        ],
    ),
    dict(
        id="LC-APP-ERP-V5-0102",
        title="进销存与单据文本解析纳入 v5 浅色工具台，店员可见文案去技术词",
        status="done", priority="P1", owner="pixelui-designer",
        created_at="2027-01-02", updated="2027-01-02 00:50", progress="100",
        tags=["已上线", "店员端App", "进销存", "文本解析", "v5浅色工具台", "2027-01-02"],
        summary=(
            "新增 erp-v5.css（仅 #s-erp / #s-aierp 作用域，加载在全部既有皮肤之后），共用 --e5-* 令牌：56px 白顶栏、四/三等分白卡页签、"
            "撤共享 .kv .k{width:76px} 与 .grp 蓝竖条、40px 表单、46px 满宽主动作。店员可见说明去 lc_* 表名、接口路径与 PENDING/DRAFT，"
            "保留确认入库/完成盘点/出库确认在电脑端做/文本解析非 OCR 等真实边界。"
            "追加文案收口：盘点枚举去（RANDOM）/（FULL）与「只建 DRAFT」，出库空态「目前只在电脑端建」改为「出库要关联真实单据；确认在电脑端做」。"
        ),
        next="无（已闭环；版本戳 20270102erptext2）",
        evidence=[
            "StoreAppErpV5VisualTest 8 条（含渲染字符串禁状态码与过时口径）；定向契约 30/30",
            "生产静态层备份 *.bak-20270102_erpv5，_ops/app_erp_v5_check.py verify 全 PASS",
        ],
    ),
]

existing = set(by_id)
for item in NEW:
    if item["id"] not in existing:
        tasks.append(item)

d["updated_at"] = STAMP
BOARD.write_text(json.dumps(d, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print("BOARD_OK total=", len(tasks), "proc_progress=", proc["progress"], "added=", len(NEW))
