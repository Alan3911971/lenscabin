-- 备份: 修改前的绑定状态
SELECT 'BEFORE', id, store_name, bind_domain FROM lc_store WHERE id=1;
UPDATE lc_store SET bind_domain='' WHERE id=1 AND bind_domain='lenscabin.com';
SELECT 'AFTER', id, store_name, bind_domain FROM lc_store WHERE id=1;
