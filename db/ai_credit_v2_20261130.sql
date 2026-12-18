-- 积分体系改版 v2（2026-11-30）
-- 依据：近 30 天真实 token 成本 + 店主月度用量测算
-- 1) 动作分值：建档 2->1、诊断 3->2、内容 5->3、营销 5->3
-- 2) 套餐文案改成「够用多久」的真实体感
-- 3) 存量店 1/2/3 各补 50 分（与新店赠送一致）

START TRANSACTION;

UPDATE lc_ai_action_price SET credits = 1, note = '拍吊牌/处方单识别，单张，多模态'
 WHERE action_key = 'PRODUCT_INTAKE';

UPDATE lc_ai_action_price SET credits = 2, note = '经营分析解读与建议'
 WHERE action_key = 'ANALYTICS';

UPDATE lc_ai_action_price SET credits = 3, note = '朋友圈/小红书一周文案与素材'
 WHERE action_key = 'CONTENT_PIPELINE';

UPDATE lc_ai_action_price SET credits = 3, note = '会员分层与触达方案'
 WHERE action_key = 'MARKETING';

UPDATE lc_ai_credit_package SET note = '够用约 3 周：每天简报 + 20 次对话'
 WHERE package_key = 'AI100';
UPDATE lc_ai_credit_package SET note = '够用约 2 个月，最多人选'
 WHERE package_key = 'AI300';
UPDATE lc_ai_credit_package SET note = '够用约 7 个月，单价最低'
 WHERE package_key = 'AI1000';

INSERT INTO lc_ai_credit_log
  (store_id, change_amount, balance_after, ref_type, action_key, action_name, tokens, remark, created_at)
SELECT c.store_id, 50, c.balance + 50, 'GIFT', NULL, '积分改版赠送', 0,
       '积分体系改版赠送 50 分', NOW()
  FROM lc_store_ai_credit c
 WHERE c.store_id IN (1, 2, 3);

UPDATE lc_store_ai_credit
   SET balance = balance + 50, total_recharged = total_recharged + 50
 WHERE store_id IN (1, 2, 3);

COMMIT;

SELECT action_key, credits FROM lc_ai_action_price ORDER BY credits DESC;
SELECT package_key, credits, price_fen, note FROM lc_ai_credit_package ORDER BY sort_no;
SELECT store_id, balance, total_recharged, total_consumed FROM lc_store_ai_credit ORDER BY store_id;
