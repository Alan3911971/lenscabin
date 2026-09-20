-- 1. 更新旧用户的昵称
UPDATE lc_user 
SET nickname = 'Alan' 
WHERE id = 32;

-- 2. 把新用户的订单关联到旧用户
UPDATE lc_spectacle_order 
SET member_id = 32 
WHERE member_id = 37;

-- 3. 删除重复的新用户记录
DELETE FROM lc_user 
WHERE id = 37;

-- 4. 确认结果
SELECT id, nickname, phone, openid 
FROM lc_user 
WHERE phone = '13851918986';
