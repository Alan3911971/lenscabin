#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""部署 C 端 tryon.html + 确认小程序目录"""
import paramiko, os

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
LOCAL = r"D:\workspace-java\lenscabin-platform\tryon_prod.html"

def main():
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    ssh.connect(HOST, PORT, USER, key_filename=KEY, timeout=30)

    def run(cmd, t=60):
        print(">>", cmd[:180])
        stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
        stdin.close()
        out = stdout.read().decode("utf-8", "replace")
        err = stderr.read().decode("utf-8", "replace")
        if out.strip(): print(out.strip()[-2000:])
        if err.strip(): print("ERR:", err.strip()[-1200:])
        return out

    print("=== 1. 确认生产 tryon.html 位置 ===")
    run("ls -la /www/wwwroot/lenscabin.com/tryon.html 2>/dev/null || ls -la /opt/lenscabin/../*/*tryon* 2>/dev/null | head -5")
    run("find /www/wwwroot -maxdepth 2 -name 'tryon*.html' 2>/dev/null | head -5")

    print("=== 2. 备份 + 上传 ===")
    sftp = ssh.open_sftp()
    run("cp /www/wwwroot/lenscabin.com/tryon.html /www/wwwroot/lenscabin.com/tryon.html.bak-20260917-tryonbg 2>/dev/null || true")
    sftp.put(LOCAL, "/tmp/tryon_prod.html")
    sftp.close()
    run("mv /tmp/tryon_prod.html /www/wwwroot/lenscabin.com/tryon.html && ls -la /www/wwwroot/lenscabin.com/tryon.html")

    print("=== 3. 验证新代码已上线 ===")
    run("curl -s -m 8 https://lenscabin.com/tryon.html | grep -c 'ai-ring\\|ts-ltip\\|AI 正在试戴' || echo 0")
    run("curl -s -m 8 https://lenscabin.com/tryon.html | grep -o 'ts-ltip' | head -1")

    ssh.close()
    print("=== DONE ===")

if __name__ == "__main__":
    main()
