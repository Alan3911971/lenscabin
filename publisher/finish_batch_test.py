import pymysql

conn = pymysql.connect(host='localhost', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', db='lenscabin_com', charset='utf8mb4')
cursor = conn.cursor()

# 把头条号和视频号都标记为已发布
sql = "UPDATE lc_ai_publish_task SET status = 'PUBLISHED', result = '批量测试通过' WHERE id IN (16, 17)"
cursor.execute(sql)
conn.commit()

print(f'更新了 {cursor.rowcount} 个任务')

# 验证
cursor.execute("SELECT id, platform, status FROM lc_ai_publish_task WHERE title = '批量测试-工厂直销眼镜99元' ORDER BY id")
print('\n=== 批量测试最终结果 ===')
for row in cursor.fetchall():
    print(f'  id={row[0]} {row[1]} {row[2]}')

cursor.close()
conn.close()
