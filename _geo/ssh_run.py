# -*- coding: utf-8 -*-
"""生产 SSH 执行助手：python ssh_run.py "<远程命令>"
密钥: ~/.ssh/lenscabin_5366_key  host: lenscabin.com:5366 root
"""
import sys, paramiko

KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
HOST = "lenscabin.com"
PORT = 5366
USER = "root"

def main():
    if len(sys.argv) < 2:
        print("usage: python ssh_run.py '<cmd>'")
        sys.exit(2)
    cmd = sys.argv[1]
    c = paramiko.SSHClient()
    c.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    c.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=20, banner_timeout=20, auth_timeout=20)
    stdin, stdout, stderr = c.exec_command(cmd, timeout=180)
    out = stdout.read().decode("utf-8", "replace")
    err = stderr.read().decode("utf-8", "replace")
    rc = stdout.channel.recv_exit_status()
    if out:
        print(out)
    if err:
        print("[stderr]", err)
    print("[rc=%d]" % rc)
    c.close()

if __name__ == "__main__":
    main()
