-- LensCabin：门店申请开店（2026-11-30）
-- 1) 门店编号字段
ALTER TABLE lc_store ADD COLUMN store_code varchar(20) NULL;
UPDATE lc_store SET store_code = '865' WHERE id = 1;

-- 2) 开店申请表
CREATE TABLE IF NOT EXISTS lc_store_apply (
  id bigint NOT NULL AUTO_INCREMENT,
  real_name varchar(50) NULL COMMENT '申请人姓名',
  phone varchar(20) NOT NULL COMMENT '申请人手机号',
  user_id bigint NULL COMMENT '关联 lc_user.id',
  status varchar(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/OPENED/REJECTED',
  store_code varchar(20) NULL COMMENT '分配的门店编号',
  store_id bigint NULL COMMENT '开通后的 lc_store.id',
  staff_username varchar(50) NULL COMMENT '店主 APP 账号',
  staff_password varchar(50) NULL COMMENT '初始密码（开通时生成）',
  qrcode_url varchar(500) NULL COMMENT '店铺小程序码地址',
  remark varchar(200) NULL COMMENT '备注/失败原因',
  created_at datetime(6) NULL DEFAULT CURRENT_TIMESTAMP,
  opened_at datetime(6) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_apply_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='开店申请';

SELECT 'ddl-done' AS result;
