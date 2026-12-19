# -*- coding: utf-8 -*-
import paramiko, os

LOCAL = r'D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar'
REMOTE = '/opt/lenscabin/mod-site-api.jar'

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

def run(cmd, timeout=120):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode('utf-8', errors='ignore')
    err = stderr.read().decode('utf-8', errors='ignore')
    if out.strip():
        print(out.strip()[-500:])
    if err.strip():
        print(f'[stderr] {err.strip()[-200:]}')

print(f'local size: {os.path.getsize(LOCAL)}')
sftp = ssh.open_sftp()
sftp.put(LOCAL, REMOTE + '.new')
sftp.close()
print('upload done')

run('cp %s %s.bak-$(date +%%Y%%m%%d-%%H%%M%%S)' % (REMOTE, REMOTE))
run('mv %s.new %s' % (REMOTE, REMOTE))
run('ls -la %s' % REMOTE)
# api is managed by systemd (lenscabin-api)
run('systemctl restart lenscabin-api 2>&1; sleep 12; systemctl is-active lenscabin-api')
ssh.close()
print('STAGE1_DONE')
