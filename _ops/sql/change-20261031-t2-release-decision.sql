-- =============================================================================
-- 变更编号：change-20261031-t2-release-decision
-- 对应任务：规矩文档「待办任务清单」T2　放行/驳回签字落库
-- 目标库：lenscabin_com（MySQL 5.7.44）
-- 变更类型：**仅 DDL，只新增表**，不改任何已有表结构（旧代码不读新表即无害）
-- 计划执行窗口：工作日 22:00-23:00（规范 §10.1）
-- 执行状态：**未执行**（脚本先入库，等窗口）
-- =============================================================================

-- ── 前置：变更前强制备份（规范 §6.2 步骤 1）──────────────────────────────
-- mysqldump --defaults-file=/root/.my.cnf --single-transaction --routines --triggers \
--   lenscabin_com > /opt/lenscabin/backup/db/db-lenscabin_com-$(date +%Y%m%d_%H%M%S).sql
-- 校验：grep -c '^CREATE TABLE' 备份文件 == information_schema 表数（当前 204）

CREATE TABLE IF NOT EXISTS lc_release_decision (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id       BIGINT       NOT NULL,
    item_kind      VARCHAR(20)  NOT NULL COMMENT 'content / video / shipment',
    item_id        VARCHAR(64)  NOT NULL COMMENT '放行台内部 id，如 content:12、video:35、shipment:98',
    decision       VARCHAR(20)  NOT NULL COMMENT 'RELEASE 放行 / REJECT 驳回',
    reviewer       VARCHAR(64)  NOT NULL COMMENT '签字人（后台登录账号）',
    reason         VARCHAR(500) NULL     COMMENT '驳回理由；放行时可为空',
    checked_fields VARCHAR(200) NULL     COMMENT '发货放行时人勾过的必核字段，逗号分隔',
    batch_seed     VARCHAR(32)  NULL     COMMENT '决策所属批次种子（审核日期），用于整批回溯',
    score          INT          NULL     COMMENT '决策当时的闸门分数（留证，便于事后判断阈值是否合适）',
    grade          VARCHAR(10)  NULL     COMMENT '决策当时的等级 GREEN/YELLOW/RED',
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,

    -- 生成列只对 RELEASE 有值，配合唯一索引做到「同一条只能被放行一次」，
    -- 同时允许多次驳回（驳回后产线修完再提交是新的一次判定）。
    released_key   VARCHAR(96) GENERATED ALWAYS AS (
        IF(decision = 'RELEASE', CONCAT(store_id, ':', item_kind, ':', item_id), NULL)
    ) STORED,

    UNIQUE KEY uk_released_once (released_key),
    KEY idx_decision_time (created_at),
    KEY idx_decision_reviewer (reviewer, created_at),
    KEY idx_decision_item (store_id, item_kind, item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='放行台签字台账：谁在何时放行/驳回了哪一条';

-- ── 执行后校验（四条必须全过）────────────────────────────────────────────
-- ① 表存在且列数正确
--   SELECT COUNT(*) FROM information_schema.COLUMNS
--    WHERE TABLE_SCHEMA='lenscabin_com' AND TABLE_NAME='lc_release_decision';   -- 期望 12
-- ② 唯一索引只有 uk_released_once（生成列）
--   SELECT INDEX_NAME, COLUMN_NAME FROM information_schema.STATISTICS
--    WHERE TABLE_SCHEMA='lenscabin_com' AND TABLE_NAME='lc_release_decision';
-- ③ 二次 RELEASE 必须被拦：插两条同 item 的 RELEASE，第二条应报 Duplicate entry
-- ④ 多次 REJECT 必须放行：插两条同 item 的 REJECT，必须都成功（NULL 不冲突）

-- ── 回滚（单向、安全）──────────────────────────────────────────────────
-- 该表只被新代码读取，回滚老 jar 后无人访问，删表即可：
--   DROP TABLE IF EXISTS lc_release_decision;
-- 注意：删表会丢失已有签字记录。若已产生真实签字，**先导出再删**：
--   mysqldump --defaults-file=/root/.my.cnf lenscabin_com lc_release_decision \
--     > /opt/lenscabin/backup/db/lc_release_decision-before-drop.sql

-- ── 执行记录（执行后填写，不填视为未执行）──────────────────────────────
-- 执行人：            （待填）
-- 执行时间：          （待填，必须落在工作日 22:00-23:00）
-- 变更前备份文件：    （待填）
-- 校验 ①②③④ 结果：  （待填）
