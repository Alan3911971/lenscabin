SET @sid := 1;

SELECT '1 好评率' AS k, (SELECT COUNT(*) FROM lc_review WHERE site_id = @sid) AS total,
       (SELECT COUNT(*) FROM lc_review WHERE site_id = @sid AND rating >= 4) AS good;

SELECT '2 转化率' AS k,
       (SELECT COUNT(DISTINCT t.customer_id) FROM lc_tryon_record t
         WHERE t.customer_id IS NOT NULL AND t.store_id = @sid) AS users,
       (SELECT COUNT(DISTINCT t.customer_id) FROM lc_tryon_record t
         JOIN lc_spectacle_order o ON o.member_id = t.customer_id AND o.store_id = t.store_id
         WHERE t.customer_id IS NOT NULL AND t.store_id = @sid) AS conv;

SELECT '3 滞压库存' AS k,
       (SELECT COUNT(DISTINCT i.frame_id) FROM lc_store_frame_inventory i WHERE i.quantity > 0
          AND NOT EXISTS (SELECT 1 FROM lc_spectacle_order o WHERE o.frame_id = i.frame_id
                          AND o.store_id = i.store_id AND o.created_at >= DATE_SUB(NOW(), INTERVAL 90 DAY))
          AND i.store_id = @sid) AS sku,
       (SELECT IFNULL(SUM(i.quantity),0) FROM lc_store_frame_inventory i WHERE i.quantity > 0
          AND NOT EXISTS (SELECT 1 FROM lc_spectacle_order o WHERE o.frame_id = i.frame_id
                          AND o.store_id = i.store_id AND o.created_at >= DATE_SUB(NOW(), INTERVAL 90 DAY))
          AND i.store_id = @sid) AS qty;

SELECT '4 拼团成团率' AS k,
       (SELECT COUNT(DISTINCT g.group_id) FROM lc_group_buy_order g
         WHERE g.group_id IS NOT NULL AND g.store_id = @sid) AS open_groups,
       (SELECT COUNT(*) FROM (SELECT g.group_id FROM lc_group_buy_order g
          JOIN lc_group_buy b ON b.id = g.group_buy_id
          WHERE g.group_id IS NOT NULL AND g.store_id = @sid
          GROUP BY g.group_id HAVING COUNT(*) >= MAX(b.group_size)) t) AS formed_groups;

SELECT '5 引流订单' AS k,
       (SELECT COUNT(*) FROM lc_spectacle_order WHERE store_id = @sid AND order_source = 'ONLINE') AS online,
       (SELECT COUNT(*) FROM lc_spectacle_order WHERE store_id = @sid AND order_source = 'AGENT') AS agent,
       (SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order
         WHERE store_id = @sid AND order_source IN ('ONLINE','AGENT')) AS amt;

SELECT '6 引流转化率' AS k,
       (SELECT COUNT(DISTINCT t.customer_id) FROM lc_tryon_record t
         WHERE t.customer_id IS NOT NULL AND t.source <> 'DEVICE' AND t.store_id = @sid) AS users,
       (SELECT COUNT(DISTINCT t.customer_id) FROM lc_tryon_record t
         JOIN lc_spectacle_order o ON o.member_id = t.customer_id AND o.store_id = t.store_id
         WHERE t.customer_id IS NOT NULL AND t.source <> 'DEVICE' AND t.store_id = @sid) AS conv;

SELECT '7 平均生产时长' AS k, COUNT(*) AS n,
       IFNULL(AVG(TIMESTAMPDIFF(SECOND, started_at, completed_at)),0) AS avg_sec
  FROM lc_agent_task
 WHERE started_at IS NOT NULL AND completed_at IS NOT NULL
   AND agent_type IN ('MARKETING','OPERATIONS','GOODS','AUTOMATION') AND store_id = @sid;

SELECT '8 chartComment' AS k,
       CASE WHEN rating >= 4 THEN '好评' WHEN rating = 3 THEN '中评' ELSE '差评' END AS n, COUNT(*) AS v
  FROM lc_review WHERE site_id = @sid GROUP BY n ORDER BY MIN(rating) DESC;

SELECT '9 chartOutType' AS k,
       CASE operation_type WHEN 'OUTBOUND' THEN '出库' WHEN 'INBOUND' THEN '入库'
            WHEN 'ADJUST' THEN '盘点调整' ELSE IFNULL(NULLIF(operation_type,''),'其他') END AS n, COUNT(*) AS v
  FROM lc_store_inventory_log WHERE store_id = @sid GROUP BY n ORDER BY v DESC;

SELECT '10 chartMarketing' AS k,
       CASE IFNULL(marketing_type,'NONE') WHEN 'FLASH_SALE' THEN '秒杀' WHEN 'GROUP_BUY' THEN '拼团'
            WHEN 'FISSION' THEN '裂变' WHEN 'COUPON' THEN '优惠券' WHEN 'MULTI_DISCOUNT' THEN '多副折扣'
            WHEN 'NONE' THEN '无营销' ELSE IFNULL(NULLIF(marketing_type,''),'其他') END AS n, COUNT(*) AS v
  FROM lc_spectacle_order WHERE store_id = @sid GROUP BY n ORDER BY v DESC;

SELECT '11 chartMktChannel' AS k,
       CASE IFNULL(channel_type,'UNKNOWN') WHEN 'ONLINE' THEN '线上' WHEN 'STORE' THEN '门店'
            ELSE '未标注' END AS n, COUNT(*) AS v
  FROM lc_spectacle_order WHERE store_id = @sid GROUP BY n ORDER BY v DESC;

SELECT '12 stockAlert' AS k, i.frame_name AS name, SUM(i.quantity) AS stock
  FROM lc_store_frame_inventory i WHERE i.store_id = @sid
 GROUP BY i.frame_id, i.frame_name HAVING SUM(i.quantity) < 5 ORDER BY SUM(i.quantity) ASC;
