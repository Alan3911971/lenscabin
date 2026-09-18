import pymysql
conn=pymysql.connect(host='127.0.0.1',user='lenscabin_com',password='3jDKD2z5Y8j6yEcS',database='lenscabin_com')
cur=conn.cursor()
cur.execute('SELECT id,store_id,platform,account_name,status,last_active_at,bind_at FROM lc_platform_account')
for r in cur.fetchall(): print(r)
conn.close()
