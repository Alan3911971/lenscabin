-- =====================================================================
-- 店员端 App 阶段二：工位参数落库 + 快递公司字典 + App token 配置
-- 2026-10-17  用户拍板「必须全部接真接口，必须完善」
-- 生产 ddl-auto: validate（不加列），必须手工执行本脚本。
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1) 加工工位参数（设计稿 proc3 屏2 里的「磨边机编号 / 中心厚 / 边缘厚」）
--    之前是写死在设计稿上的假数据，现在要落库才算「完善」。
-- ---------------------------------------------------------------------
ALTER TABLE lc_spectacle_order
  ADD COLUMN process_machine_no VARCHAR(50) DEFAULT NULL
  COMMENT '加工工位：磨边机编号（工位屏填写）' AFTER outsource_reason;

ALTER TABLE lc_spectacle_order
  ADD COLUMN process_center_thickness DECIMAL(6,2) DEFAULT NULL
  COMMENT '加工工位：中心厚（mm）' AFTER process_machine_no;

ALTER TABLE lc_spectacle_order
  ADD COLUMN process_edge_thickness DECIMAL(6,2) DEFAULT NULL
  COMMENT '加工工位：边缘厚（mm）' AFTER process_center_thickness;

-- ---------------------------------------------------------------------
-- 2) 快递公司字典（放 lc_store_config，App 与后台读同一份，不再各硬编码）
--    JSON 数组，元素 {code, name}。后台可改，App 下次拉取即生效。
-- ---------------------------------------------------------------------
INSERT INTO lc_store_config (store_id, config_key, config_value, description, created_at)
VALUES
(1, 'express_companies',
 '[{"code":"SF","name":"顺丰速运"},{"code":"JD","name":"京东物流"},{"code":"ZTO","name":"中通快递"},{"code":"YTO","name":"圆通速递"},{"code":"STO","name":"申通快递"},{"code":"YD","name":"韵达快递"},{"code":"JTSD","name":"极兔速递"},{"code":"EMS","name":"中国邮政EMS"}]',
 '快递公司字典（App 发货屏与后台共用），JSON 数组 {code,name}',
 NOW());

-- ---------------------------------------------------------------------
-- 3) App token 有效期（小时）—— 代码里 @Value 有默认值 168（7天），这里显式落一份便于改
-- ---------------------------------------------------------------------
INSERT INTO lc_store_config (store_id, config_key, config_value, description, created_at)
VALUES
(1, 'app_token_expire_hours', '168',
 '店员端 App 令牌有效期（小时），默认 168 = 7 天',
 NOW());


-- =====================================================================
-- 回滚
-- ALTER TABLE lc_spectacle_order DROP COLUMN process_edge_thickness,
--   DROP COLUMN process_center_thickness, DROP COLUMN process_machine_no;
-- DELETE FROM lc_store_config WHERE config_key IN ('express_companies','app_token_expire_hours');
-- =====================================================================
