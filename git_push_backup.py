#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import subprocess, os

os.chdir(r"D:\workspace-java\lenscabin-platform")
NAS = "ssh://alan@192.168.31.228/volume1/homes/alan/lenscabin-platform.git"
GH = "https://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@github.com/Alan3911971/lenscabin-platform.git"

def run(args, timeout=300):
    r = subprocess.run(args, capture_output=True, text=True, timeout=timeout)
    tail = (r.stdout + r.stderr).strip().splitlines()
    print(">>", " ".join(args[:3]), "rc=", r.returncode)
    print("\n".join(tail[-6:]) if tail else "")
    return r.returncode

print("=== NAS master ===")
run(["git", "push", NAS, "HEAD:master"])
print("=== GitHub master ===")
run(["git", "push", GH, "HEAD:master"])
print("=== GitHub main ===")
run(["git", "push", GH, "HEAD:main"])
print("ALL DONE")
