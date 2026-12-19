# -*- coding: utf-8 -*-
import paramiko, sys

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

cmd = sys.argv[1]
stdin, stdout, stderr = ssh.exec_command(cmd, timeout=60)
out = stdout.read().decode('utf-8', errors='ignore')
err = stderr.read().decode('utf-8', errors='ignore')
sys.stdout.buffer.write(out.encode('utf-8', errors='replace'))
if err.strip():
    sys.stdout.buffer.write(('\n[stderr] ' + err.strip()[-800:]).encode('utf-8', errors='replace'))
ssh.close()
