# -*- coding: utf-8 -*-
"""Phase1: 上传源码包并在服务器编译 mod-site-api（不动生产）"""
import paramiko, os

LOCAL_TGZ = r'D:\workspace-java\lenscabin-src.tgz'
REMOTE_TGZ = '/tmp/lenscabin-src.tgz'

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

sftp = ssh.open_sftp()
print('uploading...', os.path.getsize(LOCAL_TGZ), 'bytes')
sftp.put(LOCAL_TGZ, REMOTE_TGZ)
sftp.close()
print('uploaded OK')

compile_cmd = (
    "cd /tmp && rm -rf lenscabin-src && mkdir lenscabin-src && "
    "tar -xzf lenscabin-src.tgz -C lenscabin-src && "
    "cd /tmp/lenscabin-src/lenscabin-platform && "
    "mkdir -p mod-admin mod-data-init mod-merchant mod-ai-agent mod-auth mod-site-frontend && "
    "mvn package -pl mod-site-api -am -DskipTests -Pprod -q 2>&1 | tail -30; "
    "echo BUILD_EXIT=${PIPESTATUS[0]}; "
    "ls -la /tmp/lenscabin-src/lenscabin-platform/mod-site-api/target/*.jar 2>/dev/null"
)
print('compiling (may take minutes)...')
stdin, stdout, stderr = ssh.exec_command(compile_cmd, timeout=900)
out = stdout.read().decode('utf-8', errors='ignore')
err = stderr.read().decode('utf-8', errors='ignore')
print(out[-3000:])
if err.strip():
    print('[stderr]', err.strip()[-1000:])
ssh.close()
