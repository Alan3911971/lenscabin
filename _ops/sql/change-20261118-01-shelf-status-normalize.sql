-- ============================================================================
-- 变更：lc_merchant_product 历史脏状态值归一（OFF_SALE → INACTIVE）
-- 触发：用户 2026-11-18 01:33「全部弄完部署上线」（批准处理进销存上架遗留三项）
-- 影响面：仅 id=16 一行（E2E 测试镜架-流程验收专用，E2E-TEST-001）；
--         无表结构变更，不改其它任何行
-- 背景（2026-11-18 实测定性）：
--   · 本表 status 的真实写入口只有 ACTIVE / INACTIVE：
--     toggle-status 白名单（MerchantProductController.java:747）、
--     App 上下架端点（StoreShelfService 只写两值）、quick-create 默认 ACTIVE。
--   · ON_SALE / OFF_SALE 是历史遗留取值：toggle 不接受，商品表单可写任意字符串
--     （MerchantProductController.java:463）即脏值来源；写入后消费者端反而不可见。
--   · OFF_SALE 与 INACTIVE 对消费者等价（都不可见），本变更是纯一致性归一，
--     不改变任何可见行为；归一后该商品可被 toggle-status / App 上下架正常管理。
-- 回滚：UPDATE lc_merchant_product SET status='OFF_SALE' WHERE id=16;
--       （或用 2026-11-18 00:36 全库备份 /opt/lenscabin/backup/db/db-lenscabin_com-20261118_004000.sql.gz）
-- ============================================================================

-- 执行前快照
SELECT id, name, status FROM lenscabin_com.lc_merchant_product WHERE status NOT IN ('ACTIVE','INACTIVE');

-- 归一（只动非白名单值；当前仅 id=16 一行）
UPDATE lenscabin_com.lc_merchant_product
   SET status = 'INACTIVE'
 WHERE status NOT IN ('ACTIVE','INACTIVE');

-- 执行后核对：应无 ON_SALE/OFF_SALE 残留
SELECT status, COUNT(*) FROM lenscabin_com.lc_merchant_product GROUP BY status;
