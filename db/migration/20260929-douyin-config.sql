-- LensCabin 后台门店配置：增加抖音小程序配置列（2026-09-29）
-- 目标表：lc_store_wechat_config
-- 用法：先备份，再在 production MySQL 执行
--   mysqldump lenscabin_com lc_store_wechat_config > lc_store_wechat_config_bak_20260929.sql

ALTER TABLE lc_store_wechat_config
    ADD COLUMN douyin_app_id VARCHAR(100) NULL COMMENT '抖音小程序AppID' AFTER alipay_notify_url,
    ADD COLUMN douyin_app_secret VARCHAR(200) NULL COMMENT '抖音小程序AppSecret' AFTER douyin_app_id,
    ADD COLUMN douyin_app_name VARCHAR(100) NULL COMMENT '抖音小程序名称' AFTER douyin_app_secret,
    ADD COLUMN douyin_app_qrcode VARCHAR(500) NULL COMMENT '抖音体验版二维码' AFTER douyin_app_name,
    ADD COLUMN douyin_server_domain VARCHAR(1000) NULL COMMENT '抖音服务器域名JSON' AFTER douyin_app_qrcode;
