# -*- coding: utf-8 -*-
"""清理联调测试数据(带前后核查)"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sql = """
-- 前核查
SELECT 'BEFORE' AS phase;
SELECT (SELECT COUNT(*) FROM lc_store_refund WHERE id=17) AS refund17,
       (SELECT COUNT(*) FROM lc_spectacle_order WHERE id=103) AS order103,
       (SELECT COUNT(*) FROM lc_order WHERE id=97) AS order97,
       (SELECT COUNT(*) FROM lc_store_quota_purchase WHERE id=4) AS purchase4,
       (SELECT COUNT(*) FROM lc_quota_consumption WHERE id BETWEEN 98 AND 101) AS cons98_101,
       (SELECT COUNT(*) FROM lc_tryon_record WHERE id=96) AS tryon96,
       (SELECT CONCAT(balance,'/',total_recharged,'/',total_consumed) FROM lc_store_quota_tryon WHERE store_id=1) AS quota;

-- 清理
DELETE FROM lc_store_refund WHERE id=17;
DELETE FROM lc_spectacle_order WHERE id=103;
DELETE FROM lc_order WHERE id=97;
DELETE FROM lc_store_quota_purchase WHERE id=4;
DELETE FROM lc_quota_consumption WHERE id BETWEEN 98 AND 101;
DELETE FROM lc_tryon_record WHERE id=96;
UPDATE lc_store_quota_tryon SET balance=644, total_recharged=700, total_consumed=56 WHERE store_id=1;

-- 后核查
SELECT 'AFTER' AS phase;
SELECT (SELECT COUNT(*) FROM lc_store_refund WHERE id=17) AS refund17,
       (SELECT COUNT(*) FROM lc_spectacle_order WHERE id=103) AS order103,
       (SELECT COUNT(*) FROM lc_order WHERE id=97) AS order97,
       (SELECT COUNT(*) FROM lc_store_quota_purchase WHERE id=4) AS purchase4,
       (SELECT COUNT(*) FROM lc_quota_consumption WHERE id BETWEEN 98 AND 101) AS cons98_101,
       (SELECT COUNT(*) FROM lc_tryon_record WHERE id=96) AS tryon96,
       (SELECT CONCAT(balance,'/',total_recharged,'/',total_consumed) FROM lc_store_quota_tryon WHERE store_id=1) AS quota;
"""
sftp = ssh.open_sftp()
with sftp.file('/tmp/clean1.sql', 'w') as f:
    f.write(sql)
sftp.close()
stdin, stdout, stderr = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/clean1.sql 2>&1", timeout=60)
stdout.channel.recv_exit_status()
out = stdout.read().decode('utf-8', 'replace')
with open(r'D:\workspace-java\lenscabin-platform\_e2e\clean_after.txt', 'w', encoding='utf-8') as f:
    f.write(out)
print("DONE")
ssh.close()
