-- 为lc_volc_account表添加account_phone字段
ALTER TABLE lc_volc_account ADD COLUMN account_phone VARCHAR(20) COMMENT '账号手机号' AFTER id;
