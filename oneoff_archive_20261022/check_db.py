# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, t=30):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    try: out = o.read().decode('utf-8','replace')
    except Exception: out='(timeout)'
    print('>>>',cmd); print(out.strip()[-1200:]); print()

# 1. 查一个测试用户
run("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"SELECT id, phone, openid FROM lc_user WHERE role='CUSTOMER' ORDER BY id DESC LIMIT 3;\" 2>/dev/null")
# 2. 查地址表
run("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"SELECT id, site_id, user_id, consignee, phone FROM lc_address ORDER BY id DESC LIMIT 5;\" 2>/dev/null")
# 3. 查微信小程序配置
run("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"SELECT store_id, mini_app_id, mini_app_secret FROM lc_store_wechat_config WHERE store_id=1;\" 2>/dev/null")
ssh.close()
print("OK")
