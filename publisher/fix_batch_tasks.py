import pymysql

conn = pymysql.connect(host='localhost', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', db='lenscabin_com', charset='utf8mb4')
cursor = conn.cursor()

# 修改批量任务的视频URL为正确格式
sql = "UPDATE lc_ai_publish_task SET video_url = '/merchant/ai-files/videos/1/20260917/b9d4ffcaccee45e986d69b5feb09fab1.mp4', status = 'PENDING', result = NULL WHERE title = '批量测试-工厂直销眼镜99元'"
cursor.execute(sql)
conn.commit()

print(f'更新了 {cursor.rowcount} 个批量任务')

# 验证
cursor.execute("SELECT id, platform, status, video_url FROM lc_ai_publish_task WHERE title = '批量测试-工厂直销眼镜99元'")
for row in cursor.fetchall():
    print(f'  id={row[0]} {row[1]} {row[2]}')
    print(f'    video_url: {row[3]}')

cursor.close()
conn.close()
