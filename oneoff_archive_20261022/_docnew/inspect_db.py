# -*- coding: utf-8 -*-
import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def run(sql, t=30):
    cmd = 'mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e "' + sql + '" 2>/dev/null'
    i, o, e = ssh.exec_command(cmd, timeout=t)
    return o.read().decode('utf-8', 'replace')

print('=== lc_product 表结构 ===')
print(run('SHOW COLUMNS FROM lc_product;'))
print('=== 4个unsplash商品当前数据 ===')
print(run('SELECT id, name, main_image, images FROM lc_product WHERE id IN (1,4,7,14);'))
print('=== lc_store_decoration 表结构 ===')
print(run('SHOW COLUMNS FROM lc_store_decoration;'))
print('=== lc_store_decoration store_id=1 数据 ===')
print(run('SELECT * FROM lc_store_decoration WHERE store_id=1;'))
ssh.close()
print('DONE')
