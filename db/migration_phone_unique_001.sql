-- LC-DU-001: 会员手机号唯一性修复
-- 执行前请备份数据！

-- 1. 先查看重复数据
SELECT phone, COUNT(*) as cnt 
FROM lc_user 
WHERE phone IS NOT NULL AND phone != '' 
GROUP BY phone 
HAVING COUNT(*) > 1;

-- 2. 清理重复数据（保留最早一条）
DELETE FROM lc_user 
WHERE phone IS NOT NULL AND phone != '' 
AND id NOT IN (
    SELECT MIN(id) FROM lc_user 
    WHERE phone IS NOT NULL AND phone != '' 
    GROUP BY phone
);

-- 3. 添加唯一索引
ALTER TABLE lc_user ADD UNIQUE INDEX idx_phone (phone);

-- 4. 验证
SHOW INDEX FROM lc_user WHERE Key_name = 'idx_phone';
