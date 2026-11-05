-- 变更 20261105：智云控制台密钥清单落库（用户 2026-11-05 截图指示「按这个配置」）
-- 原则：火山密钥不动；OmniRoute 聚合 key 单独成行；各模型独立 key 各归各位。
-- 探测证据（2026-11-05）：四把新独立 key 空 body 均 400「model is required」=鉴权有效；
-- 聚合 key chat 端点 401「Consumer account is in arrears」=账号仍欠费，端点存在。
-- 备份表：lc_saas_config_bak_20261105_keys（4 行，执行前已建）。

-- 1) cand2（Doubao-seedream-4.0）从聚合 key 切到自己的独立 key（聚合 key 欠费中，独立 key 已验证有效）
UPDATE lc_saas_config SET config_value='sk-EYq1Vg2Vvq6iALazFF8jA4jgxbmjijZeV', updated_at=NOW(6)
WHERE config_key='tryon.zy.cand2.key';

-- 2) 新增 key 行（不存在才插）
INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT * FROM (SELECT
  'tryon.zy.omniroute.key' AS ck,'sk-mKEHSwwTTbswqby3TZymx2pjWmvNdOKm' AS cv,'智云 OmniRoute 聚合 key（跨模型授权，账号欠费中）' AS dsc,NOW(6) AS ua
UNION ALL SELECT 'tryon.zy.cand4.key','sk-zrg3KUnx529jDjkNxw9QkK0ehHay6lV4','qwen-image-2.0-pro 独立 key',NOW(6)
UNION ALL SELECT 'tryon.zy.cand5.key','sk-joDvkPabn2OLyHuVvDgrhm4oT6QwQlcu','Doubao-seedream-5.0-lite 独立 key',NOW(6)
UNION ALL SELECT 'tryon.zy.cand6.key','sk-yu2PZ7eTiOFHsz3OBn9C0IlOQ3pUOQo5','Wan2.6-Image 独立 key',NOW(6)
UNION ALL SELECT 'tryon.zy.seedance-a.key','sk-MIP8C5zeQlQsqwp2ltIlm9YlJ49Og4Cue','doubao-seedance-a 独立 key（视频线备查）',NOW(6)
) AS t
WHERE NOT EXISTS (SELECT 1 FROM lc_saas_config WHERE config_key=t.ck);

-- 3) 候选梯队 JSON：cand2 换独立 key 后 verified 复位 false；cand4 指向自己的独立 key；
--    新增 rank5 5.0-lite、rank6 Wan2.6（enabled=true，verified=false 待实测）
UPDATE lc_saas_config SET config_value='[{"order":1,"provider":"zhiyun","code":"Doubao-seedream-4.5","keyRef":"tryon.zy.cand1.key","enabled":true,"verified":true},{"order":2,"provider":"zhiyun","code":"Doubao-seedream-4.0","keyRef":"tryon.zy.cand2.key","enabled":true,"verified":false},{"order":3,"provider":"zhiyun","code":"doubao-seedream-5.0-pro-0724","keyRef":"tryon.zy.cand3.key","enabled":true,"verified":true},{"order":4,"provider":"zhiyun","code":"qwen-image-2.0-pro","protocol":"qwen_chat","keyRef":"tryon.zy.cand4.key","enabled":true,"verified":false},{"order":5,"provider":"zhiyun","code":"Doubao-seedream-5.0-lite","keyRef":"tryon.zy.cand5.key","enabled":true,"verified":false},{"order":6,"provider":"zhiyun","code":"Wan2.6-Image","keyRef":"tryon.zy.cand6.key","enabled":true,"verified":false}]',
updated_at=NOW(6)
WHERE config_key='tryon.candidates.json';
