# -*- coding: utf-8 -*-
"""查生产库：风格/分类相关表及图片字段"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)
sql = """
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e "
SHOW TABLES LIKE 'lc_%category%';
SHOW TABLES LIKE 'lc_%style%';
SHOW TABLES LIKE 'lc_%type%';
SELECT TABLE_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='lenscabin_com' AND COLUMN_NAME LIKE '%image%' GROUP BY TABLE_NAME;
"
"""
i,o,e = ssh.exec_command(sql)
print("STDOUT:\n" + o.read().decode("utf-8","replace"))
print("STDERR:\n" + e.read().decode("utf-8","replace"))
ssh.close()
