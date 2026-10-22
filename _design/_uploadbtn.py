# -*- coding: utf-8 -*-
"""上传统一后的按钮细节到生产。
安全前提：线上文件的 sha256 必须等于本地 .bak-btn（= 打补丁前的那一版）才允许覆盖。
"""
import subprocess, hashlib, os, sys

SSH = r"C:\Windows\System32\OpenSSH\ssh.exe"
HOST = "root@121.229.160.2"
ROOT = r"D:\workspace-java\lenscabin-platform\_design"
OPTS = ["-i", r"C:\Users\Administrator\.ssh\lenscabin_5366_key",
        "-o", "HostKeyAlgorithms=+ssh-rsa",
        "-o", "PubkeyAcceptedAlgorithms=+ssh-rsa",
        "-o", "KexAlgorithms=+diffie-hellman-group1-sha1",
        "-o", "StrictHostKeyChecking=no", "-p", "5366"]

PAGES = ["index", "products", "product", "cart", "checkout", "login", "orders",
         "order", "member", "profile", "addresses", "after-sale", "discover",
         "shop", "fission", "fission-member", "brand-story", "new-launch"]
D = "/www/wwwroot/lenscabin.com"
BAK = D + "/.bak_btnunify_20261022"


def ssh(args, inp=None):
    p = subprocess.run([SSH] + OPTS + [HOST] + args, input=inp,
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=180)
    if p.returncode != 0:
        raise RuntimeError("SSH FAIL: %s\n%s" % (args, p.stderr.decode('utf-8', 'replace')))
    return p.stdout


def main():
    apply = "--apply" in sys.argv
    print("MODE:", "APPLY" if apply else "DRY-RUN")
    ssh(["mkdir -p " + BAK])
    ok = skip = 0
    for n in PAGES:
        new = open(os.path.join(ROOT, n + ".html"), "rb").read()
        pre = open(os.path.join(ROOT, n + ".html.bak-btn"), "rb").read()
        h_new = hashlib.sha256(new).hexdigest()
        h_pre = hashlib.sha256(pre).hexdigest()
        rem = ssh(["sha256sum %s/%s.html" % (D, n)]).split()[0].decode()
        if rem != h_pre:
            print("  跳过 %-15s 线上与补丁前基准不一致 (remote=%s pre=%s)" % (n, rem[:8], h_pre[:8]))
            skip += 1
            continue
        print("  [%-15s] pre=%s -> new=%s (%d B)  %s"
              % (n, h_pre[:8], h_new[:8], len(new), "无变化" if h_new == h_pre else "有改动"))
        if apply and h_new != h_pre:
            ssh(["cp -p %s/%s.html %s/%s.html" % (D, n, BAK, n)])
            ssh(["cat > %s/%s.html" % (D, n)], inp=new)
            back = ssh(["sha256sum %s/%s.html" % (D, n)]).split()[0].decode()
            sz = int(ssh(["stat -c %%s %s/%s.html" % (D, n)]).split()[0])
            st = "MATCH" if back == h_new and sz == len(new) else "*** MISMATCH ***"
            print("        uploaded %s %dB %s" % (back[:8], sz, st))
        ok += 1
    print("DONE  可传=%d 跳过=%d  (%s)" % (ok, skip, "APPLY" if apply else "DRY-RUN"))


if __name__ == "__main__":
    main()
