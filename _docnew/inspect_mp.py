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

print('=== lc_merchant_product main_image 相关列 ===')
print(run("SHOW COLUMNS FROM lc_merchant_product LIKE '%image%';"))
print('=== lc_merchant_product 全部商品 ===')
print(run('SELECT id, name, type, main_image, is_hot, is_new, is_recommend, status FROM lc_merchant_product ORDER BY id;'))
print('=== 检查站内图是否存在 ===')
for p in ['/uploads/round_229.jpg', '/uploads/cat_226.jpg', '/uploads/pilot_rayban.jpg', '/uploads/half_mykita.jpg']:
    print(run('SELECT "' + p + '" AS img, COUNT(*) AS hits FROM lc_merchant_product WHERE main_image LIKE "%' + p + '%";'))
ssh.close()
print('DONE')
