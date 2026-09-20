SELECT id, order_no, consumer_name, consumer_phone, total_amount, status, created_at 
FROM lc_spectacle_order 
ORDER BY created_at DESC 
LIMIT 5;
