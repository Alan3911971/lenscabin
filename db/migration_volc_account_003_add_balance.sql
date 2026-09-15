-- 为lc_volc_account表添加余额相关字段
ALTER TABLE lc_volc_account ADD COLUMN balance VARCHAR(20) COMMENT '账号余额（元）' AFTER last_used_at;
ALTER TABLE lc_volc_account ADD COLUMN balance_updated_at DATETIME COMMENT '余额最后更新时间' AFTER balance;
