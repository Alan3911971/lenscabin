# -*- coding: utf-8 -*-
import paramiko, time, os

LOCAL = r'D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar'
REMOTE = '/opt/lenscabin/mod-admin.jar'

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

def run(cmd, timeout=60):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode('utf-8', errors='ignore')
    err = stderr.read().decode('utf-8', errors='ignore')
    if out.strip():
        print(out.strip()[-800:])
    if err.strip():
        print(f'[stderr] {err.strip()[-300:]}')

# 1. upload
print(f'local size: {os.path.getsize(LOCAL)}')
sftp = ssh.open_sftp()
sftp.put(LOCAL, REMOTE + '.new')
sftp.close()
print('upload done')

# 2. backup + replace
run('cp %s %s.bak-$(date +%%Y%%m%%d-%%H%%M%%S)' % (REMOTE, REMOTE))
run('mv %s.new %s' % (REMOTE, REMOTE))
run('ls -la %s' % REMOTE)

# 3. kill admin ONLY (full jar name, no brackets - P78 rule)
run("ps -ef | grep 'mod-admin.jar' | grep -v grep | awk '{print $2}' | xargs -r kill -9; sleep 2; echo KILLED")
run("ps -ef | grep 'mod-admin.jar' | grep -v grep | wc -l")

ssh.close()
print('STAGE1_DONE')
