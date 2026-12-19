# -*- coding: utf-8 -*-
import paramiko, sys, os

LOCAL_JAR = r'D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar'
REMOTE = '/opt/lenscabin/mod-admin.jar'
REMOTE_NEW = '/opt/lenscabin/mod-admin.jar.new'

print(f'local size: {os.path.getsize(LOCAL_JAR)}')
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

def run(cmd, timeout=30):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode('utf-8', errors='ignore')
    err = stderr.read().decode('utf-8', errors='ignore')
    if out.strip():
        print(out.strip()[-800:])
    if err.strip():
        print(f'[stderr] {err.strip()[-400:]}')

# 1. upload
sftp = ssh.open_sftp()
print('>>> upload start')
sftp.put(LOCAL_JAR, REMOTE_NEW)
sftp.close()
print('>>> upload done')

# 2. verify size
run('ls -la %s' % REMOTE_NEW)

# 3. backup + replace
run('cp %s %s.bak-$(date +%%Y%%m%%d-%%H%%M%%S)' % (REMOTE, REMOTE))
run('mv %s %s' % (REMOTE_NEW, REMOTE))
run('ls -la %s' % REMOTE)

# 4. kill admin
run("pkill -9 -f '[m]od-admin.jar'; sleep 2; echo KILLED_AND_WAITED")
run("ps -ef | grep '[m]od-admin.jar' | grep -v grep | wc -l")

ssh.close()
print('STAGE1_DONE')
