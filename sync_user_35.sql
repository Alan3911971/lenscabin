-- 手动同步用户 id=35 到会员表
INSERT INTO lc_store_member (store_id, name, phone, wechat_openid, user_id, channel, member_level, points, status, created_at, updated_at)
VALUES (1, '未命名用户', '18924071446', 'ou2pr3ZFJJgUzrZox-3zUystKUeo', 35, 'ONLINE', 'NORMAL', 0, 'ACTIVE', NOW(), NOW());

-- 完成
SELECT '同步完成' AS status;
