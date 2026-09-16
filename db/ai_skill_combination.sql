-- 技能组合表
CREATE TABLE IF NOT EXISTS lc_ai_skill_combination (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    combination_id VARCHAR(64) NOT NULL UNIQUE COMMENT '组合ID',
    name VARCHAR(128) NOT NULL COMMENT '组合名称',
    description VARCHAR(512) COMMENT '组合描述',
    category VARCHAR(64) COMMENT '分类',
    steps TEXT COMMENT '步骤定义（JSON数组，每个步骤包含skillId/inputTemplate/description）',
    status TINYINT DEFAULT 1 COMMENT '状态：1启用，0禁用',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_category (category),
    INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI技能组合表';

-- 技能组合执行日志表
CREATE TABLE IF NOT EXISTS lc_ai_skill_combination_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    combination_id VARCHAR(64) NOT NULL COMMENT '组合ID',
    store_id BIGINT COMMENT '门店ID',
    user_id BIGINT COMMENT '用户ID',
    user_input TEXT COMMENT '用户原始输入',
    final_output TEXT COMMENT '最终输出',
    step_outputs TEXT COMMENT '各步骤输出（JSON）',
    status VARCHAR(20) DEFAULT 'PENDING' COMMENT '状态：PENDING/RUNNING/SUCCESS/FAILED',
    error_message TEXT COMMENT '错误信息',
    duration_ms BIGINT COMMENT '执行时长（毫秒）',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_combination (combination_id),
    INDEX idx_store (store_id),
    INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI技能组合执行日志表';
