# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd):
    i,o,e = ssh.exec_command(cmd, timeout=40)
    try: return o.read().decode('utf-8','replace').strip()
    except Exception as ex: return str(ex)
print('== api.log 最近 ERROR ==')
print(run("grep -E 'ERROR|Exception' /opt/lenscabin/logs/api.log | tail -25"))
print('== api.log 下单相关 ==')
print(run("grep -iE 'order|下单|createOrder' /opt/lenscabin/logs/api.log | tail -15"))
ssh.close()
