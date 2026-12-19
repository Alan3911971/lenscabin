-- 开始合并重复用户记录

-- 1. 手机号 13851918986：以 id=32 为准，合并 id=38 的数据
-- 把 id=38 的 openid 和 site_id 合并到 id=32
UPDATE lc_user 
SET openid = 'ou2pr3WMXl6CMiQIWv3vxBMLtRbk',
    site_id = 1,
    updated_at = NOW()
WHERE id = 32;

-- 更新订单的 member_id：把 id=38 的订单改成 id=32
UPDATE lc_spectacle_order 
SET member_id = 32 
WHERE member_id = 38;

-- 更新试戴记录的 customer_id：把 id=38 的试戴记录改成 id=32
UPDATE lc_tryon_record 
SET customer_id = 32 
WHERE customer_id = 38;

-- 更新会员表的 user_id：把 id=38 的会员记录改成 id=32
UPDATE lc_store_member 
SET user_id = 32 
WHERE user_id = 38;

-- 删除重复的用户记录 id=38
DELETE FROM lc_user WHERE id = 38;

-- 2. 手机号 18924071446：以 id=35 为准，合并 id=36 的数据
-- 把 id=36 的 openid 合并到 id=35
UPDATE lc_user 
SET openid = 'ou2pr3ZFJJgUzrZox-3zUystKUeo',
    site_id = 1,
    updated_at = NOW()
WHERE id = 35;

-- 更新订单的 member_id：把 id=36 的订单改成 id=35
UPDATE lc_spectacle_order 
SET member_id = 35 
WHERE member_id = 36;

-- 更新试戴记录的 customer_id：把 id=36 的试戴记录改成 id=35
UPDATE lc_tryon_record 
SET customer_id = 35 
WHERE customer_id = 36;

-- 更新会员表的 user_id：把 id=36 的会员记录改成 id=35
UPDATE lc_store_member 
SET user_id = 35 
WHERE user_id = 36;

-- 删除重复的用户记录 id=36
DELETE FROM lc_user WHERE id = 36;

-- 完成
SELECT '合并完成' AS status;
