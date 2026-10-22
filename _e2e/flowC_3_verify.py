# -*- coding: utf-8 -*-
"""验证流程C：试戴记录+扣费明细"""
import paramiko
sql = """SELECT store_id, balance, total_consumed, total_recharged FROM lc_store_quota_tryon WHERE store_id=1;
SELECT id, store_id, quota_type, tryon_count, source, remark, created_at FROM lc_quota_consumption ORDER BY id DESC LIMIT 8;
SELECT id, customer_id, store_id, source, device_sn, frame_id, frame_name, result_image IS NOT NULL AS has_result, created_at FROM lc_tryon_record ORDER BY id DESC LIMIT 5;
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/qc1.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/qc1.sql 2>&1", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
