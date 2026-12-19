-- ============================================================
-- 创作流水线 P0 整改（第1轮）迁移脚本  ——  MySQL 5.7 语法
-- 目标库：lenscabin_com     表：lc_ai_content_pipeline
-- 说明：脚本第一步即建备份表，出问题可整表回滚
-- ============================================================

-- 0. 备份
DROP TABLE IF EXISTS lc_ai_content_pipeline_bak_20261008;
CREATE TABLE lc_ai_content_pipeline_bak_20261008 AS SELECT * FROM lc_ai_content_pipeline;

-- 1. 新增字段：失败重跑次数 + 最近错误原因
ALTER TABLE lc_ai_content_pipeline
    ADD COLUMN retry_count INT NOT NULL DEFAULT 0 COMMENT '失败重跑次数' AFTER publish_result;
ALTER TABLE lc_ai_content_pipeline
    ADD COLUMN last_error VARCHAR(500) NULL COMMENT '最近一次失败原因(步骤+摘要)' AFTER retry_count;

-- 2. 存量清洗：剥离成对思维链 <think>…</think>
--    5.7 没有 REGEXP_REPLACE，用 LOCATE + SUBSTRING 逐块剥离；多块时重复执行几次即可
UPDATE lc_ai_content_pipeline SET
    step1_output = NULLIF(TRIM(CONCAT(IFNULL(SUBSTRING(step1_output, 1, LOCATE('<think>', step1_output) - 1), ''),
                                      IFNULL(SUBSTRING(step1_output, LOCATE('</think>', step1_output) + 8), ''))), ''),
    step2_output = NULLIF(TRIM(CONCAT(IFNULL(SUBSTRING(step2_output, 1, LOCATE('<think>', step2_output) - 1), ''),
                                      IFNULL(SUBSTRING(step2_output, LOCATE('</think>', step2_output) + 8), ''))), ''),
    step3_output = NULLIF(TRIM(CONCAT(IFNULL(SUBSTRING(step3_output, 1, LOCATE('<think>', step3_output) - 1), ''),
                                      IFNULL(SUBSTRING(step3_output, LOCATE('</think>', step3_output) + 8), ''))), ''),
    step4_output = NULLIF(TRIM(CONCAT(IFNULL(SUBSTRING(step4_output, 1, LOCATE('<think>', step4_output) - 1), ''),
                                      IFNULL(SUBSTRING(step4_output, LOCATE('</think>', step4_output) + 8), ''))), ''),
    step5_output = NULLIF(TRIM(CONCAT(IFNULL(SUBSTRING(step5_output, 1, LOCATE('<think>', step5_output) - 1), ''),
                                      IFNULL(SUBSTRING(step5_output, LOCATE('</think>', step5_output) + 8), ''))), ''),
    final_content = NULLIF(TRIM(CONCAT(IFNULL(SUBSTRING(final_content, 1, LOCATE('<think>', final_content) - 1), ''),
                                       IFNULL(SUBSTRING(final_content, LOCATE('</think>', final_content) + 8), ''))), '')
WHERE CONCAT(IFNULL(step1_output,''), IFNULL(step2_output,''), IFNULL(step3_output,''),
             IFNULL(step4_output,''), IFNULL(step5_output,''), IFNULL(final_content,'')) LIKE '%<think>%'
  AND CONCAT(IFNULL(step1_output,''), IFNULL(step2_output,''), IFNULL(step3_output,''),
             IFNULL(step4_output,''), IFNULL(step5_output,''), IFNULL(final_content,'')) LIKE '%</think>%';

-- 2b. 再跑一遍（同一个输出里有多段 think 的情况）
UPDATE lc_ai_content_pipeline SET
    step1_output = NULLIF(TRIM(CONCAT(IFNULL(SUBSTRING(step1_output, 1, LOCATE('<think>', step1_output) - 1), ''),
                                      IFNULL(SUBSTRING(step1_output, LOCATE('</think>', step1_output) + 8), ''))), ''),
    step5_output = NULLIF(TRIM(CONCAT(IFNULL(SUBSTRING(step5_output, 1, LOCATE('<think>', step5_output) - 1), ''),
                                      IFNULL(SUBSTRING(step5_output, LOCATE('</think>', step5_output) + 8), ''))), ''),
    final_content = NULLIF(TRIM(CONCAT(IFNULL(SUBSTRING(final_content, 1, LOCATE('<think>', final_content) - 1), ''),
                                       IFNULL(SUBSTRING(final_content, LOCATE('</think>', final_content) + 8), ''))), '')
