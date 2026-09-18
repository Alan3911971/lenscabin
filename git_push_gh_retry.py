#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import subprocess, os, time

os.chdir(r"D:\workspace-java\lenscabin-platform")
GH = "https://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@github.com/Alan3911971/lenscabin-platform.git"

for branch in ("HEAD:master", "HEAD:main"):
    for attempt in range(3):
        try:
            r = subprocess.run(["git", "push", GH, branch], capture_output=True, text=True, timeout=180)
            tail = (r.stdout + r.stderr).strip().splitlines()
            print(">>", branch, "attempt", attempt + 1, "rc=", r.returncode)
            print("\n".join(tail[-5:]) if tail else "")
            if r.returncode == 0:
                break
        except Exception as ex:
            print(branch, "exc:", ex)
        time.sleep(8)
