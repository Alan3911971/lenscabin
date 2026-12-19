-- 合并会员表的重复记录，保留 id=8（默默）
-- 把 id=9 的 wechat_openid 和 user_id 合并到 id=8 上
UPDATE lc_store_member 
SET wechat_openid = 'ou2pr3WMXl6CMiQIWv3vxBMLtRbk',
    user_id = 32,
    updated_at = NOW()
WHERE id = 8;

-- 删除重复的会员记录 id=9
DELETE FROM lc_store_member WHERE id = 9;

-- 完成
SELECT '合并完成' AS status;
