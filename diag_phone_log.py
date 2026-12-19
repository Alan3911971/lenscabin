# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd):
    i,o,e = ssh.exec_command(cmd, timeout=40)
    try: return o.read().decode('utf-8','replace').strip()
    except Exception as ex: return str(ex)
print('== mini-phone hits ==')
print(run("grep -n 'mini-phone' /opt/lenscabin/logs/api.log | tail -5"))
print('== ERROR last 15 ==')
print(run("grep -E 'ERROR|Exception' /opt/lenscabin/logs/api.log | tail -15"))
print('== last 25 raw ==')
print(run('tail -25 /opt/lenscabin/logs/api.log'))
ssh.close()
