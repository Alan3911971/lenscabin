-- 为内容生产流水线表增加第5步（视频脚本）字段
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step5_input TEXT COMMENT '步骤5输入' AFTER step4_review_note;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step5_output TEXT COMMENT '步骤5输出（视频脚本结果）' AFTER step5_input;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step5_status VARCHAR(20) DEFAULT 'PENDING' COMMENT '步骤5状态' AFTER step5_output;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step5_review_note TEXT COMMENT '步骤5审核意见' AFTER step5_status;
