-- 流水线任务增加多平台发布字段
ALTER TABLE lc_ai_content_pipeline
  ADD COLUMN publish_platforms VARCHAR(255) NULL COMMENT '已发布/目标平台（逗号分隔）' AFTER publish_status,
  ADD COLUMN publish_result TEXT NULL COMMENT '最近一次发布结果JSON（平台/状态/消息）' AFTER publish_platforms;
