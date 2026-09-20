INSERT INTO lc_ai_publish_task (task_id, store_id, platform, video_url, title, description, status)
VALUES ('bili-agent-test-01', 1, '哔哩哔哩', '/merchant/ai-files/videos/1/20260917/ca3b38db0efe46cf8848d744308b9a01.mp4', 'B站Agent上线实测-眼镜好物推荐', 'LensCabin AI发布执行器 B站Agent实测任务，验证上传填表存草稿闭环。', 'PENDING');
SELECT LAST_INSERT_ID() AS new_id;
SELECT id, platform, status, title FROM lc_ai_publish_task WHERE task_id='bili-agent-test-01';
