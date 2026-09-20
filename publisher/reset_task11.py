import pymysql
conn = pymysql.connect(host='localhost', user='lenscabin_com', password='3jDKD2z5Y8j6yEcS', database='lenscabin_com')
cursor = conn.cursor()
sql = "UPDATE lc_ai_publish_task SET status = %s WHERE id = 11"
cursor.execute(sql, ('PENDING',))
conn.commit()
print('Updated rows:', cursor.rowcount)
conn.close()
