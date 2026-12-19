-- 为内容生产流水线表增加用户选题字段
ALTER TABLE lc_ai_content_pipeline ADD COLUMN selected_topic TEXT COMMENT '用户选择的选题' AFTER step1_review_note;
