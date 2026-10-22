import pymysql

conn = pymysql.connect(host='localhost', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', db='lenscabin_com', charset='utf8mb4')
cursor = conn.cursor(pymysql.cursors.DictCursor)

cursor.execute("SELECT id, platform, status, result FROM lc_ai_publish_task WHERE title LIKE '%批量测试%'")
print('=== 批量任务状态和错误信息 ===')
for row in cursor.fetchall():
    print(f'  id={row["id"]} {row["platform"]} {row["status"]}')
    print(f'    错误: {row["result"][:200] if row["result"] else "无"}')
    print()

cursor.close()
conn.close()
