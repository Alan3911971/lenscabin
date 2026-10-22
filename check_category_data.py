# -*- coding: utf-8 -*-
"""查 lc_category 表结构和数据"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)
sql = """
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e "
DESC lc_category;
SELECT id, name, image, sort_order, status FROM lc_category LIMIT 50;
"
"""
i,o,e = ssh.exec_command(sql)
print("STDOUT:\n" + o.read().decode("utf-8","replace"))
print("STDERR:\n" + e.read().decode("utf-8","replace"))
ssh.close()
