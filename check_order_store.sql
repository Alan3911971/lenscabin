-- 查看订单的 store_id
SELECT id, order_no, store_id, member_id 
FROM lc_spectacle_order 
WHERE member_id = 32
ORDER BY id DESC LIMIT 5;
