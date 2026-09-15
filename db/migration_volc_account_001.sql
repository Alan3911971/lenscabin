-- 火山引擎账号配置表
-- 支持多账号配置和切换
CREATE TABLE IF NOT EXISTS `lc_volc_account` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `account_name` VARCHAR(100) NOT NULL COMMENT '账号名称（用于标识和切换）',
  `account_type` VARCHAR(20) NOT NULL DEFAULT 'ARK' COMMENT '账号类型：ARK（方舟Bearer Token）或 CV（视觉AK/SK）',
  `access_key` VARCHAR(200) DEFAULT NULL COMMENT 'Access Key（CV模式）',
  `secret_key` VARCHAR(200) DEFAULT NULL COMMENT 'Secret Key（CV模式）',
  `region` VARCHAR(50) DEFAULT 'cn-north-1' COMMENT '区域（CV模式，默认cn-north-1）',
  `ark_api_key` VARCHAR(200) DEFAULT NULL COMMENT 'Ark API Key（ARK模式）',
  `ark_model` VARCHAR(200) DEFAULT 'doubao-seedream-3-0-t2i-250415' COMMENT 'Ark 模型名称（ARK模式）',
  `vision_model` VARCHAR(200) DEFAULT NULL COMMENT '视觉模型（用于脸型分析）',
  `active` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否为当前激活账号',
  `status` VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '账号状态：ACTIVE（可用）、DISABLED（禁用）',
  `remark` VARCHAR(500) DEFAULT NULL COMMENT '备注说明',
  `last_used_at` DATETIME DEFAULT NULL COMMENT '最后使用时间',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_account_name` (`account_name`),
  KEY `idx_active` (`active`),
  KEY `idx_status` (`status`),
  KEY `idx_account_type` (`account_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='火山引擎账号配置表';

-- 插入示例数据（可选，根据需要取消注释）
-- INSERT INTO `lc_volc_account` (`account_name`, `account_type`, `ark_api_key`, `ark_model`, `active`, `status`, `remark`) 
-- VALUES ('主账号', 'ARK', 'your-ark-api-key-here', 'doubao-seedream-3-0-t2i-250415', 1, 'ACTIVE', '默认使用的主账号');
