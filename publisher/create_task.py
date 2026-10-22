import pymysql
conn = pymysql.connect(host='localhost', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', database='lenscabin_com')
cursor = conn.cursor()
sql = "INSERT INTO lc_ai_publish_task (platform, title, video_url, status, created_at) VALUES ('抖音', '指挥Agent操作演示-工厂直销眼镜99元', '/opt/lenscabin/uploads/ai/videos/1/20260917/b9d4ffcaccee45e986d69b5feb09fab1.mp4', 'PENDING', NOW())"
cursor.execute(sql)
conn.commit()
print('Task ID:', cursor.lastrowid)
conn.close()
