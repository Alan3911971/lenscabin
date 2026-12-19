# -*- coding: utf-8 -*-
import paramiko, json
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')
def run(cmd, t=60):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    return o.read().decode('utf-8','ignore'), e.read().decode('utf-8','ignore')
out,_ = run("ps -ef | grep mod-site-api.jar | grep -v grep; echo ---; ss -tlnp | grep 8081")
print('[proc]', out)
out,_ = run("curl -s 'http://127.0.0.1:8081/api/v1/orders/list?phone=13851918986&page=1&limit=5'")
print('[list]', out[:3000])
ssh.close()