WHERE CONCAT(IFNULL(step1_output,''), IFNULL(step5_output,''), IFNULL(final_content,'')) LIKE '%<think>%'
  AND CONCAT(IFNULL(step1_output,''), IFNULL(step5_output,''), IFNULL(final_content,'')) LIKE '%</think>%';

-- 2c. 未闭合的 <think>（模型被截断）：从 <think> 起全部丢弃，只保留前面的正文
UPDATE lc_ai_content_pipeline SET
    step1_output = NULLIF(TRIM(SUBSTRING(step1_output, 1, LOCATE('<think>', step1_output) - 1)), ''),
    step2_output = NULLIF(TRIM(SUBSTRING(step2_output, 1, LOCATE('<think>', step2_output) - 1)), ''),
    step3_output = NULLIF(TRIM(SUBSTRING(step3_output, 1, LOCATE('<think>', step3_output) - 1)), ''),
    step4_output = NULLIF(TRIM(SUBSTRING(step4_output, 1, LOCATE('<think>', step4_output) - 1)), ''),
    step5_output = NULLIF(TRIM(SUBSTRING(step5_output, 1, LOCATE('<think>', step5_output) - 1)), ''),
    final_content = NULLIF(TRIM(SUBSTRING(final_content, 1, LOCATE('<think>', final_content) - 1)), '')
WHERE CONCAT(IFNULL(step1_output,''), IFNULL(step2_output,''), IFNULL(step3_output,''),
             IFNULL(step4_output,''), IFNULL(step5_output,''), IFNULL(final_content,'')) LIKE '%<think>%'
  AND CONCAT(IFNULL(step1_output,''), IFNULL(step2_output,''), IFNULL(step3_output,''),
             IFNULL(step4_output,''), IFNULL(step5_output,''), IFNULL(final_content,'')) NOT LIKE '%</think>%';

-- 3. 补 final_content：五步已完成但 final_content 为空的历史任务
UPDATE lc_ai_content_pipeline
SET final_content = step5_output
WHERE (final_content IS NULL OR final_content = '')
  AND step5_output IS NOT NULL AND step5_output <> ''
  AND status IN ('COMPLETED', 'PUBLISHED');

-- 4. 修状态机脏数据：某步失败/清空后，下游步骤仍停在 APPROVED/REVIEW
UPDATE lc_ai_content_pipeline
SET step3_status = 'PENDING', step3_output = NULL, step3_review_note = '',
    step4_status = 'PENDING', step4_output = NULL, step4_review_note = '',
    step5_status = 'PENDING', step5_output = NULL, step5_review_note = ''
WHERE step2_status = 'FAILED' AND step3_status IN ('APPROVED', 'REVIEW', 'AUTO_APPROVED', 'EDITED');

UPDATE lc_ai_content_pipeline
SET step4_status = 'PENDING', step4_output = NULL, step4_review_note = '',
    step5_status = 'PENDING', step5_output = NULL, step5_review_note = ''
WHERE step3_status = 'FAILED' AND step4_status IN ('APPROVED', 'REVIEW', 'AUTO_APPROVED', 'EDITED');

UPDATE lc_ai_content_pipeline
SET step5_status = 'PENDING', step5_output = NULL, step5_review_note = ''
WHERE step4_status = 'FAILED' AND step5_status IN ('APPROVED', 'REVIEW', 'AUTO_APPROVED', 'EDITED');

-- 5. 校验（执行后人工看一眼：final_head 不应再出现思考过程，retry_count/last_error 列存在）
SELECT id, task_id, status, current_step,
       step1_status, step2_status, step3_status, step4_status, step5_status,
       retry_count, last_error,
       LEFT(IFNULL(final_content,''), 60) AS final_head
FROM lc_ai_content_pipeline ORDER BY id;
