# -*- coding: utf-8 -*-
"""插入/更新 store_id=1 的已发布装修配置（styleCategories 4项）"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)
cfg = """{"styleCategories":[{"id":1,"name":"光学镜架","image":"https://lenscabin.com/uploads/categories/cat_optical.jpg","sort":1},{"id":2,"name":"太阳镜","image":"https://lenscabin.com/uploads/categories/cat_sunglass.jpg","sort":2},{"id":3,"name":"蓝光防护","image":"https://lenscabin.com/uploads/categories/cat_blue.jpg","sort":3},{"id":4,"name":"儿童眼镜","image":"https://lenscabin.com/uploads/categories/cat_kids.jpg","sort":4}]}"""
cfg = cfg.replace("'", "\\'")
sql = f"""
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e "
INSERT INTO lc_store_decoration (store_id, template_name, layout_config, primary_color, secondary_color, background_color, home_modules, status, published_at, created_at, updated_at)
VALUES (1, '2026默认版', '{cfg}', '#2563EB', '#7C3AED', '#F8FAFC', '{{\\"banner\\":true,\\"categories\\":true,\\"recommend\\":true}}', 'PUBLISHED', NOW(), NOW(), NOW());
SELECT id, store_id, template_name, status, LEFT(layout_config,200) AS cfg FROM lc_store_decoration;
"
"""
i,o,e = ssh.exec_command(sql)
print("STDOUT:\n" + o.read().decode("utf-8","replace"))
print("STDERR:\n" + e.read().decode("utf-8","replace"))
ssh.close()
