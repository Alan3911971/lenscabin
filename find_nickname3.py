# -*- coding: utf-8 -*-
import paramiko

HOST = "121.229.160.2"
PORT = 5366
USER = "root"
KEY = r"C:\Users\Administrator\.ssh\prod_deploy_key"
DB = "lenscabin_com"
DB_USER = "lenscabin_com"
DB_PASS = "${DB_PASSWORD:CHANGE_ME_SEE_SERVER}"

sql = "SHOW COLUMNS FROM lc_store_member LIKE '%nick%';\nSELECT id, nickname, openid FROM lc_store_member WHERE nickname='头像闭环测试';\nSHOW COLUMNS FROM lc_user LIKE '%nick%';\nSELECT id, nickname FROM lc_user WHERE nickname='头像闭环测试';\nSELECT id, nickname FROM lc_customer_profile WHERE nickname='头像闭环测试';\n"

client = paramiko.SSHClient()
client.set_missing_host_key_policy(paramiko.AutoAddPolicy())
client.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)
cmd = "mysql -u%s -p'%s' %s -e \"%s\"" % (DB_USER, DB_PASS, DB, sql)
stdin, stdout, stderr = client.exec_command(cmd, timeout=60)
out = stdout.read().decode("utf-8", "ignore")
err = stderr.read().decode("utf-8", "ignore")
print("OUT:", out.strip())
print("ERR:", err.strip()[:800])
client.close()
