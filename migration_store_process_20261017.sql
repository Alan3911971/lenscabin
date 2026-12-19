-- =====================================================================
-- 店员端 App 加工台：加工人工费 / 外包 落库
-- 2026-10-17  用户拍板「按你的建议来」
--
-- 背景（生产库实查结论）：
--   · lc_merchant_wo_process 字段结构完美（assigned_worker/wage_amount/
--     outsourced/outsourced_to/outsource_cost），但：
--       ① 它 work_order_id 是 NOT NULL，指向 lc_merchant_work_order；
--       ② 而 lc_merchant_work_order 的 factory_id 也是 NOT NULL；
--       ③ 真实业务是「本店自己加工」，根本没有工厂工单（该表生产 0 条）；
--       ④ 该表已被 ERP 工单页（MerchantErpController）在用，不能改语义。
--     → 所以**不复用**它，改为在订单表上补列。
--   · lc_spectacle_order 已有 processor_name（加工人）+ processing_start_at
--     / processing_end_at / processing_status / processing_node / processing_progress，
--     只缺「工费」和「外包」四项。
--
-- 生产 ddl-auto: validate（不加列），必须手工执行本脚本。
-- =====================================================================

-- 加工人工费：按件算工钱，与加工_fee（加工费，收顾客的钱）是两回事
ALTER TABLE lc_spectacle_order
  ADD COLUMN process_wage DECIMAL(10,2) DEFAULT NULL
  COMMENT '加工人工费（付给本店师傅，按件）' AFTER processor_name;

-- 是否外包：默认 0 = 本店自己加工（这是主路径，不是例外）
ALTER TABLE lc_spectacle_order
  ADD COLUMN outsourced TINYINT(1) DEFAULT 0
  COMMENT '是否外包：0=本店自己加工(默认) 1=外包' AFTER process_wage;

-- 外包给谁：自由文本。不要做成下拉——库里唯一那条 lc_factory 是
-- 「Demo眼镜工厂」演示数据(domain=NULL)，放进下拉等于让店员把演示数据当真合作方。
ALTER TABLE lc_spectacle_order
  ADD COLUMN outsourced_to VARCHAR(200) DEFAULT NULL
  COMMENT '外包对象（自由文本，不做下拉：演示数据不能当候选）' AFTER outsourced;

-- 外包成本
ALTER TABLE lc_spectacle_order
  ADD COLUMN outsource_cost DECIMAL(10,2) DEFAULT NULL
  COMMENT '外包成本（元）' AFTER outsourced_to;

-- 外包原因：必填防乱用外包
ALTER TABLE lc_spectacle_order
  ADD COLUMN outsource_reason VARCHAR(200) DEFAULT NULL
  COMMENT '外包原因（防乱用外包，必填）' AFTER outsource_cost;

-- 加工负责人（staff_id）：加工人名字有了，但没法按人聚合统计，
-- 且 lc_store_staff 里有人名重复/占位符的情况，需要 ID 兜底
ALTER TABLE lc_spectacle_order
  ADD COLUMN processor_staff_id BIGINT(20) DEFAULT NULL
  COMMENT '加工负责人 lc_store_staff.id（加工人工名字段可能有重名，用ID兜底）' AFTER process_wage;

-- 索引：加工台按门店+加工状态筛，按负责人查某人做了多少
ALTER TABLE lc_spectacle_order
  ADD INDEX idx_sp_proc (store_id, processing_status);
ALTER TABLE lc_spectacle_order
  ADD INDEX idx_sp_processor (processor_staff_id);


-- =====================================================================
-- 试戴记录绑定导购
-- lc_tryon_record.guide_id 字段**已存在**（实体 TryonRecord.guideId 有），
-- 生产 105 条全为 NULL。本脚本不建列，只补索引便于按导购查：
-- =====================================================================
ALTER TABLE lc_tryon_record
  ADD INDEX idx_tryon_guide (store_id, guide_id);


-- =====================================================================
-- 回滚（如需）
-- ALTER TABLE lc_spectacle_order DROP INDEX idx_sp_proc, DROP INDEX idx_sp_processor,
--   DROP COLUMN processor_staff_id, DROP COLUMN outsource_reason,
--   DROP COLUMN outsource_cost, DROP COLUMN outsourced_to,
--   DROP COLUMN outsourced, DROP COLUMN process_wage;
-- ALTER TABLE lc_tryon_record DROP INDEX idx_tryon_guide;
-- =====================================================================
