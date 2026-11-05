-- 变更：试戴候选梯队启用「双供应商分流」（火山直连 + 智云网关）（2026-11-05，用户指出测试未区分智云/火山）
--
-- ★ 执行前置（硬约束）：site-api 8081 必须先部署含 provider 分流的新版本。
--   旧版本 tryOnLadder 忽略 provider、一律打智云网关，此时写入 provider=volc 的候选会被智云拒绝（401/404），
--   虽不造成故障（会继续试下一候选），但火山通道不会生效。
--
-- 依据（真实生成实测，2026-11-05 14:00-14:10）：
--   火山方舟直连 ark.cn-beijing.volces.com（key 用 huoshan.ark_api_key，模型用原生 ID）：
--     doubao-seedream-4-0-250828      200 / 7.4s   ✅
--     doubao-seedream-4-5-251128      200 / 10.3s  ✅
--     doubao-seedream-5-0-260128      200 / 23.2s  ✅
--     doubao-seedream-5-0-pro-260628  200 / 31.6s  ✅
--     doubao-seedream-5-0-flash-260915 404 ModelNotOpen（火山账号未开通）
--   智云网关 aigw.telecomjs.com（各自独立 key，模型用别名）：
--     Doubao-seedream-4.5             200 / 11.9s  ✅
--     doubao-seedream-5.0-pro-0724    200 / 31.4s  ✅
--     Doubao-seedream-4.0 / qwen-image-2.0-pro / Doubao-seedream-5.0-lite / Wan2.6-Image  401（网关不认这些 key）
--   结论：两家命名体系不同（火山 doubao-seedream-4-0-250828 ↔ 智云 Doubao-seedream-4.0），key 也不通用。
--
-- 排序策略：同模型双供应商互为备份（rank1 火山 4.5 / rank2 智云 4.5），再按速度与质量递降；
--   网关拒绝的 4 个候选保留在册但 verified=false，控制台放行后翻 true 即参与（无需改代码）。
--
-- 备份：见 lc_saas_config_bak_20261105_ladder2（前一版）、lc_saas_config_bak_20261105_keys（密钥行）
UPDATE lc_saas_config
SET config_value = '[
 {"order":1,"provider":"volc","code":"doubao-seedream-4-5-251128","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true},
 {"order":2,"provider":"zhiyun","code":"Doubao-seedream-4.5","keyRef":"tryon.zy.cand1.key","enabled":true,"verified":true},
 {"order":3,"provider":"volc","code":"doubao-seedream-4-0-250828","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true},
 {"order":4,"provider":"volc","code":"doubao-seedream-5-0-260128","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true},
 {"order":5,"provider":"volc","code":"doubao-seedream-5-0-pro-260628","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true},
 {"order":6,"provider":"zhiyun","code":"doubao-seedream-5.0-pro-0724","keyRef":"tryon.zy.cand3.key","enabled":true,"verified":true},
 {"order":7,"provider":"zhiyun","code":"Doubao-seedream-4.0","keyRef":"tryon.zy.cand2.key","enabled":true,"verified":false},
 {"order":8,"provider":"zhiyun","code":"qwen-image-2.0-pro","keyRef":"tryon.zy.cand4.key","protocol":"qwen_chat","enabled":true,"verified":false},
 {"order":9,"provider":"zhiyun","code":"Doubao-seedream-5.0-lite","keyRef":"tryon.zy.cand5.key","enabled":true,"verified":false},
 {"order":10,"provider":"zhiyun","code":"Wan2.6-Image","keyRef":"tryon.zy.cand6.key","enabled":true,"verified":false}
]',
    updated_at = NOW(6)
WHERE config_key = 'tryon.candidates.json';

SELECT config_value FROM lc_saas_config WHERE config_key = 'tryon.candidates.json';
