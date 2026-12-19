-- 变更：试戴候选梯队「按默认供应商的配置放行」（2026-11-05 14:20 修订，用户口径）
--
-- 用户原话：「默认智云的全部根据智云的配置放行，默认是火山的，按火山配置的放行」
-- 落地口径（与 HuoshanTryonService#tryOnLadder 一一对应）：
--   ① 默认供应商由 geo.provider.active 决定：=model_seller → 智云；否则 → 火山。
--   ② 本家候选的凭证三级回落：后台供应商配置 → 候选 keyRef 独立 key → 该供应商默认 key。
--      · 智云：geo.provider.list 里 model_seller 下该模型 code 的 apiKey（运营在后台配了就用它）
--      · 火山：huoshan.ark_api_key（volc 下 models 为空时即用它）
--   ③ 与默认供应商**不同家**的候选直接跳过（D5：两家互斥，不跨钱包替付），不写日志噪音，只在末尾汇总一条。
--   ④ 默认火山时，梯队同样先跑（火山配置放行），全部失败才回落原 huoshan.ark_model 单模型路径。
--
-- ★ 执行前置（硬约束）：site-api 8081 必须先部署本版。
--   旧版 ⓐ忽略 provider 一律打智云网关；ⓑ不会跳过跨家候选；ⓒ不读 geo.provider.list 的逐模型 apiKey。
--   未部署就写本表 → 火山候选被智云网关 401（虽有降级保护不至于故障，但达不到预期）。
--
-- 排序策略：智云 6 条在前（默认智云时 rank1 直接命中，无需空跑跳过），火山 4 条在后（默认火山时生效）。
--
-- 实测依据（2026-11-05 真实生成请求，非鉴权探测）：
--   火山直连 ark.cn-beijing.volces.com（key=huoshan.ark_api_key，模型用原生 ID）：
--     doubao-seedream-4-5-251128       200 / 10.3s ✅
--     doubao-seedream-4-0-250828       200 /  7.4s ✅
--     doubao-seedream-5-0-260128       200 / 23.2s ✅
--     doubao-seedream-5-0-pro-260628   200 / 31.6s ✅
--     doubao-seedream-5-0-flash-260915 404 ModelNotOpen（账号未开通，不入表）
--   智云网关 aigw.telecomjs.com（模型用别名，key 按模型绑定）：
--     Doubao-seedream-4.5              200 / 11.9s ✅（与 geo.provider.list 配置同一把 key）
--     doubao-seedream-5.0-pro-0724     200 / 31.4s ✅
--     Doubao-seedream-4.0 / qwen-image-2.0-pro / Doubao-seedream-5.0-lite / Wan2.6-Image
--       → 401 Invalid credentials（网关不认这些独立 key）；保留在册 verified=false，
--         控制台启用 + 在 geo.provider.list 给该模型配上 apiKey 后翻 true 即参与，无需改代码。
--
-- 备份：lc_saas_config_bak_20261105_ladder2（前一版）、lc_saas_config_bak_20261105_keys（密钥行）
UPDATE lc_saas_config
SET config_value = '[
 {"order":1,"provider":"zhiyun","code":"Doubao-seedream-4.5","keyRef":"tryon.zy.cand1.key","enabled":true,"verified":true},
 {"order":2,"provider":"zhiyun","code":"doubao-seedream-5.0-pro-0724","keyRef":"tryon.zy.cand3.key","enabled":true,"verified":true},
 {"order":3,"provider":"zhiyun","code":"Doubao-seedream-4.0","keyRef":"tryon.zy.cand2.key","enabled":true,"verified":false},
 {"order":4,"provider":"zhiyun","code":"qwen-image-2.0-pro","keyRef":"tryon.zy.cand4.key","protocol":"qwen_chat","enabled":true,"verified":false},
 {"order":5,"provider":"zhiyun","code":"Doubao-seedream-5.0-lite","keyRef":"tryon.zy.cand5.key","enabled":true,"verified":false},
 {"order":6,"provider":"zhiyun","code":"Wan2.6-Image","keyRef":"tryon.zy.cand6.key","enabled":true,"verified":false},
 {"order":7,"provider":"volc","code":"doubao-seedream-4-5-251128","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true},
 {"order":8,"provider":"volc","code":"doubao-seedream-4-0-250828","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true},
 {"order":9,"provider":"volc","code":"doubao-seedream-5-0-260128","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true},
 {"order":10,"provider":"volc","code":"doubao-seedream-5-0-pro-260628","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true}
]',
    updated_at = NOW(6)
WHERE config_key = 'tryon.candidates.json';

SELECT config_value FROM lc_saas_config WHERE config_key = 'tryon.candidates.json';
