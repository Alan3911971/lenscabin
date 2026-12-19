-- =============================================================================
-- AI 模型网关 · 建表脚本
-- 日期：2026-10-27　作者：架构设计轮
-- 环境：MySQL 5.7（生产 lenscabin_com）／utf8mb4／InnoDB
--
-- 【执行顺序铁律】
--   本脚本必须在「上传新 jar」之前执行。
--   原因：mod-admin / mod-site-api / mod-merchant 的 application-prod.yml 全部是
--         hibernate.ddl-auto: validate —— 表/列不存在时服务直接启动失败（不是建表）。
--   回滚：先回退 jar，再考虑删表。只删表不回 jar 会导致服务起不来。
--
-- 【幂等性】
--   MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS，故：
--   · 新建表统一用 CREATE TABLE IF NOT EXISTS（可重复执行）
--   · 加列统一用下面第 6 段的存储过程 guard（查 information_schema 再 ALTER）
-- =============================================================================

SET NAMES utf8mb4;

-- -----------------------------------------------------------------------------
-- 1. lc_ai_provider　厂商注册表
--    一家厂商一行。密钥本体不落此表，只存 lc_saas_config 的 key 名（secret_ref）。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `lc_ai_provider` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `provider_key` VARCHAR(60)  NOT NULL COMMENT '唯一标识：volc_ark / volc_cv / zy_agg / ali_wanx',
  `name`        VARCHAR(120) NOT NULL COMMENT '显示名：火山方舟 / 智云聚合 / 阿里百炼',
  `protocol`    VARCHAR(40)  NOT NULL COMMENT '适配器协议：volc_cv_async|volc_ark_image|openai_images|openai_chat|custom',
  `base_url`    VARCHAR(300) DEFAULT NULL,
  `auth_type`   VARCHAR(30)  NOT NULL DEFAULT 'bearer' COMMENT 'bearer|aksk_v4|none',
  `secret_ref`  VARCHAR(120) DEFAULT NULL COMMENT '指向 lc_saas_config.config_key，例如 ai.cred.volc_ark_1',
  `extra_json`  TEXT         COMMENT '协议私有参数：region/serviceName/req_key/defaultHeaders 等',
  `status`      VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE|DISABLED',
  `priority`    INT          NOT NULL DEFAULT 100 COMMENT '同能力兜底排序（越小越前）',
  `remark`      VARCHAR(500) DEFAULT NULL,
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_provider_key` (`provider_key`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 模型厂商注册表';

-- -----------------------------------------------------------------------------
-- 2. lc_ai_model　模型（部署）
--    一家厂商下 N 个模型/接入点。这是「选不同模型」的落点。
--    request_template / response_map 为空的，走该 protocol 的内置默认实现；
--    非空的，由 CustomTemplateAdapter 渲染，做到「配就能接新厂商，无需改代码」。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `lc_ai_model` (
  `id`               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `provider_id`      BIGINT UNSIGNED NOT NULL,
  `model_code`       VARCHAR(150) NOT NULL COMMENT '厂商侧真实 ID：doubao-seedream-4-5-xxx / ep-xxxx / deepseek-chat',
  `display_name`     VARCHAR(150) DEFAULT NULL,
  `capability`       VARCHAR(40)  NOT NULL COMMENT 'IMAGE_EDIT|IMAGE_GEN|TEXT_CHAT|TEXT_JSON|VISION_ANALYZE',
  `request_template` MEDIUMTEXT   COMMENT 'JSON 请求体模板，占位符 {{prompt}} {{image1}} {{image2}} {{size}} {{model}}',
  `response_map`     VARCHAR(300) DEFAULT NULL COMMENT '取图 JSONPath，如 $.data[0].url / $.output.results[0].url',
  `token_cost`       BIGINT       NOT NULL DEFAULT 0 COMMENT '每次成功调用折算 token（按次计费口径；PER_TOKEN 线留 0）',
  `unit_price`       DECIMAL(12,6) DEFAULT NULL COMMENT '厂商真实单价（元/次 或 元/千token），仅成本报表用',
  `prepay_max_tokens` INT         NOT NULL DEFAULT 0 COMMENT '文本线预扣上限（即 max_tokens 上限）；0=按次计费不用',
  `price_in_per_m`   DECIMAL(10,4) DEFAULT NULL COMMENT '输入单价 元/百万 token（成本报表）',
  `price_out_per_m`  DECIMAL(10,4) DEFAULT NULL COMMENT '输出单价 元/百万 token（成本报表）',
  `max_concurrency`  INT          NOT NULL DEFAULT 0 COMMENT '并发硬上限；0=按 max_rps。OmniRoute poolSize=1 必须填 1',
  `timeout_ms`       INT          NOT NULL DEFAULT 60000 COMMENT '单次超时',
  `max_rps`          INT          NOT NULL DEFAULT 10 COMMENT '单机限流（信号量）',
  `weight`           INT          NOT NULL DEFAULT 100 COMMENT '同 priority 加权随机',
  `status`           VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE|DISABLED',
  `remark`           VARCHAR(500) DEFAULT NULL,
  `created_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_provider_model` (`provider_id`, `model_code`),
  KEY `idx_cap_status` (`capability`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 模型/部署注册表';

-- -----------------------------------------------------------------------------
-- 3. lc_ai_route　路由链（一个业务场景一条）
--    mode=SHADOW 时只统计不切流（灰度期用），ACTIVE 才真正降级。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `lc_ai_route` (
  `id`                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `route_key`            VARCHAR(60) NOT NULL COMMENT '业务场景键：tryon.image_edit / token.chat / token.json',
  `capability`           VARCHAR(40) NOT NULL,
  `biz_line`             VARCHAR(20) NOT NULL DEFAULT 'TRYON' COMMENT 'TRYON=试戴(图生图) | TOKEN=通用token(文本/多模态)。两条线互不共享路由链',
  `billing_mode`         VARCHAR(20) NOT NULL DEFAULT 'PER_CALL' COMMENT 'PER_CALL=按次固定token | PER_TOKEN=按真实usage多退少补',
  `mode`                 VARCHAR(20) NOT NULL DEFAULT 'SHADOW' COMMENT 'SHADOW|ACTIVE',
  `max_attempts`         INT         NOT NULL DEFAULT 3 COMMENT '链上最多尝试几家',
  `deadline_ms`          INT         NOT NULL DEFAULT 25000 COMMENT '整条链的总预算（向下传递）',
  `stream_enabled`       TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '是否走流式（文本线开）',
  `first_token_timeout_ms` INT       NOT NULL DEFAULT 0 COMMENT '首 token 超时阈值；0=不启用。流式下比总超时更早发现问题',
  `agent_type`           VARCHAR(30) DEFAULT NULL COMMENT '记账用，写入 lc_quota_consumption.agent_type（TRYON/GEO/CONTENT/CHAT）',
  `allow_cross_provider` TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '是否允许跨厂商降级',
  `status`               VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  `remark`               VARCHAR(500) DEFAULT NULL,
  `created_at`           DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`           DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_route_key` (`route_key`),
  KEY `idx_biz_line` (`biz_line`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 路由链定义';

-- -----------------------------------------------------------------------------
-- 4. lc_ai_route_item　路由链候选（顺序 + 权重）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `lc_ai_route_item` (
  `id`         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `route_id`   BIGINT UNSIGNED NOT NULL,
  `model_id`   BIGINT UNSIGNED NOT NULL,
  `priority`   INT    NOT NULL DEFAULT 0 COMMENT '0=主用，1=次备，2=兜底',
  `weight`     INT    NOT NULL DEFAULT 100,
  `enabled`    TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_route_model` (`route_id`, `model_id`),
  KEY `idx_route_pri` (`route_id`, `priority`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 路由链候选模型';

-- -----------------------------------------------------------------------------
-- 5. lc_ai_model_health　健康快照
--    运行时状态以 JVM 内存为准（无锁、快）；本表每 60s 落一次给后台看板读。
--    多实例各自覆盖写自己那份需加 instance_id —— 当前单机四服务共用一库，
--    由各服务实例 ID 区分：instance_id = hostname:port。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `lc_ai_model_health` (
  `model_id`       BIGINT UNSIGNED NOT NULL,
  `instance_id`    VARCHAR(80)  NOT NULL DEFAULT 'default',
  `state`          VARCHAR(20)  NOT NULL DEFAULT 'CLOSED' COMMENT 'CLOSED|OPEN|HALF_OPEN',
  `consec_fail`    INT          NOT NULL DEFAULT 0,
  `window_total`   INT          NOT NULL DEFAULT 0 COMMENT '近 60s 调用数',
  `window_fail`    INT          NOT NULL DEFAULT 0,
  `success_rate`   DECIMAL(5,4) NOT NULL DEFAULT 1.0000,
  `p95_ms`         INT          NOT NULL DEFAULT 0,
  `open_until`     DATETIME     DEFAULT NULL,
  `last_error_code` VARCHAR(40) DEFAULT NULL,
  `last_error_msg` VARCHAR(500) DEFAULT NULL,
  `last_probe_at`  DATETIME     DEFAULT NULL,
  `updated_at`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`model_id`, `instance_id`),
  KEY `idx_state` (`state`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 模型健康快照（60s 落盘）';

-- -----------------------------------------------------------------------------
-- 6. lc_ai_call_log 扩列（幂等 guard）
--    现有表只有 site_id/model_name/call_type/cost/request_body/response_body/status。
--    补 provider/model/route/耗时/错误码/token，才能做到「一张台账查清这次是谁花的钱」。
-- -----------------------------------------------------------------------------
DROP PROCEDURE IF EXISTS `sp_add_ai_call_log_cols`;
DELIMITER $$
CREATE PROCEDURE `sp_add_ai_call_log_cols`()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'lc_ai_call_log' AND COLUMN_NAME = 'call_id') THEN
    ALTER TABLE `lc_ai_call_log`
      ADD COLUMN `call_id`      VARCHAR(40)  DEFAULT NULL COMMENT '幂等键，一次调用一个',
      ADD COLUMN `provider_key` VARCHAR(60)  DEFAULT NULL,
      ADD COLUMN `model_code`   VARCHAR(150) DEFAULT NULL,
      ADD COLUMN `route_key`    VARCHAR(60)  DEFAULT NULL,
      ADD COLUMN `attempt_no`   TINYINT      NOT NULL DEFAULT 1 COMMENT '第几次尝试',
      ADD COLUMN `latency_ms`   INT          NOT NULL DEFAULT 0,
      ADD COLUMN `error_code`   VARCHAR(40)  DEFAULT NULL COMMENT 'AUTH|RATE_LIMIT|QUOTA|BAD_REQUEST|UPSTREAM|TIMEOUT|CONTENT_REJECT|EMPTY_RESULT',
      ADD COLUMN `token_cost`   BIGINT       NOT NULL DEFAULT 0,
      ADD COLUMN `store_id`     BIGINT       DEFAULT NULL,
      ADD UNIQUE KEY `uk_call_id` (`call_id`),
      ADD KEY `idx_store_created` (`store_id`, `created_at`),
      ADD KEY `idx_provider_created` (`provider_key`, `created_at`);
  END IF;
END$$
DELIMITER ;
CALL `sp_add_ai_call_log_cols`();
DROP PROCEDURE IF EXISTS `sp_add_ai_call_log_cols`;

-- -----------------------------------------------------------------------------
-- 6b. 业务线字段扩列（幂等）
--     为什么需要：上面全是 CREATE TABLE IF NOT EXISTS —— 若表已建过（先跑过一次 DDL），
--     新增的 biz_line / billing_mode 等列不会自动补上，服务起来会直接报未知列。
--     MySQL 5.7 没有 ADD COLUMN IF NOT EXISTS，只能靠 information_schema 判断。
-- -----------------------------------------------------------------------------
DROP PROCEDURE IF EXISTS `sp_ap_add_col`;
DELIMITER $$
CREATE PROCEDURE `sp_ap_add_col`(IN tbl VARCHAR(64), IN col VARCHAR(64), IN ddl VARCHAR(500))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl AND COLUMN_NAME = col) THEN
    SET @s = CONCAT('ALTER TABLE `', tbl, '` ADD COLUMN ', ddl);
    PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
  END IF;
