INSERT INTO lc_ai_publish_task (platform, title, description, video_url, status, created_at, updated_at)
VALUES ('抖音', '早八多睡10分钟⏰黑框眼镜戴出松弛感', '打工人早八必备！黑框眼镜戴出松弛感，多睡10分钟也能美美出门。', '/merchant/ai-files/videos/1/20260917/b9d4ffcaccee45e986d69b5feb09fab1.mp4', 'PENDING', NOW(), NOW());
SELECT id, platform, title, status FROM lc_ai_publish_task ORDER BY id DESC LIMIT 1;
