# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, t=30):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    try: out = o.read().decode('utf-8','replace')
    except Exception: out='(timeout)'
    print('>>>',cmd); print(out.strip()[-2000:]); print()

run("ls -la /www/wwwroot/lenscabin.com/index.html; wc -l /www/wwwroot/lenscabin.com/index.html")
run("grep -n -i 'banner\\|carousel\\|swiper\\|轮播' /www/wwwroot/lenscabin.com/index.html | head -10")
ssh.close()
print("OK")
