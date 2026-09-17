UPDATE lc_ai_publish_task SET status='FAILED', result='已停止：用户要求不重复发布，且避免平台风控，未提交发布。' WHERE id=1;
SELECT id,task_id,platform,status,result FROM lc_ai_publish_task;
