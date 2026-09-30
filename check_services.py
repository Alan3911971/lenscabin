# -*- coding: utf-8 -*-
"""查询服务器 lenscabin 服务运行方式"""
import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

def run(cmd, t=30):
    i, o, e = ssh.exec_command(cmd, timeout=t)
    return o.read().decode('utf-8', 'ignore'), e.read().decode('utf-8', 'ignore')

out, err = run("systemctl list-units --type=service 2>/dev/null | grep -i lenscabin; echo ---PS---; ps -ef | grep -E 'mod-site-api|mod-admin' | grep -v grep")
print('[services]', out)
print('[err]', err)

out, _ = run("ls -la /opt/lenscabin/*.jar 2>/dev/null; echo ---; ls /opt/lenscabin/backup/ 2>/dev/null | tail -5")
print('[jars]', out)

out, _ = run("ls /opt/lenscabin/; echo ---LOGS---; ls -la /opt/lenscabin/logs/ 2>/dev/null | tail -8")
print('[dir]', out)
ssh.close()
