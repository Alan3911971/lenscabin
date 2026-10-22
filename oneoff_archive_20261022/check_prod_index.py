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

# 生产首页轮播相关
run("grep -o 'https\\?://[^\"'\\'' >]*\\.\\(jpg\\|png\\|jpeg\\|webp\\)' /www/wwwroot/lenscabin.com/index.html 2>/dev/null | sort -u | head -20")
run("grep -o '/uploads/[^\"'\\'' >]*' /www/wwwroot/lenscabin.com/index.html 2>/dev/null | sort -u | head -20")
ssh.close()
print("OK")
