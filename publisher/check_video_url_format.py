import pymysql

conn = pymysql.connect(host='localhost', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', db='lenscabin_com', charset='utf8mb4')
cursor = conn.cursor(pymysql.cursors.DictCursor)

cursor.execute("SELECT id, platform, video_url FROM lc_ai_publish_task WHERE status='PUBLISHED' ORDER BY id DESC LIMIT 3")
print('=== 成功任务的视频URL格式 ===')
for row in cursor.fetchall():
    print(f'  id={row["id"]} {row["platform"]}: {row["video_url"]}')

cursor.close()
conn.close()
