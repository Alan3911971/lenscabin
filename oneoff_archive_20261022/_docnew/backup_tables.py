# -*- coding: utf-8 -*-
import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def run(cmd, t=60):
    i, o, e = ssh.exec_command(cmd, timeout=t)
    out = o.read().decode('utf-8', 'replace')
    err = e.read().decode('utf-8', 'replace')
    return out, err

# 1. 确保备份目录存在
out, err = run('mkdir -p /opt/lenscabin/backup && ls /opt/lenscabin/backup | tail -5')
print('backup dir:', out.strip(), err.strip())

# 2. 备份 lc_merchant_product 全表
out, err = run('mysqldump -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com lc_merchant_product > /opt/lenscabin/backup/lc_merchant_product_bak_20260925_audit.sql 2>/dev/null && wc -l /opt/lenscabin/backup/lc_merchant_product_bak_20260925_audit.sql')
print('backup merchant_product:', out.strip(), err.strip())

# 3. 备份 lc_store_decoration 全表
out, err = run('mysqldump -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com lc_store_decoration > /opt/lenscabin/backup/lc_store_decoration_bak_20260925_audit.sql 2>/dev/null && wc -l /opt/lenscabin/backup/lc_store_decoration_bak_20260925_audit.sql')
print('backup store_decoration:', out.strip(), err.strip())

ssh.close()
print('DONE')
