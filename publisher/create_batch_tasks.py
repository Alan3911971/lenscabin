import pymysql
import uuid

conn = pymysql.connect(host='localhost', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', db='lenscabin_com', charset='utf8mb4')
cursor = conn.cursor()

platforms = ['抖音', '快手', '小红书', '哔哩哔哩', '头条号', '视频号']
title = '批量测试-工厂直销眼镜99元'
description = '工厂直销品牌眼镜：工厂直供价，品质保障，用坏保修、不满意包退；主打高性价比与售后无忧，价格99元平价眼镜'
video_url = '/opt/lenscabin/uploads/ai/videos/1/20260917/b9d4ffcaccee45e986d69b5feb09fab1.mp4'

for platform in platforms:
    task_id = uuid.uuid4().hex[:32]
    sql = "INSERT INTO lc_ai_publish_task (task_id, store_id, platform, video_url, title, description, status, created_at) VALUES (%s, 1, %s, %s, %s, %s, 'PENDING', NOW())"
    cursor.execute(sql, (task_id, platform, video_url, title, description))

conn.commit()
print(f'创建了 {len(platforms)} 个批量任务')

cursor.execute('SELECT id, platform, status FROM lc_ai_publish_task WHERE title = %s', (title,))
for row in cursor.fetchall():
    print(f'  id={row[0]} {row[1]} {row[2]}')

cursor.close()
conn.close()
