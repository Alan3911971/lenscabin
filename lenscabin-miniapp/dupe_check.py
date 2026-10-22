# -*- coding: utf-8 -*-
import pymysql, json

conn = pymysql.connect(host='121.229.160.2', port=3306, user='lenscabin_com',
                       password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}', database='lenscabin_com', charset='utf8mb4')
cur = conn.cursor()
cur.execute("SELECT COUNT(*) FROM lc_user")
print('total users:', cur.fetchone()[0])
cur.execute("""SELECT phone, COUNT(*) c, MIN(id) min_id, GROUP_CONCAT(id) ids
               FROM lc_user WHERE phone IS NOT NULL AND phone <> ''
               GROUP BY phone HAVING COUNT(*) > 1 ORDER BY c DESC LIMIT 20""")
rows = cur.fetchall()
print('dup phone groups:', len(rows))
for r in rows:
    print('phone=%s count=%d min_id=%d ids=%s' % (r[0], r[1], r[2], r[3]))
# 索引检查
cur.execute("SHOW INDEX FROM lc_user WHERE Key_name='idx_phone'")
print('existing idx_phone:', cur.fetchall())
cur.close(); conn.close()
