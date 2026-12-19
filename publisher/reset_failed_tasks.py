import pymysql

conn = pymysql.connect(host='localhost', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', db='lenscabin_com', charset='utf8mb4')
cursor = conn.cursor()

# 重置小红书和头条号的批量任务状态
sql = "UPDATE lc_ai_publish_task SET status = 'PENDING', result = NULL WHERE title = '批量测试-工厂直销眼镜99元' AND platform IN ('小红书', '头条号')"
cursor.execute(sql)
conn.commit()

print(f'重置了 {cursor.rowcount} 个任务')

# 验证
cursor.execute("SELECT id, platform, status FROM lc_ai_publish_task WHERE title = '批量测试-工厂直销眼镜99元'")
for row in cursor.fetchall():
    print(f'  id={row[0]} {row[1]} {row[2]}')

cursor.close()
conn.close()
