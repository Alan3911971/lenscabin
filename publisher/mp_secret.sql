UPDATE lc_store_wechat_config SET mp_app_secret='<REDACTED:6465491a>' WHERE store_id=1;
SELECT store_id, mp_app_id, mp_app_secret, mp_name FROM lc_store_wechat_config WHERE store_id=1;
