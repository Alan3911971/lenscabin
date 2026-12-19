-- ============================================================
-- GEO 生成式引擎优化 · 建表脚本
-- 目标库：lenscabin_com（生产 MySQL 5.7）
-- 约定：沿用 lc_ 前缀；软删用 deleted TINYINT DEFAULT 0；
--       MySQL 5.7 无 ADD COLUMN IF NOT EXISTS，改造类 DDL 需先人工确认列不存在。
-- ⚠️ 执行前必须先备份：mysqldump -ulenscabin_com -plenscabin_com lenscabin_com > bak_geo_$(date +%Y%m%d).sql
-- ============================================================

-- ---------- 1. GEO 项目 ----------
CREATE TABLE IF NOT EXISTS `lc_geo_project` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `project_code` VARCHAR(32) NOT NULL COMMENT '项目编码，如 GEO202610001',
  `store_id` BIGINT DEFAULT NULL COMMENT '关联门店 lc_store.id',
  `brand_name` VARCHAR(128) NOT NULL COMMENT '品牌名（大模型检索判定用）',
  `brand_alias` VARCHAR(255) DEFAULT NULL COMMENT '别名/简称，JSON 数组，用于提及判定',
  `industry` VARCHAR(64) DEFAULT NULL COMMENT '行业',
  `service_area` VARCHAR(128) DEFAULT NULL COMMENT '服务地域',
  `package_type` VARCHAR(8) DEFAULT 'B' COMMENT '套餐档位 A/B/C（服务配置，非计费）',
  `target_models` VARCHAR(255) DEFAULT NULL COMMENT '监测模型 JSON 数组 doubao/wenxin/qwen/deepseek',
  `start_date` DATE DEFAULT NULL,
  `end_date` DATE DEFAULT NULL COMMENT '标准周期 3 个月',
  `status` VARCHAR(16) DEFAULT 'RUNNING' COMMENT 'RUNNING/PAUSED/FINISHED',
  `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_project_code` (`project_code`),
  KEY `idx_store` (`store_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GEO 项目';

-- ---------- 2. 品牌结构化知识库 ----------
CREATE TABLE IF NOT EXISTS `lc_geo_knowledge` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `project_id` BIGINT NOT NULL,
  `module_code` VARCHAR(16) NOT NULL COMMENT 'BASE基础实体/CAPABILITY能力矩阵/CASE案例库/HONOR荣誉资质/FAQ问答',
  `title` VARCHAR(255) NOT NULL COMMENT '条目标题',
  `content` TEXT COMMENT '结构化内容 JSON',
  `question_id` BIGINT DEFAULT NULL COMMENT 'FAQ 模块关联的问句 id',
  `version` INT DEFAULT 1 COMMENT '版本号',
  `status` VARCHAR(16) DEFAULT 'DRAFT' COMMENT 'DRAFT草稿/CONFIRMED已确认（未确认条目禁止被稿件引用）',
  `confirmed_by` VARCHAR(64) DEFAULT NULL COMMENT '客户确认人',
  `confirmed_at` DATETIME DEFAULT NULL,
  `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_project_module` (`project_id`, `module_code`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GEO 品牌结构化知识库（第四步）';

-- ---------- 3. 行业真实问句词库 ----------
CREATE TABLE IF NOT EXISTS `lc_geo_question` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `project_id` BIGINT NOT NULL,
  `question` VARCHAR(512) NOT NULL COMMENT '用户原始自然问句（GEO 面向 RAG，必须是完整问句）',
  `category` VARCHAR(16) DEFAULT NULL COMMENT 'SELECTION选型/COMPARE对比/PITFALL避坑/KNOWLEDGE能力科普',
  `heat_score` INT DEFAULT 0 COMMENT '热度打分 0-100',
  `priority` VARCHAR(8) DEFAULT 'P2' COMMENT 'P0/P1/P2',
  `source_channel` VARCHAR(32) DEFAULT NULL COMMENT '来源：模型对话/搜索下拉/社群/客服历史',
  `bound_article_id` BIGINT DEFAULT NULL COMMENT '已绑定稿件',
  `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_project_cat` (`project_id`, `category`),
  KEY `idx_heat` (`heat_score`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GEO 问句词库（第二步）';

-- ---------- 4. 信源库 ----------
CREATE TABLE IF NOT EXISTS `lc_geo_source` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `platform_name` VARCHAR(64) NOT NULL COMMENT '信源平台名',
  `source_type` VARCHAR(16) DEFAULT NULL COMMENT 'MEDIA媒体号/INDUSTRY行业站/QA问答社区/WECHAT公众号/WHITEPAPER白皮书/VIDEO短视频',
  `weight` INT DEFAULT 50 COMMENT '信源权重 0-100',
  `fit_content_type` VARCHAR(128) DEFAULT NULL COMMENT '适配内容类型',
  `target_models` VARCHAR(255) DEFAULT NULL COMMENT '适配模型 JSON 数组（豆包偏好案例/文心偏好权威/通义偏好白皮书/DeepSeek偏好深度）',
  `publish_mode` VARCHAR(16) DEFAULT 'MANUAL' COMMENT 'API/SCRIPT/MANUAL',
  `account_bound` VARCHAR(128) DEFAULT NULL COMMENT '已绑账号标识',
  `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_type` (`source_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GEO 信源库（第三步）';

-- ---------- 5. GEO 稿件 ----------
CREATE TABLE IF NOT EXISTS `lc_geo_article` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `project_id` BIGINT NOT NULL,
  `question_id` BIGINT DEFAULT NULL COMMENT '绑定问句（每篇稿件对应一条高频问句）',
  `pipeline_id` BIGINT DEFAULT NULL COMMENT '关联 lc_ai_content_pipeline.id',
  `title` VARCHAR(255) DEFAULT NULL,
  `content` MEDIUMTEXT COMMENT '稿件正文',
  `semantic_fingerprint` VARCHAR(128) DEFAULT NULL COMMENT '语义指纹（向量序列化），用于语义级去重',
  `status` VARCHAR(16) DEFAULT 'DRAFT' COMMENT 'DRAFT/REVIEW/PUBLISHED',
  `publish_url` VARCHAR(512) DEFAULT NULL COMMENT '信源发布链接',
  `published_at` DATETIME DEFAULT NULL,
  `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_project_status` (`project_id`, `status`),
  KEY `idx_fingerprint` (`semantic_fingerprint`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GEO 稿件（第五步）';

-- ---------- 6. 巡检批次 ----------
CREATE TABLE IF NOT EXISTS `lc_geo_inspect_run` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `project_id` BIGINT NOT NULL,
  `round_no` INT DEFAULT 1 COMMENT '第几轮巡检',
  `model_list` VARCHAR(255) DEFAULT NULL COMMENT '本轮模型 JSON 数组',
  `question_count` INT DEFAULT 0,
  `status` VARCHAR(16) DEFAULT 'RUNNING' COMMENT 'RUNNING/DONE/FAILED',
  `started_at` DATETIME DEFAULT NULL,
  `finished_at` DATETIME DEFAULT NULL,
  `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
  `deleted` TINYINT DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_project_round` (`project_id`, `round_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GEO 巡检批次（第一步/第六步）';

-- ---------- 7. 巡检明细（全部效果数据的原子来源） ----------
CREATE TABLE IF NOT EXISTS `lc_geo_inspect_result` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `run_id` BIGINT NOT NULL,
  `project_id` BIGINT NOT NULL,
  `model` VARCHAR(32) NOT NULL COMMENT 'doubao/wenxin/qwen/deepseek',
  `question` VARCHAR(512) NOT NULL,
  `mentioned` TINYINT DEFAULT 0 COMMENT '是否提及品牌名',
  `recommended` TINYINT DEFAULT 0 COMMENT '是否列入推荐名单',
  `rank_position` INT DEFAULT NULL COMMENT '推荐位次',
  `cited_sources` TEXT COMMENT '回答引用的信源 JSON 数组',
  `competitor_hits` TEXT COMMENT '命中的竞品名 JSON 数组',
  `raw_answer` MEDIUMTEXT COMMENT '模型原始回答（合规存储，注意各家 ToS）',
  `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_run_model` (`run_id`, `model`),
  KEY `idx_project_mr` (`project_id`, `mentioned`, `recommended`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GEO 巡检明细（提及率/推荐率唯一数据源）';

-- ---------- 8. 未收录修复工单 ----------
CREATE TABLE IF NOT EXISTS `lc_geo_issue` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `article_id` BIGINT DEFAULT NULL,
  `inspect_result_id` BIGINT DEFAULT NULL,
  `project_id` BIGINT NOT NULL,
  `reason` VARCHAR(32) DEFAULT NULL COMMENT 'WEIGHT信源权重不足/STRUCTURE结构问题/CONFLICT知识库冲突/ALGO算法变动',
  `action` TEXT COMMENT '修复动作',
  `status` VARCHAR(16) DEFAULT 'OPEN' COMMENT 'OPEN/FIXING/RETESTED/CLOSED',
  `retest_result` VARCHAR(64) DEFAULT NULL COMMENT '复测结果',
  `fixed_at` DATETIME DEFAULT NULL,
  `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_project_status` (`project_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GEO 未收录修复工单（第六步）';

-- ---------- 9. GEO 线索（归因核心） ----------
CREATE TABLE IF NOT EXISTS `lc_geo_lead` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `project_id` BIGINT NOT NULL,
  `store_id` BIGINT DEFAULT NULL,
  `source_model` VARCHAR(32) DEFAULT NULL COMMENT '来源大模型',
  `source_question` VARCHAR(512) DEFAULT NULL COMMENT '用户原始搜索问句',
  `utm_source` VARCHAR(64) DEFAULT NULL,
  `utm_campaign` VARCHAR(128) DEFAULT NULL,
  `landing_url` VARCHAR(512) DEFAULT NULL,
  `visitor_id` VARCHAR(64) DEFAULT NULL,
  `name` VARCHAR(64) DEFAULT NULL,
  `phone` VARCHAR(32) DEFAULT NULL,
  `wechat` VARCHAR(64) DEFAULT NULL,
  `intent_level` VARCHAR(8) DEFAULT 'L2' COMMENT 'L1高/L2中/L3低',
  `status` VARCHAR(16) DEFAULT 'NEW' COMMENT 'NEW/FOLLOWING/ARRIVED/DEAL',
  `assigned_to` VARCHAR(64) DEFAULT NULL,
  `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_project_model` (`project_id`, `source_model`),
  KEY `idx_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GEO 线索与归因（第七步）';

-- ---------- 10. 竞品名单（第一步竞品调研） ----------
CREATE TABLE IF NOT EXISTS `lc_geo_competitor` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `project_id` BIGINT NOT NULL,
  `competitor_name` VARCHAR(128) NOT NULL COMMENT '竞品名（用于同批问句的对照检索）',
  `note` VARCHAR(255) DEFAULT NULL,
  `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
  `deleted` TINYINT DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GEO 竞品名单（第一步）';

-- ---------- 11. 发布排期表（第三步交付物） ----------
CREATE TABLE IF NOT EXISTS `lc_geo_publish_plan` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `project_id` BIGINT NOT NULL,
  `source_id` BIGINT DEFAULT NULL COMMENT '信源 lc_geo_source.id',
  `article_id` BIGINT DEFAULT NULL,
  `content_type` VARCHAR(64) DEFAULT NULL COMMENT '稿件类型',
  `plan_date` DATE DEFAULT NULL COMMENT '计划发布日期',
  `expect_weight` INT DEFAULT NULL COMMENT '预期信源权重',
  `status` VARCHAR(16) DEFAULT 'PLANNED' COMMENT 'PLANNED/PUBLISHED',
  `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_project_date` (`project_id`, `plan_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GEO 信源发布排期（第三步）';

-- ============================================================
-- 存量改造（⚠️ MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS，执行前先确认列不存在）
-- 建议：先 SHOW COLUMNS FROM <表> LIKE '<列名>'; 为空再执行。
-- ============================================================

-- 12. 内容流水线支持 GEO 模式（第五步复用五步流水线）
-- ALTER TABLE `lc_ai_content_pipeline`
--   ADD COLUMN `mode` VARCHAR(16) DEFAULT 'VIDEO' COMMENT 'VIDEO/GEO' AFTER `task_id`;

-- 13. GEO 稿件绑定流水线（若 lc_geo_article.pipeline_id 需反查，可加）
-- ALTER TABLE `lc_ai_content_pipeline`
--   ADD COLUMN `geo_article_id` BIGINT DEFAULT NULL COMMENT '关联 GEO 稿件' AFTER `mode`;

-- 14. 线索表补一个外部来源标记（如 lc_wx_contact 复用为线索承载）
-- ALTER TABLE `lc_wx_contact`
--   ADD COLUMN `utm_source` VARCHAR(64) DEFAULT NULL,
--   ADD COLUMN `utm_campaign` VARCHAR(128) DEFAULT NULL,
--   ADD COLUMN `source_model` VARCHAR(32) DEFAULT NULL;
