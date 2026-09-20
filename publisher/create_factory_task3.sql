INSERT INTO lc_ai_publish_task (task_id, store_id, platform, title, description, video_url, status)
VALUES (REPLACE(UUID(), '-', ''), 1, '抖音', '工厂直销品牌眼镜：99元平价眼镜，品质保障用坏保修', '工厂直供价，品质保障，用坏保修、不满意包退！主打高性价比与售后无忧，99元平价眼镜，面向注重品质与实惠的消费者。内容突出工厂直销省中间商、保修包退承诺、佩戴舒适时尚百搭。', '/merchant/ai-files/videos/1/20260917/b9d4ffcaccee45e986d69b5feb09fab1.mp4', 'PENDING');
SELECT id, platform, title, status FROM lc_ai_publish_task ORDER BY id DESC LIMIT 1;
