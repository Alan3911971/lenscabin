SELECT site_id, wx_mchid, wx_serial_no, LEFT(wx_apiv3key, 30) as v3key_prefix FROM lc_site_pay_config;
