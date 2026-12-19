# -*- coding: utf-8 -*-
"""查 lc_category 数据 + 店铺装修表结构"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)
sql = """
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e "
SELECT id, name, image_url, category_type, sort_order, status, site_id FROM lc_category ORDER BY sort_order LIMIT 30;
SELECT '---lc_store_decoration---' AS x;
DESC lc_store_decoration;
SELECT id, site_id, title, config_json FROM lc_store_decoration LIMIT 10;
SELECT '---lc_store_content---' AS x;
DESC lc_store_content;
SELECT id, site_id, content_type, title, image_url FROM lc_store_content LIMIT 10;
"
"""
i,o,e = ssh.exec_command(sql)
print("STDOUT:\n" + o.read().decode("utf-8","replace"))
print("STDERR:\n" + e.read().decode("utf-8","replace"))
ssh.close()
