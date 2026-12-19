-- 同步微信支付配置到 lc_site_pay_config 表
UPDATE lc_site_pay_config s
JOIN lc_store_wechat_config w ON s.site_id = w.store_id
SET 
  s.wx_mchid = w.pay_mch_id,
  s.wx_serial_no = w.pay_cert_serial_no,
  s.wx_apiv3key = w.pay_apiv3key,
  s.wx_app_id = w.mini_app_id
WHERE s.site_id = 1;

-- 同步私钥
UPDATE lc_site_pay_config s
JOIN lc_wechat_pay_config w ON s.wx_mchid = w.mch_id
SET 
  s.wx_private_key = w.api_private_key
WHERE s.site_id = 1;
