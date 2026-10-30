-- =============================================================================
-- Agent 地基 · 数据库变更
-- 日期：2026-10-31
-- 配套：docs/实现落地_20261031_Agent地基与第1批Bot.md
--
-- ── 先说结论（不要跳过这一段）──────────────────────────────────────────
-- 生产实际生效的是 **ddl-auto=update**，不是源码 application-prod.yml 里写的 validate。
-- 证据：命令行显式覆盖了配置
--   merchant: ExecStart 带 --spring.jpa.hibernate.ddl-auto=update
--   admin   : /opt/lenscabin/config/application-admin-prod.yml  -> ddl-auto: update
--   factory : /opt/lenscabin/config/application-factory-prod.yml -> ddl-auto: update
-- 所以下面第 2 项（parent_id）部署后会被 JPA 自动加上，**不手工执行也能跑**。
--
-- 但建议手工预置，理由：UPDATE 模式是在**应用启动时**执行的在线 DDL。
-- 这次同时要给 merchant 和 admin 两个服务部署，两者都会想去改同一张表，
-- 并发 DDL 在大表上可能互相锁等待。预置就是把这个竞态消掉。
-- =============================================================================


-- ────────────────────────────────────────────────────────────────────
-- 1. lc_agent_state —— Bot 的机器状态表（必须）
--
-- 用途：Bot 记忆三件套里的「表」这一层。
--   文件 = 人类资产（草稿/名单/成品）｜表 = 机器状态（并发安全）｜台账 = 不可变审计
-- 典型内容：某会员上次联系时间、Bot 跑到第几步、当日累计动作数（额度账本的雏形）。
--
-- 正常情况下 AgentStateStore 的 @PostConstruct 会用 CREATE TABLE IF NOT EXISTS 自动建。
-- 这里提供给「应用账号没有 DDL 权限」的环境手工预置。
-- 表结构必须与 AgentStateStore.ensureTable() 完全一致，两边不许漂移。
-- ────────────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS lc_agent_state (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    bot_code VARCHAR(50) NOT NULL,
    state_key VARCHAR(100) NOT NULL,
    state_val VARCHAR(500),
    state_num BIGINT NOT NULL DEFAULT 0,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_agent_state (store_id, bot_code, state_key),
    INDEX idx_updated (updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;


-- ────────────────────────────────────────────────────────────────────
-- 2. lc_agent_task.parent_id —— 总管家派单树（可选预置）
--
-- 没有这一列时，一次「店长一句话 → 总管家 → 3 个专业 Bot」在库里留下 4 条互不关联的行：
-- 既答不了「这次嘱托总共花了多少」，也答不了「是哪个 Bot 拖了后腿」。
--
-- 注意 MySQL 5.7 **不支持 ADD COLUMN IF NOT EXISTS**。
-- 重复执行会报 duplicate column name，那是预期行为，直接跳过即可。
-- ────────────────────────────────────────────────────────────────────
ALTER TABLE lc_agent_task ADD COLUMN parent_id BIGINT NULL COMMENT '父任务ID，总管家委派时填写';
ALTER TABLE lc_agent_task ADD INDEX idx_agent_task_parent (parent_id);


-- ────────────────────────────────────────────────────────────────────
-- 3. per-run 成本归因 —— 不需要建表，只需要部署后回填
--
-- lc_quota_consumption 一直有 ref_id 列，但 ModelRouterService 从来没往里写值。
-- 本次改动把 taskId 透传进去写 ref_id，**没有新增任何列**。
--
-- 历史数据补不回来（当时没记录，无法倒推），但从本次部署起，每次数字员工任务
-- 都会带上 ref_id = lc_agent_task.id，于是「改 Bot 之后有没有变好」第一次有基线。
-- ────────────────────────────────────────────────────────────────────

-- 部署后用它验证归因是否真的通了（任何一行 model_tokens 为 NULL 都说明没通）：
--   SELECT t.id, t.agent_type, t.parent_id, t.status,
--          COUNT(c.id) AS calls, SUM(c.model_tokens) AS tokens
--   FROM lc_agent_task t
--   LEFT JOIN lc_quota_consumption c ON c.ref_id = t.id AND c.source = 'AGENT'
--   WHERE t.created_at >= '2026-10-31'
--   GROUP BY t.id, t.agent_type, t.parent_id, t.status
--   ORDER BY t.id DESC LIMIT 20;

-- 判据：calls = 0 说明 ref_id 没写入，回头查 ModelRouterService 有没有走
-- 带 refId 的重载（AgentEngine.callModel 必须传 req.taskId）。
-- =============================================================================
