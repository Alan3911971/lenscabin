#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""NAS bare -> GitHub 中转推送"""
import paramiko

TOKEN = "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"
GH = "https://%s@github.com/Alan3911971/lenscabin-platform.git" % TOKEN

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect("192.168.31.228", port=22, username="alan", key_filename=r"C:\Users\Administrator\.ssh\id_ed25519_lenscabin", timeout=20)

for branch in ("HEAD:master", "HEAD:main"):
    cmd = 'git --git-dir=/volume1/homes/alan/lenscabin-platform.git push "%s" %s' % (GH, branch)
    i, o, e = cli.exec_command(cmd, timeout=180)
    out = o.read().decode("utf-8", "ignore")
    err = e.read().decode("utf-8", "ignore")
    print("$", branch)
    print((out + err)[-600:])
cli.close()
print("DONE")
