# -*- coding: utf-8 -*-
"""把 _design/ 里做过颜色收敛的 10 个页面上传生产 + SHA256 双向校验"""
import subprocess, hashlib, sys, io

SSH = r"C:\Windows\System32\OpenSSH\ssh.exe"
HOST = "root@121.229.160.2"
OPTS = [
    "-i", r"C:\Users\Administrator\.ssh\lenscabin_5366_key",
    "-o", "HostKeyAlgorithms=+ssh-rsa",
    "-o", "PubkeyAcceptedAlgorithms=+ssh-rsa",
    "-o", "KexAlgorithms=+diffie-hewn-group1-sha1".replace("hewn", "hellman"),
    "-o", "StrictHostKeyChecking=no",
    "-p", "5366",
]

ROOT = r"D:\workspace-java\lenscabin-platform"
NAMES = ["brand-story", "fission-member", "fission", "index", "login",
         "member", "new-launch", "product", "products", "tryon"]

REMOTE_DIR = "/www/wwwroot/lenscabin.com"
BAK_DIR = REMOTE_DIR + "/.bak_recolor_20261022"


def ssh(args, inp=None):
    cmd = [SSH] + OPTS + [HOST] + args
    p = subprocess.run(cmd, input=inp, stdout=subprocess.PIPE,
                       stderr=subprocess.PIPE, timeout=180)
    if p.returncode != 0:
        raise RuntimeError("SSH FAIL %s\n%s" % (args, p.stderr.decode("utf-8", "replace")))
    return p.stdout


def main():
    apply = "--apply" in sys.argv
    print("MODE:", "APPLY" if apply else "DRY-RUN")
    ssh(["mkdir -p %s" % BAK_DIR])
    for n in NAMES:
        local = open(ROOT + "\\_design\\%s.html" % n, "rb").read()
        base = open(ROOT + "\\_base\\%s.html" % n, "rb").read()
        loc_hash = hashlib.sha256(local).hexdigest()
        rem = ssh(["sha256sum %s/%s.html" % (REMOTE_DIR, n)]).split()[0].decode()
        base_hash = hashlib.sha256(base).hexdigest()
        if rem != base_hash:
            print("!! [%s] 线上文件与本地当前基准不一致，跳过（可能已被改动）" % n)
            continue
        print("[%s] base=%s remote=%s OK -> new=%s (%d B)"
              % (n.ljust(15), base_hash[:8], rem[:8], loc_hash[:8], len(local)))
        if apply:
            ssh(["cp -p %s/%s.html %s/%s.html" % (REMOTE_DIR, n, BAK_DIR, n)])
            ssh(["cat > %s/%s.html" % (REMOTE_DIR, n)], inp=local)
            back = ssh(["sha256sum %s/%s.html" % (REMOTE_DIR, n)]).split()[0].decode()
            sz = int(ssh(["stat -c %%s %s/%s.html" % (REMOTE_DIR, n)]).split()[0])
            status = "MATCH" if back == loc_hash and sz == len(local) else "*** MISMATCH ***"
            print("     uploaded: %s %dB %s" % (back[:8], sz, status))
    print("DONE", "APPLY" if apply else "DRY-RUN")


if __name__ == "__main__":
    main()
