import pymysql
conn = pymysql.connect(host='localhost', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', database='lenscabin_com')
cursor = conn.cursor()
sql = "UPDATE lc_ai_publish_task SET status = %s WHERE id = 11"
cursor.execute(sql, ('PENDING',))
conn.commit()
print('Updated rows:', cursor.rowcount)
conn.close()
