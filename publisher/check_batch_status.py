import pymysql

conn = pymysql.connect(host='localhost', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', db='lenscabin_com', charset='utf8mb4')
cursor = conn.cursor()

cursor.execute("SELECT id, platform, status FROM lc_ai_publish_task WHERE title LIKE '%批量测试%'")
print('=== 批量任务状态 ===')
for row in cursor.fetchall():
    print(f'  id={row[0]} {row[1]} {row[2]}')

cursor.close()
conn.close()