END$$
DELIMITER ;

-- 模型表：计费口径分家的字段
CALL `sp_ap_add_col`('lc_ai_model','prepay_max_tokens','`prepay_max_tokens` INT NOT NULL DEFAULT 0 COMMENT ''文本线预扣上限；0=按次计费不用'' AFTER `unit_price`');
CALL `sp_ap_add_col`('lc_ai_model','price_in_per_m','`price_in_per_m` DECIMAL(10,4) DEFAULT NULL COMMENT ''输入单价 元/百万token'' AFTER `prepay_max_tokens`');
CALL `sp_ap_add_col`('lc_ai_model','price_out_per_m','`price_out_per_m` DECIMAL(10,4) DEFAULT NULL COMMENT ''输出单价 元/百万token'' AFTER `price_in_per_m`');
CALL `sp_ap_add_col`('lc_ai_model','max_concurrency','`max_concurrency` INT NOT NULL DEFAULT 0 COMMENT ''并发硬上限；0=按max_rps。OmniRoute填1'' AFTER `price_out_per_m`');

-- 路由表：业务线 + 计费方式
CALL `sp_ap_add_col`('lc_ai_route','biz_line','`biz_line` VARCHAR(20) NOT NULL DEFAULT ''TRYON'' COMMENT ''TRYON|TOKEN'' AFTER `capability`');
CALL `sp_ap_add_col`('lc_ai_route','billing_mode','`billing_mode` VARCHAR(20) NOT NULL DEFAULT ''PER_CALL'' COMMENT ''PER_CALL|PER_TOKEN'' AFTER `biz_line`');
CALL `sp_ap_add_col`('lc_ai_route','stream_enabled','`stream_enabled` TINYINT(1) NOT NULL DEFAULT 0 COMMENT ''是否流式'' AFTER `deadline_ms`');
CALL `sp_ap_add_col`('lc_ai_route','first_token_timeout_ms','`first_token_timeout_ms` INT NOT NULL DEFAULT 0 COMMENT ''首token超时；0=不启用'' AFTER `stream_enabled`');
CALL `sp_ap_add_col`('lc_ai_route','agent_type','`agent_type` VARCHAR(30) DEFAULT NULL COMMENT ''写入 lc_quota_consumption.agent_type'' AFTER `first_token_timeout_ms`');

