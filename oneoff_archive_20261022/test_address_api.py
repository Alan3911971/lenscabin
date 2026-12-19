# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, t=30):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    try: out = o.read().decode('utf-8','replace')
    except Exception: out='(timeout)'
    print('>>>',cmd); print(out.strip()[-800:]); print()

run('curl -s "http://localhost:8081/api/v1/addresses?userId=9"; echo')
body = '{"siteId":1,"userId":33,"consignee":"接口测试","phone":"13911112222","address":"苏州市工业园区","region":"江苏苏州","isDefault":false}'
run("curl -s -X POST http://localhost:8081/api/v1/addresses/save -H 'Content-Type: application/json' -d '" + body + "'; echo")
run("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e 'SELECT id, site_id, user_id, consignee, phone FROM lc_address ORDER BY id DESC LIMIT 5;' 2>/dev/null")
ssh.close()
print("OK")
