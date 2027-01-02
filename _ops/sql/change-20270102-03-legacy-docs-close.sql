-- 2027-01-02 用户授权「全部做完」：历史测试/草稿单作废与零差异盘点关单
-- 口径：全部只改单据状态，不改任何账面库存数量（库存流水前后 sum(quantity) 恒等）
-- 依据：_ops/sync_task_board_20270102_review.py 逐单只读核对

START TRANSACTION;

-- 1) 3 张历史 PENDING 入库单（#1/#2 为 2026-09-13 测试供应商各 1300 件，#4 为 2026-11-15 文本解析草稿 15 件）
--    在 lc_store_inventory_log 命中 0 条，从未入账；确认会凭空增加 2615 件，故作废不确认。
UPDATE lc_inbound_order
   SET status='CANCELLED',
       remark=LEFT(CONCAT(IFNULL(remark,''), ' | 2027-01-02 用户授权作废：历史测试/草稿单，从未入账'), 200)
 WHERE id IN (1,2,4) AND status='PENDING';
SELECT 'INBOUND_CANCELLED', ROW_COUNT();

-- 2) 2 张未完成盘点单（#1 DRAFT / #2 IN_PROGRESS，均商品 12 systemQty=160 actualQty=160 diff=0）
--    实盘等于账面，关单不改账面数量。
UPDATE lc_stocktake
   SET status='COMPLETED', completed_at=NOW(),
       notes=CONCAT(IFNULL(notes,''), ' | 2027-01-02 用户授权关单：零差异盘点，账面数不变')
 WHERE id IN (1,2) AND status IN ('DRAFT','IN_PROGRESS');
SELECT 'STOCKTAKE_COMPLETED', ROW_COUNT();

-- 3) 订单 #150/#151（GO202612302229462162 / GO202612302229465966，12-30 AI 拆单验收残留 PENDING，各 ¥562）
--    库存流水 #31~#38 已 INBOUND +1 / OUTBOUND -1 净归零、无出库单；作废双表同步，不碰库存。
UPDATE lc_spectacle_order
   SET status='CANCELLED'
 WHERE id IN (150,151) AND status='PENDING';
SELECT 'SPECTACLE_CANCELLED', ROW_COUNT();

UPDATE lc_order
   SET status='CANCELLED', updated_at=NOW()
 WHERE order_no IN ('GO202612302229462162','GO202612302229465966') AND status='PENDING';
SELECT 'SITE_ORDER_CANCELLED', ROW_COUNT();

COMMIT;
