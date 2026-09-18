#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""查生产 nginx uploads 映射 + 上传目录现状"""
import paramiko

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

def main():
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    ssh.connect(HOST, PORT, USER, key_filename=KEY, timeout=30)
    def run(cmd, t=40):
        print(">>", cmd[:160])
        stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
        stdin.close()
        out = stdout.read().decode("utf-8", "replace")
        err = stderr.read().decode("utf-8", "replace")
        if out.strip(): print(out.strip()[-2500:])
        if err.strip(): print("ERR:", err.strip()[-800:])
    run("grep -n 'uploads' /www/server/panel/vhost/nginx/lenscabin.com.conf | head -20")
    run("ls -ld /www/wwwroot/lenscabin.com/uploads /data/lenscabin/uploads 2>&1; ls /data/lenscabin/uploads | head -5; ls /www/wwwroot/lenscabin.com/uploads | head -5")
    run("curl -s -o /dev/null -w '%{http_code}' https://lenscabin.com/uploads/titan_biz.jpg; echo; curl -s -o /dev/null -w '%{http_code}' http://localhost:8089/merchant/media/upload; echo")
    ssh.close()
    print("=== DONE ===")

if __name__ == "__main__":
    main()
