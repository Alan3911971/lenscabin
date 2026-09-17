UPDATE lc_ai_publish_task SET status='PUBLISHED', result='历史记录：该视频已于 2026-09-17 12:19 通过浏览器模拟人工发布到抖音（审核中）。防重复：同视频同平台禁止再次发布。' WHERE id=1;
SELECT id,task_id,platform,status,result FROM lc_ai_publish_task;
