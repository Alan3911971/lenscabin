-- 恢复: 还原 Demo门店-旗舰店 对 lenscabin.com 的绑定(用户要求撤销本次修改)
SELECT 'BEFORE', id, store_name, bind_domain FROM lc_store WHERE id=1;
UPDATE lc_store SET bind_domain='lenscabin.com' WHERE id=1;
SELECT 'AFTER', id, store_name, bind_domain FROM lc_store WHERE id=1;
