-- ============================================================================
-- 变更：lc_transfer_order 增加线下收款后「完成结算」台账字段
-- 触发：用户 2026-12-23「商家后台里面，线下收到款后，要可以点完成结算」
-- 影响面：仅加 5 列，不改任何已有行；兼容历史行 NULL（实体用 getSettledAmountSafe 兜底）
-- 回滚：见文件末尾
-- 注意：MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS；执行前先核对列不存在
-- ============================================================================

-- 执行前核对：应返回 0 行（5 列均不存在）
SELECT COLUMN_NAME
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = 'lenscabin_com'
   AND TABLE_NAME = 'lc_transfer_order'
   AND COLUMN_NAME IN ('settlement_status','settled_amount','settled_at','settled_by','pay_method');

-- DDL（与 TransferOrder.java 字段一一对应）
ALTER TABLE lenscabin_com.lc_transfer_order
  ADD COLUMN settlement_status varchar(20) DEFAULT 'UNSETTLED' COMMENT 'UNSETTLED(待结算)/SETTLED(已完成结算)',
  ADD COLUMN settled_amount decimal(12,2) DEFAULT 0.00 COMMENT '已结算金额（支持部分结算）',
  ADD COLUMN settled_at datetime(6) NULL COMMENT '结算完成时间',
  ADD COLUMN settled_by varchar(50) NULL COMMENT '结算完成操作人',
  ADD COLUMN pay_method varchar(20) NULL COMMENT '收款方式: 对公转账/现金/微信/支付宝/其他';

-- 执行后核对：应返回 5 行
SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = 'lenscabin_com'
   AND TABLE_NAME = 'lc_transfer_order'
   AND COLUMN_NAME IN ('settlement_status','settled_amount','settled_at','settled_by','pay_method')
 ORDER BY COLUMN_NAME;

-- 回滚（仅在未写入结算数据前使用）：
-- ALTER TABLE lenscabin_com.lc_transfer_order
--   DROP COLUMN settlement_status, DROP COLUMN settled_amount,
--   DROP COLUMN settled_at, DROP COLUMN settled_by, DROP COLUMN pay_method;
