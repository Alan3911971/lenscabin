import pymysql
conn = pymysql.connect(host='127.0.0.1', user='lenscabin_com', password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', database='lenscabin_com')
cur = conn.cursor()
cur.execute("UPDATE lc_saas_config SET config_value='doubao-seedance-2-0-260128' WHERE config_key='ai.video.model'")
conn.commit()
cur.execute("SELECT config_key, config_value FROM lc_saas_config WHERE config_key='ai.video.model'")
print(cur.fetchone())
conn.close()
