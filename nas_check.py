#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""NAS 中转检查: NAS->GitHub 连通性"""
import paramiko

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect("192.168.31.228", port=22, username="alan", key_filename=r"C:\Users\Administrator\.ssh\id_ed25519_lenscabin", timeout=20)

cmds = [
    "cd /volume1/homes/alan/lenscabin-platform.git && git remote -v 2>&1; echo ---",
    "ls /volume1/homes/alan/lenscabin-platform.git/HEAD 2>&1 && git --git-dir=/volume1/homes/alan/lenscabin-platform.git log --oneline -1",
]
for c in cmds:
    i, o, e = cli.exec_command(c, timeout=30)
    print("$", c)
    print(o.read().decode("utf-8", "ignore")[:600])
cli.close()
print("DONE")
