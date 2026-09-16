-- 营销技能配置表
CREATE TABLE IF NOT EXISTS lc_ai_marketing_skill (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    skill_id VARCHAR(64) NOT NULL UNIQUE COMMENT '技能ID',
    skill_name VARCHAR(128) NOT NULL COMMENT '技能名称',
    skill_description VARCHAR(512) COMMENT '技能描述',
    category VARCHAR(64) NOT NULL COMMENT '分类（文案与内容/转化与落地页/SEO与搜索/广告与投放/增长与留存/定价与优惠/销售与渠道/其他营销）',
    system_prompt TEXT COMMENT '系统提示词',
    input_params TEXT COMMENT '输入参数（JSON数组）',
    output_formats TEXT COMMENT '输出格式（JSON数组）',
    priority INT DEFAULT 1 COMMENT '优先级',
    status TINYINT DEFAULT 1 COMMENT '状态：1启用，0禁用',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_category (category),
    INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI营销技能配置表';
