# -*- coding: utf-8 -*-
import paramiko, os

JOBS = [
    (r'D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar',
     '/opt/lenscabin/mod-site-api.jar', 'mod-site-api'),
    (r'D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar',
     '/opt/lenscabin/mod-admin.jar', 'mod-admin'),
]

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

def run(cmd, timeout=60):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode('utf-8', errors='ignore')
    err = stderr.read().decode('utf-8', errors='ignore')
    if out.strip():
        print(out.strip()[-600:])
    if err.strip():
        print(f'[stderr] {err.strip()[-300:]}')

for local, remote, name in JOBS:
    print(f'=== {name} ===')
    print(f'local size: {os.path.getsize(local)}')
    sftp = ssh.open_sftp()
    sftp.put(local, remote + '.new')
    sftp.close()
    print('upload done')
    run('ls -la %s.new' % remote)
    run('cp %s %s.bak-$(date +%%Y%%m%%d-%%H%%M%%S)' % (remote, remote))
    run('mv %s.new %s' % (remote, remote))
    run("pkill -9 -f '[%s]' ; sleep 2; echo KILLED" % name[4:])
    run("ps -ef | grep '[%s]' | grep -v grep | wc -l" % name[4:])

ssh.close()
print('ALL_STAGE1_DONE')
