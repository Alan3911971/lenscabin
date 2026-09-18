import pymysql
conn = pymysql.connect(host='127.0.0.1', user='lenscabin_com', password='3jDKD2z5Y8j6yEcS', database='lenscabin_com')
cur = conn.cursor()
cur.execute("SELECT config_key, config_value FROM lc_saas_config WHERE config_key LIKE 'ai.video%' OR config_key LIKE 'ai.%model%'")
for r in cur.fetchall():
    print(r[0], '=', r[1])
conn.close()
