#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""检查生产部署现状 + 完成剩余部署步骤"""
import paramiko, time, sys

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
TS = time.strftime("%Y%m%d-%H%M")

def main():
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    ssh.connect(HOST, PORT, USER, key_filename=KEY, timeout=30)

    def run(cmd, t=120):
        print(">>", cmd[:180])
        stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
        out = stdout.read().decode("utf-8", "replace")
        err = stderr.read().decode("utf-8", "replace")
        if out.strip(): print(out.strip()[-2500:])
        if err.strip(): print("ERR:", err.strip()[-1500:])
        return out

    print("=== 进程状态 ===")
    run("ps -ef | grep -E 'java -jar mod-(site-api|admin|merchant)' | grep -v grep | awk '{print $2, $NF}'")
    print("=== jar 时间 ===")
    run("ls -la /opt/lenscabin/mod-{site-api,admin,merchant}.jar")
    print("=== 日志尾部 ===")
    run("for m in api admin merchant; do echo \"-- $m --\"; tail -5 /opt/lenscabin/logs/$m.log 2>/dev/null; done")
    ssh.close()

if __name__ == "__main__":
    main()
