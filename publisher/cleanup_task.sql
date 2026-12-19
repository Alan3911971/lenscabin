DELETE FROM lc_ai_publish_task WHERE id=7 AND platform='视频号' AND status='AWAIT_CONFIRM';
SELECT id, platform, status FROM lc_ai_publish_task ORDER BY id;
