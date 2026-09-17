INSERT INTO lc_ai_publish_task (task_id, store_id, platform, video_url, title, description, status, result, created_at, updated_at)
VALUES ('CP23A3EDBE', 1, '视频号', '/merchant/ai-files/videos/1/20260917/4f192c50983448c7aebe4eb48a0151b4.mp4', '高级感眼镜合集 3副气质开挂', 'Agent自动上传测试', 'PENDING', '任务已创建，等待agent执行', NOW(), NOW());
SELECT id, platform, status FROM lc_ai_publish_task ORDER BY id DESC LIMIT 3;
