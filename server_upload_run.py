# -*- coding: utf-8 -*-
"""服务器上传小程序：传包 -> 装miniprogram-ci -> 跑上传（IPv4出口）"""
import paramiko, os

LOCAL = r'D:\workspace-java\miniapp.tgz'
REMOTE = '/tmp/miniapp.tgz'

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

sftp = ssh.open_sftp()
print('uploading', os.path.getsize(LOCAL), 'bytes')
sftp.put(LOCAL, REMOTE)
sftp.put(r'D:\workspace-java\lenscabin-platform\server_upload.js', '/tmp/server_upload.js')
sftp.close()
print('uploaded')

cmd = (
    "cd /opt/lenscabin && rm -rf miniapp-ci && mkdir miniapp-ci && "
    "tar -xzf /tmp/miniapp.tgz -C miniapp-ci && "
    "cp /tmp/server_upload.js miniapp-ci/ && "
    "cd miniapp-ci && "
    "(npm ls miniprogram-ci >/dev/null 2>&1 || npm install miniprogram-ci --no-save --silent 2>&1 | tail -3) && "
    "node server_upload.js 2>&1 | tail -20"
)
print('server upload running...')
stdin, stdout, stderr = ssh.exec_command(cmd, timeout=300)
out = stdout.read().decode('utf-8', errors='ignore')
err = stderr.read().decode('utf-8', errors='ignore')
print(out[-2500:])
if err.strip():
    print('[stderr]', err.strip()[-800:])
ssh.close()
