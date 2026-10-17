-- GEO 工单闭环增量：让诊断结论能落成可读工单（2026-10-15）
-- title=结论标题  level=HIGH/MID  page=处理跳转页
-- 非破坏性：仅 ADD COLUMN，老数据不受影响
ALTER TABLE lc_geo_issue ADD COLUMN title varchar(128) DEFAULT NULL COMMENT '工单标题（诊断结论）' AFTER project_id;
ALTER TABLE lc_geo_issue ADD COLUMN level varchar(16) DEFAULT NULL COMMENT 'HIGH/MID' AFTER title;
ALTER TABLE lc_geo_issue ADD COLUMN page varchar(32) DEFAULT NULL COMMENT '处理跳转页：questions/knowledge/sources/inspect/diagnose' AFTER level;
-- 去重键：同一项目同一结论不重复建单
ALTER TABLE lc_geo_issue ADD COLUMN issue_key varchar(64) DEFAULT NULL COMMENT '去重键 projectId+title 哈希' AFTER page;
CREATE INDEX idx_issue_key ON lc_geo_issue (project_id, issue_key);
SELECT COLUMN_NAME, COLUMN_TYPE FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA='lenscabin_com' AND TABLE_NAME='lc_geo_issue'
   AND COLUMN_NAME IN ('title','level','page','issue_key');
