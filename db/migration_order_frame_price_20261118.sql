-- ============================================================================
-- LC-ORDER-PRICE-1118  历史订单单价回填（幂等）
--
-- 背景：小程序建单曾直接采信前端传的 items[0].price，前端未传时
--       lc_spectacle_order.frame_price 落成 NULL，订单列表展示成「¥--」。
--       2026-11-18 已改为服务端按 productId 取 lc_merchant_product.retail_price。
--
-- 口径 A：商品卡片展示商品售价，订单实付金额单独展示 —— 两者语义本就不同。
--       回填后会出现「单价 368 / 实付 0.02」这类测试单，属正常，不要据此改金额。
--
-- ★ 严禁修改 total_amount / actual_pay_amount / first_order_discount：
--   那是历史成交金额，改动等于篡改账目。本脚本只写 frame_price 一列，
--   也刻意不触碰 updated_at，避免把数据修复混成业务变更。
--
-- ★ 只写 frame_price IS NULL、frame_id 能关联到有效零售价、且
--   「订单上记的商品名」与「关联商品名」严格一致的行。
--   原因：历史测试单里有 6 行 frame_name 与 frame_id 指向的商品对不上
--   （例：frame_name=金典金属方框、frame_id=1 却指向黑金系列复古圆框眼镜），
--   按 frame_id 盲目回填会把别的商品的售价写进账。这 6 行保持 NULL，
--   由小程序前端「价格见订单总额」文案兜底，不显示成「¥--」。
--   frame_id 为 NULL 的会员卡类订单（103/104 知遇会员）也不回填，本就无单价。
--   幂等：重复执行影响 0 行。
--
-- ★ 生产执行需用户明确授权；执行前建议先备份表。
--   先跑第 1 段预检核对影响行数，确认无误再跑第 2 段。
-- ============================================================================

-- ---- 第 1 段：预检（只读，先看清楚要动哪些行）----
SELECT so.id, so.order_no, LEFT(so.frame_name, 24) AS frame_name,
       so.frame_id, so.frame_price AS 当前单价, so.total_amount AS 订单总额,
       p.retail_price AS 将回填为, p.name AS 商品名
FROM lenscabin_com.lc_spectacle_order so
JOIN lenscabin_com.lc_merchant_product p ON p.id = so.frame_id
WHERE so.frame_price IS NULL
  AND so.frame_id IS NOT NULL
  AND p.retail_price IS NOT NULL
  AND p.retail_price > 0
  AND TRIM(so.frame_name) = TRIM(p.name)
ORDER BY so.id DESC;
-- 2026-11-18 实测：命中 4 行（id 46/47/48/50，均为「竹节纹理复古眼镜」368.00）。
-- 另有 6 行名称不一致（id 41/42/43/44/45/49）刻意不回填。

-- ---- 第 2 段：回填（幂等）----
UPDATE lenscabin_com.lc_spectacle_order so
JOIN lenscabin_com.lc_merchant_product p ON p.id = so.frame_id
SET so.frame_price = p.retail_price
WHERE so.frame_price IS NULL
  AND so.frame_id IS NOT NULL
  AND p.retail_price IS NOT NULL
  AND p.retail_price > 0
  AND TRIM(so.frame_name) = TRIM(p.name);
-- 预期：Query OK, 4 rows affected

-- ---- 第 3 段：验收（只读）----
SELECT COUNT(*) AS 可回填但仍有空价单数
FROM lenscabin_com.lc_spectacle_order so
JOIN lenscabin_com.lc_merchant_product p ON p.id = so.frame_id
WHERE so.frame_price IS NULL
  AND p.retail_price > 0
  AND TRIM(so.frame_name) = TRIM(p.name);
-- 预期 0。
-- 剩余 frame_price IS NULL 的行 = 6 行名称不一致的历史测试单 + 2 行会员卡类，共 8 行，
-- 全部由前端「价格见订单总额」文案兜底，属刻意保留，不是漏修。
