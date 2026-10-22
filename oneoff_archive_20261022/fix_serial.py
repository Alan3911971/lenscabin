import pymysql

conn = pymysql.connect(
    host='localhost',
    user='lenscabin_com',
    password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}',
    database='lenscabin_com',
    charset='utf8mb4'
)

cursor = conn.cursor()
cursor.execute("UPDATE lc_site_pay_config SET wx_serial_no = '5d73457d99d5bd23d86c2afcd73ad0fd08a1dbda' WHERE site_id = 1")
conn.commit()
print("更新成功")
cursor.close()
conn.close()
