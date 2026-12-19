-- ===================================================================
-- G3 修复：C 端 site token 签名密钥初始化（生产 / 测试通用）
-- 2026-10-21
--
-- 【为什么需要这一步】
--   SiteTokenService 的密钥读取顺序是：lc_saas_config['site.token.secret'] > 配置文件 > 进程内随机。
--   若三处都没有，会用进程内随机密钥 —— 服务每次重启，已签发的 token 全部失效（用户被踢下线）。
--   所以上线前必须先把密钥落库。
--
-- 【为什么用 INSERT ... WHERE NOT EXISTS】
--   实测生产 lc_saas_config 只有 PRIMARY(id) 索引，config_key 没有唯一约束
--   （SHOW INDEX 确认）。重复执行普通 INSERT 会产生两行同名键，
--   JPA 的 findByConfigKey 返回 Optional 会抛 IncorrectResultSizeDataAccessException → 登录 500。
--   故此脚本可重复执行且不会重复插行。
--
-- 【执行前提】
--   1. 用户单独授权（规矩 28：写生产库必须单独确认，不夹在功能任务里）
--   2. 先 mysqldump 备份 lc_saas_config
--   3. 用户刷新后立即执行本脚本
--   4. 服务无需重启，密钥缓存 60 秒后自动生效
-- ===================================================================

-- ---------- 执行前：备份（在 shell 里跑，不是 SQL） ----------
-- mysqldump -ulenscabin_com -p<pass> --where="config_key LIKE 'site.token.%'" \
--   --no-create-info --complete-insert lenscabin_com lc_saas_config \
--   > /opt/lenscabin/backup-db/bak_site_token_$(date +%Y%m%d-%H%M%S).sql

-- ---------- 1. 写入签名密钥（幂等） ----------
-- ★ 执行前把下方 __PASTE_SECRET_HERE__ 替换成真实密钥（32 字节随机串），生成命令：
--     python -c "import secrets,base64;print(base64.urlsafe_b64encode(secrets.token_bytes(32)).decode().rstrip('='))"
--   或在 Linux 上：head -c 32 /dev/urandom | base64 | tr -d '=\n'
--   ★ 密钥不写进 git 仓库（本文件在 .gitignore 或提交前清空）。
INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT 'site.token.secret',
       '__PASTE_SECRET_HERE__',
       'C端(PC/微信小程序/抖音小程序)token 的 HMAC-SHA256 签名密钥，G3 修复 2026-10-21',
       NOW()
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM lc_saas_config WHERE config_key = 'site.token.secret'
);

-- ---------- 2. 写入有效期（幂等，30 天） ----------
INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT 'site.token.ttl_days', '30',
       'C端 token 有效期（天），默认 30', NOW()
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM lc_saas_config WHERE config_key = 'site.token.ttl_days'
);

-- ---------- 3. 写入兼容期开关（幂等，先 false 放行旧 token） ----------
INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT 'site.token.strict', 'false',
       'C端 token 严格模式：true=拒绝旧3段无签名token。观察2周旧格式绝迹后再切 true', NOW()
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM lc_saas_config WHERE config_key = 'site.token.strict'
);

-- ---------- 4. 执行后核对（必须恰好 3 行，且 secret 非空） ----------
-- SELECT id, config_key, LEFT(config_value, 12) AS val_prefix, description
--   FROM lc_saas_config
--  WHERE config_key LIKE 'site.token.%'
--  ORDER BY config_key;
