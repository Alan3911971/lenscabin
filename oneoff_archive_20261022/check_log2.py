#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import paramiko

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)
i, o, e = cli.exec_command("tail -40 /opt/lenscabin/logs/merchant.log")
txt = o.read().decode("utf-8", "ignore")
# 打印最后 40 行里非栈帧的信息
lines = txt.splitlines()
out = []
for ln in lines:
    if ("ERROR" in ln or "Exception" in ln or "Caused" in ln or "media" in ln.lower() or "upload" in ln.lower() or "File" in ln and "at " not in ln):
        out.append(ln)
print("\n".join(out[-25:]))
cli.close()
