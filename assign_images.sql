-- 给每个商品分配对应的眼镜图片
UPDATE lc_merchant_product 
SET main_image = CONCAT('/static/uploads/glasses_', id % 26 + 1, '.jpg')
WHERE main_image IS NULL OR main_image = '' OR main_image LIKE '%placeholder%';

-- 验证结果
SELECT id, name, main_image FROM lc_merchant_product LIMIT 15;
