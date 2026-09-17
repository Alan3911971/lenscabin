#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""部署 tryon.html 到 C 端静态目录"""
import paramiko, os

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
LOCAL = r"D:\workspace-java\lenscabin-platform\tryon_prod.html"
REMOTE = "/www/wwwroot/lenscabin.com/tryon.html"

def main():
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    ssh.connect(HOST, PORT, USER, key_filename=KEY, timeout=30)
    def run(cmd, t=40):
        print(">>", cmd[:150])
        stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
        stdin.close()
        out = stdout.read().decode("utf-8", "replace")
        err = stderr.read().decode("utf-8", "replace")
        if out.strip(): print(out.strip()[-1200:])
        if err.strip(): print("ERR:", err.strip()[-800:])
    sftp = ssh.open_sftp()
    sftp.put(LOCAL, "/tmp/tryon.html")
    sftp.close()
    run("cp %s %s.bak-20260917-tryon-unify 2>/dev/null; mv /tmp/tryon.html %s; ls -l %s" % (REMOTE, REMOTE, REMOTE, REMOTE))
    run("grep -c 'detailMarketPrice' %s; grep -c 'marketPrice!=null' %s" % (REMOTE, REMOTE))
    ssh.close()
    print("=== DONE ===")

if __name__ == "__main__":
    main()