DROP PROCEDURE IF EXISTS `sp_ap_add_col`;

-- 已有路由链按业务线打标（按 capability 推断，避免历史数据 biz_line 全默认成 TRYON）
UPDATE `lc_ai_route` SET `biz_line`='TOKEN', `billing_mode`='PER_TOKEN'
 WHERE `capability` IN ('TEXT_CHAT','TEXT_JSON','VISION_ANALYZE') AND `biz_line`='TRYON';
UPDATE `lc_ai_route` SET `biz_line`='TRYON', `billing_mode`='PER_CALL'
 WHERE `capability` IN ('IMAGE_EDIT','IMAGE_GEN');

-- -----------------------------------------------------------------------------
-- 7. 种子数据：把现有三家厂商先登记进去（密钥仍留在 lc_saas_config / lc_volc_account，
--    这里只写 secret_ref 指向，避免密钥二次落库）
--    注意：model_code 必须以「生产实际在跑的」为准，先用下面占位，
--          P0 上线前用 scripts/migrate_geo_provider_to_ai_gateway.py 从现网配置覆盖。
-- -----------------------------------------------------------------------------
INSERT INTO `lc_ai_provider` (`provider_key`,`name`,`protocol`,`base_url`,`auth_type`,`secret_ref`,`extra_json`,`status`,`remark`)
VALUES
 ('volc_ark','火山方舟','volc_ark_image','https://ark.cn-beijing.volces.com/api/v3/images/generations','bearer','ai.cred.volc_ark_1',NULL,'ACTIVE','方舟 Bearer 同步出图，主用'),
 ('zy_agg','智云聚合（TokenHub）','openai_images','https://aigw.telecomjs.com/v1/images/generations','bearer','ai.cred.zy_agg_1','{"watermark":false}','ACTIVE','OpenAI Images 兼容，勿传 watermark/image_weight，网关自动注入'),
 ('volc_cv','火山视觉（CV）','volc_cv_async','https://visual.volcengineapi.com','aksk_v4',NULL,'{"region":"cn-north-1","serviceName":"cv","req_key":"seededit_v3.0","apiVersion":"2022-08-31"}','DISABLED','AK/SK V4 签名 + 提交轮询；凭据来自 lc_volc_account')
ON DUPLICATE KEY UPDATE `name`=VALUES(`name`), `protocol`=VALUES(`protocol`);

-- 模型与路由链在 P0 由迁移脚本按现网真实 model_code 生成，此处不硬编码，
-- 避免把「本地以为的模型名」写成生产事实（火山裸模型名已停用，必须 ep-xxxx）。
