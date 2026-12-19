-- ============================================================
-- 知遇会员提现：适配新版「商家转账」(transfer-bills) + 用户确认收款模式
-- 2026-10-16
-- 说明：MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS，重复执行会报错，
--       请确认字段不存在后再执行；如已存在可跳过对应语句。
-- ============================================================

-- 1) lc_fission_withdraw 增加 package_info 字段
--    用户确认收款模式下，transfer-bills 返回 package_info，
--    前端小程序用它调 JSAPI requestMerchantTransfer 拉起微信确认收款页
ALTER TABLE lc_fission_withdraw
  ADD COLUMN package_info TEXT NULL COMMENT '微信确认收款 package_info（transfer-bills 返回，用户确认收款模式前端拉起确认页使用）';

-- 2) 增加 real_name 字段（收款人真实姓名；≥2000元提现时微信必填，后端用平台证书公钥加密后上送 user_name）
ALTER TABLE lc_fission_withdraw
  ADD COLUMN real_name VARCHAR(64) NULL COMMENT '收款人真实姓名（≥2000元提现微信必填，后端加密上送 user_name）';
