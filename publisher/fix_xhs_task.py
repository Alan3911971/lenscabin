import pymysql
conn = pymysql.connect(host='localhost', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', database='lenscabin_com')
cursor = conn.cursor()
# 更新任务11的video_url为正确的HTTP地址
sql = "UPDATE lc_ai_publish_task SET video_url = %s, status = 'PENDING' WHERE id = 11"
video_url = '/merchant/ai-files/videos/1/20260917/b9d4ffcaccee45e986d69b5feb09fab1.mp4'
cursor.execute(sql, (video_url,))
conn.commit()
print('Updated task 11, rows:', cursor.rowcount)
conn.close()
