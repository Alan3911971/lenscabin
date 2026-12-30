-- 2026-12-30 订单 150/151（大宝/小宝）数据订正
-- 依据：肖邦眼镜销货单 No 0005209 手写品名「圆仔·大宝 1015 C1」；
--       客户联系电话为 13851918986（此前误用单据底部印刷的店铺电话 18105293078）。
-- 范围：草稿 #36/#37、订单 #150/#151、订单明细 #133、站点单 #158/#159、商品 #57。

USE lenscabin_com;

UPDATE ai_sales_agent_order_draft
   SET frame_name = '圆仔·大宝 1015 C1', customer_phone = '13851918986'
 WHERE id = 36;

UPDATE ai_sales_agent_order_draft
   SET customer_phone = '13851918986'
 WHERE id = 37;

UPDATE lc_spectacle_order
   SET frame_name = '圆仔·大宝 1015 C1', consumer_phone = '13851918986'
 WHERE id = 150;

UPDATE lc_spectacle_order
   SET consumer_phone = '13851918986'
 WHERE id = 151;

UPDATE lc_order_item
   SET frame_name = '圆仔·大宝 1015 C1'
 WHERE id = 133;

UPDATE lc_order
   SET phone = '13851918986'
 WHERE id IN (158, 159);

UPDATE lc_merchant_product
   SET name = '圆仔·大宝 1015 C1'
 WHERE id = 57;

-- 复核
SELECT id, customer_name, customer_phone, frame_name, draft_status, formal_order_id
  FROM ai_sales_agent_order_draft WHERE id IN (36, 37);
SELECT id, order_no, consumer_name, consumer_phone, frame_name, total_amount, actual_pay_amount, status
  FROM lc_spectacle_order WHERE id IN (150, 151);
SELECT id, order_no, phone, receiver_name, status FROM lc_order WHERE id IN (158, 159);
SELECT id, order_id, frame_name, price FROM lc_order_item WHERE id = 133;
SELECT id, name, status, info_incomplete FROM lc_merchant_product WHERE id = 57;
