-- 模拟人工发布任务表（agent 浏览器自动执行：上传→填表→待确认→发布→回写状态）
CREATE TABLE IF NOT EXISTS lc_ai_publish_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id VARCHAR(32) NOT NULL COMMENT '流水线任务号',
    store_id BIGINT NOT NULL COMMENT '门店ID',
    platform VARCHAR(20) NOT NULL COMMENT '发布平台: 抖音/快手/小红书/哔哩哔哩/头条号',
    video_url VARCHAR(500) NOT NULL COMMENT '视频永久链接',
    title VARCHAR(200) NOT NULL COMMENT '标题',
    description TEXT NULL COMMENT '正文描述',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING待执行/UPLOADED已上传/AWAIT_CONFIRM待确认/PUBLISHED已发布/FAILED失败',
    result TEXT NULL COMMENT '执行结果/错误信息',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_task_id (task_id),
    KEY idx_store_id (store_id),
    KEY idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='模拟人工发布任务';
