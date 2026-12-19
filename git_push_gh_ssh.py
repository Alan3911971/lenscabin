#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import subprocess, os, time

os.chdir(r"D:\workspace-java\lenscabin-platform")
KEYS = ["id_rsa", "id_ed25519", "deploy_key_ed25519"]
URL = "ssh://git@ssh.github.com:443/Alan3911971/lenscabin-platform.git"

for key in KEYS:
    cmd = ["git", "-c",
           "core.sshCommand=ssh -o StrictHostKeyChecking=no -o IdentitiesOnly=yes -i C:\\Users\\Administrator\\.ssh\\%s" % key,
           "push", URL, "HEAD:master"]
    try:
        r = subprocess.run(cmd, capture_output=True, text=True, timeout=120)
        print(key, "rc=", r.returncode)
        print((r.stdout + r.stderr).strip()[-400:])
        if r.returncode == 0:
            print("MASTER OK with", key)
            break
    except Exception as ex:
        print(key, "exc", ex)
    time.sleep(5)
