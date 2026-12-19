-- 密钥已于 2026-11-10 移除（不再入库）；执行前用占位符注入，勿再写字面量
-- change-20261105-b2-ladder.sql
-- 变更：B2 智云试戴候选梯队登记（lc_saas_config 新增 4 行）
-- 依据：坑 #207 修正后的 P3 实测（聚合 key 跨模型授权）；S2 §6 候选梯队键位草案
-- 审批：窗口外执行，用户会话内明确授权「授权继续」（2026-11-05 07:42）
-- 执行时间：2026-11-05 07:44（幂等 WHERE NOT EXISTS，已执行并验证）
-- 回滚：DELETE FROM lc_saas_config WHERE config_key IN ('tryon.candidates.json','tryon.zy.cand1.key','tryon.zy.cand2.key','tryon.zy.cand3.key');
-- 备份：/root/backup_lc_saas_config_20261105.sql（变更前全表）

INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT 'tryon.candidates.json',
 '[{"order":1,"provider":"zhiyun","code":"Doubao-seedream-4.5","keyRef":"tryon.zy.cand1.key","enabled":true,"verified":true},{"order":2,"provider":"zhiyun","code":"Doubao-seedream-4.0","keyRef":"tryon.zy.cand2.key","enabled":true,"verified":true},{"order":3,"provider":"zhiyun","code":"doubao-seedream-5.0-pro-0724","keyRef":"tryon.zy.cand3.key","enabled":true,"verified":true}]',
 'B2 智云试戴候选梯队（P3 双图实测 verified=true；S2 接读前存而不生效）', NOW(6)
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM lc_saas_config WHERE config_key='tryon.candidates.json');

INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT 'tryon.zy.cand1.key', '__REDACTED_383e0356__',
 '智云试戴候选1(Doubao-seedream-4.5) 独立 key（secret，现役主块同源）', NOW(6)
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM lc_saas_config WHERE config_key='tryon.zy.cand1.key');

INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT 'tryon.zy.cand2.key', '__REDACTED_a8bb6f9e__',
 '智云试戴候选2(Doubao-seedream-4.0) 聚合 key（secret，OmniRoute）', NOW(6)
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM lc_saas_config WHERE config_key='tryon.zy.cand2.key');

INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT 'tryon.zy.cand3.key', '__REDACTED_a559bea4__',
 '智云试戴候选3(doubao-seedream-5.0-pro-0724) 独立 key（secret，实测 200）', NOW(6)
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM lc_saas_config WHERE config_key='tryon.zy.cand3.key');
