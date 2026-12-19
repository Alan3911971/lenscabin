ALTER TABLE lc_ai_content_pipeline ADD COLUMN image_urls TEXT NULL COMMENT '产品图URL列表（逗号分隔）' AFTER selected_topic;
