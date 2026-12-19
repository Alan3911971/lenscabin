ALTER TABLE lc_ai_content_pipeline
  ADD COLUMN video_url VARCHAR(500) NULL COMMENT '生成视频URL' AFTER image_urls,
  ADD COLUMN video_status VARCHAR(20) DEFAULT 'NONE' COMMENT '视频状态 NONE/GENERATING/SUCCESS/FAILED' AFTER video_url,
  ADD COLUMN video_task_id VARCHAR(128) NULL COMMENT '视频生成任务ID' AFTER video_status;
