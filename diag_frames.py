# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, t=30):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    try: out = o.read().decode('utf-8','replace')
    except Exception: out='(timeout)'
    print('>>>',cmd); print(out.strip()[-1500:]); print()

run('curl -s "http://localhost:8081/api/v1/glasses/frames?page=1&limit=4"; echo')
run("grep -E 'glasses/frames|ERROR|Exception' /opt/lenscabin/logs/api.log | tail -10")
run('ls -la /opt/lenscabin/logs/api.log*')
ssh.close()
print("OK")
