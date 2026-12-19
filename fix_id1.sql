SET NAMES utf8mb4;
-- ============================================
-- 备份：id=1 修改前原值（回滚用）
-- 原 name=01黑金系列复古圆框眼镜, retail_price=0.01, market_price=NULL
-- ============================================
UPDATE lc_merchant_product SET name='01黑金系列复古圆框眼镜', retail_price=0.01, market_price=NULL WHERE id=1;

-- ============================================
-- 正式修改：恢复正式价格 288 元，去掉测试前缀"01"
-- ============================================
UPDATE lc_merchant_product SET name='黑金系列复古圆框眼镜', retail_price=288 WHERE id=1;

-- 验证
SELECT id, name, retail_price, market_price, status FROM lc_merchant_product WHERE id=1;
