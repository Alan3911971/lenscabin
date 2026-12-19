SELECT site_id, wx_app_id, wx_mchid, wx_serial_no, LEFT(wx_apiv3key, 40) as v3key_prefix, LEFT(wx_private_key, 60) as key_prefix FROM lc_site_pay_config;
