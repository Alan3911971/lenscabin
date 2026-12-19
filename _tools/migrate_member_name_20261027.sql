-- MEMBER-NAME-003 历史脏数据迁移（2026-10-27）
-- 前置：必须先部署带 MemberNames 四级降级的三端 jar（已部署 16:38:34），否则清空后页面空白。
-- 只处理 channel='ONLINE'：MANUAL 的 6 条是商家真名（王芳/李伟/赵敏/陈刚/刘洋/alan），一条都不动。
-- 每条 UPDATE 后紧跟 SELECT ROW_COUNT()，同一连接取值（跨连接会返 -1）。

START TRANSACTION;

-- A) 系统兜底串 LensCabin会员XXXX → NULL，显示层走手机尾号
UPDATE lc_store_member
   SET name = NULL, updated_at = NOW()
 WHERE channel = 'ONLINE'
   AND name LIKE 'LensCabin会员%';
SELECT 'A 兜底串置空' AS step, ROW_COUNT() AS affected;

-- B) 用户自称昵称（Zero1 / 微信用户）→ 迁到 wechat_nickname，name 置空
--    用 id 白名单，范围可审计，避免误伤将来商家手工填过的 ONLINE 会员
UPDATE lc_store_member
   SET wechat_nickname = name, name = NULL, updated_at = NOW()
 WHERE id IN (2, 20)
   AND (wechat_nickname IS NULL OR wechat_nickname = '');
SELECT 'B 昵称迁槽' AS step, ROW_COUNT() AS affected;

-- C) lc_user 里的兜底昵称同样清掉（小程序「我的」页读 lc_user.nickname）
UPDATE lc_user
   SET nickname = NULL
 WHERE nickname LIKE 'LensCabin会员%';
SELECT 'C lc_user 兜底昵称' AS step, ROW_COUNT() AS affected;

COMMIT;

-- 迁移后快照
SELECT id, channel, name, wechat_nickname, phone FROM lc_store_member ORDER BY id;
