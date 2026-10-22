# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')
def run(cmd, t=30):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    return o.read().decode('utf-8','ignore'), e.read().decode('utf-8','ignore')
out,_ = run("systemctl status lenscabin-api --no-pager -l 2>&1 | head -20")
print('[status]', out)
out,_ = run("ss -tlnp | grep -E ':8081|:8080|:8089|:8090'")
print('[ports]', out)
out,_ = run("cat /etc/systemd/system/lenscabin-api.service 2>/dev/null || systemctl cat lenscabin-api 2>/dev/null | head -30")
print('[unit]', out)
ssh.close()
