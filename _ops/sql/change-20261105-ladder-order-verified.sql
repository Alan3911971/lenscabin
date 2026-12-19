-- 变更：试戴候选梯队顺序调整 + 全量实测定级（2026-11-05 13:45-13:55，用户指令「可以全部上线，并测试是否成功」）
-- 依据：真实生成请求实测（非鉴权探测）：
--   rank1 Doubao-seedream-4.5          ark       200/11.9s 出图 ✅（端到端再验 200/26.0s）
--   rank2 doubao-seedream-5.0-pro-0724 ark       200/31.4s 出图 ✅（切换验证：置顶后端到端 200/32.2s，日志 rank=1）
--   rank3 Doubao-seedream-4.0          ark       401 Invalid credentials（网关 Key Auth 拒绝）
--   rank4 qwen-image-2.0-pro           qwen_chat 401 Invalid credentials
--   rank5 Doubao-seedream-5.0-lite     ark       401 Invalid credentials
--   rank6 Wan2.6-Image                 ark       401 Invalid credentials
-- 交叉验证：cand3(5.0-pro) 的 key 打其它模型全部 401 ⇒ 智云 key 按模型绑定，不可跨模型复用。
-- 备份：lc_saas_config_bak_20261105_ladder2（调整前）；本次调整把实测可用的两个候选排前，
--       网关拒绝的四个排后（enabled=true 保留在册，verified=false 不参与梯队，控制台放行后翻 true 即生效）。
UPDATE lc_saas_config
SET config_value = '[{"order":1,"provider":"zhiyun","code":"Doubao-seedream-4.5","keyRef":"tryon.zy.cand1.key","enabled":true,"verified":true},{"order":2,"provider":"zhiyun","code":"doubao-seedream-5.0-pro-0724","keyRef":"tryon.zy.cand3.key","enabled":true,"verified":true},{"order":3,"provider":"zhiyun","code":"Doubao-seedream-4.0","keyRef":"tryon.zy.cand2.key","enabled":true,"verified":false},{"order":4,"provider":"zhiyun","code":"qwen-image-2.0-pro","keyRef":"tryon.zy.cand4.key","protocol":"qwen_chat","enabled":true,"verified":false},{"order":5,"provider":"zhiyun","code":"Doubao-seedream-5.0-lite","keyRef":"tryon.zy.cand5.key","enabled":true,"verified":false},{"order":6,"provider":"zhiyun","code":"Wan2.6-Image","keyRef":"tryon.zy.cand6.key","enabled":true,"verified":false}]',
    updated_at = NOW(6)
WHERE config_key = 'tryon.candidates.json';

SELECT config_value FROM lc_saas_config WHERE config_key = 'tryon.candidates.json';
