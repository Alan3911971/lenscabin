-- LC-MCH-REFUND-SITEORDER-1230 / 2026-12-30 遗留收尾
-- 前置备份：/opt/lenscabin/backup/db/db-lenscabin_com-20261230_215457.sql.gz
-- 变更窗口：工作日 22:00-23:00（库变更）

-- 1) 清理真实单据验收遗留的两张未成单草稿（#33 小宝旧草稿、#34 大宝重识别草稿）
--    只删 PENDING 且无 formal_order_id，绝不触碰已成交订单 148/149 对应的草稿 #32/#35
DELETE FROM ai_sales_agent_order_draft
WHERE id IN (33, 34)
  AND draft_status = 'PENDING'
  AND formal_order_id IS NULL;

-- 2) 补齐退款完成但站点单仍停留 PAID/PENDING 的历史不一致
--    根因：MerchantRefundController / MerchantAppWriteController 此前只更新 lc_spectacle_order，
--    未同步 lc_order；代码已修复，本语句补齐存量（订单 60/113/148/149）
UPDATE lc_order o
JOIN lc_spectacle_order s ON s.order_no = o.order_no
SET o.status = 'REFUNDED'
WHERE s.status = 'REFUNDED'
  AND o.status <> 'REFUNDED';
