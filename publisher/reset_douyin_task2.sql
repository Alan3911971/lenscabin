UPDATE lc_ai_publish_task SET status='PENDING', error_msg=NULL WHERE id=1;
SELECT id, platform, title, status FROM lc_ai_publish_task WHERE id=1;
