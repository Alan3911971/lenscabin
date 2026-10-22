import pymysql
import uuid
conn = pymysql.connect(host='localhost', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', database='lenscabin_com')
cursor = conn.cursor()
task_id = str(uuid.uuid4())[:32]
sql = "INSERT INTO lc_ai_publish_task (task_id, store_id, platform, title, video_url, status, created_at) VALUES (%s, 1, '小红书', '小红书自动发布测试-工厂直销眼镜99元', '/opt/lenscabin/uploads/ai/videos/1/20260917/b9d4ffcaccee45e986d69b5feb09fab1.mp4', 'PENDING', NOW())"
cursor.execute(sql, (task_id,))
conn.commit()
print('Task ID:', cursor.lastrowid)
print('task_id:', task_id)
conn.close()
