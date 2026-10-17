-- ============================================================
-- 知遇会员提现：商家转账到零钱（微信支付 APIv3 transfer-to-balance）
-- 2026-10-15
-- 说明：MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS，重复执行会报错，
--       请确认字段不存在后再执行；如已存在可跳过对应语句。
-- ============================================================

-- 1) lc_wechat_pay_config 增加商家转账(APIv3)所需配置
ALTER TABLE lc_wechat_pay_config
  ADD COLUMN wx_serial_no       VARCHAR(64)  NULL COMMENT '商户API证书序列号(serial_no)，商家转账APIv3签名必填',
  ADD COLUMN app_id             VARCHAR(64)  NULL COMMENT '小程序/公众号AppID（商家转账appid需用收款人openid所属appid）',
  ADD COLUMN transfer_scene_id  VARCHAR(32)  NOT NULL DEFAULT '1005' COMMENT '商家转账场景ID，默认1005(佣金报酬)';

-- 2) lc_fission_withdraw 增加转账明细字段
ALTER TABLE lc_fission_withdraw
  ADD COLUMN out_bill_no        VARCHAR(64) NULL COMMENT '商户转账单号(发起时生成，回调据此定位)',
  ADD COLUMN transfer_bill_no   VARCHAR(64) NULL COMMENT '微信转账单号',
  ADD COLUMN transfer_status    VARCHAR(32) NULL COMMENT 'ACCEPTED/PROCESSING/SUCCESS/FAIL',
  ADD COLUMN transfer_scene_id  VARCHAR(16) NULL COMMENT '转账场景ID，如1005',
  ADD COLUMN transfer_remark    VARCHAR(200) NULL COMMENT '转账备注',
  ADD COLUMN transfer_err       VARCHAR(500) NULL COMMENT '转账失败原因';

-- 3) 按 out_bill_no 反查转账记录（回调定位）
ALTER TABLE lc_fission_withdraw ADD INDEX idx_out_bill_no (out_bill_no);

-- 4) 提现手续费 1%（前端+后台统一）：存手续费与「实际到账」金额
ALTER TABLE lc_fission_withdraw
  ADD COLUMN fee            DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '提现手续费 = 申请金额*1%',
  ADD COLUMN actual_amount  DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '实际到账金额 = 申请金额 - 手续费';
