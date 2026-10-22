# -*- coding: utf-8 -*-
"""写入小程序 appid/secret 到生产库并验证"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, t=30):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    try: out = o.read().decode('utf-8','replace')
    except Exception: out='(timeout)'
    print('>>>',cmd); print(out.strip()[-900:]); print()

# 1. 更新配置
run("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"UPDATE lc_store_wechat_config SET mini_app_id='wx9f54c7127b829f57', mini_app_secret='f6ddb887d9f14cb3113d5225bcee60c8' WHERE store_id=1;\" 2>/dev/null")
# 2. 确认
run("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"SELECT store_id, mini_app_id, mini_app_secret FROM lc_store_wechat_config WHERE store_id=1;\" 2>/dev/null")
ssh.close()
print("OK")
