# -*- coding: utf-8 -*-
"""上传第二轮 tryon.html（JS 动态 option-btn 补丁）到生产。

安全前提：线上 sha256 必须 == 本地 tryon.html.bak-js（= 第一轮上传的那一版），
否则说明线上被别人改过或本轮基准不对，直接拒绝覆盖。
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

D = "/www/wwwroot/lenscabin.com"
BAK = D + "/.bak_tryon_20261022"


def ssh(args, inp=None):
    p = subprocess.run([SSH] + OPTS + [HOST] + args, input=inp,
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=180)
    if p.returncode != 0:
        raise RuntimeError("SSH FAIL: %s\n%s" % (args, p.stderr.decode('utf-8', 'replace')))
    return p.stdout


def main():
    apply = "--apply" in sys.argv
    print("MODE:", "APPLY" if apply else "DRY-RUN")
    base = sys.argv[2] if len(sys.argv) > 2 else 'tryon.html.bak-js'
    new = open(os.path.join(ROOT, 'tryon.html'), 'rb').read()
    pre = open(os.path.join(ROOT, base), 'rb').read()
    h_new, h_pre = hashlib.sha256(new).hexdigest(), hashlib.sha256(pre).hexdigest()
    rem = ssh(["sha256sum %s/tryon.html" % D]).split()[0].decode()
    print("  基准文件=%s" % base)
    print("  线上=%s  上轮基准=%s  新版=%s  (%dB)"
          % (rem[:8], h_pre[:8], h_new[:8], len(new)))
    if rem != h_pre:
        print("  !! 线上与上轮基准不一致，拒绝覆盖")
        return
    if h_new == rem:
        print("  !! 新版与线上相同，无需上传")
        return
    # 变更内容自检必须已通过才放到这里（见 _btnpatch_tryon2.py + difflib 断言）
    if apply:
        ssh(["mkdir -p " + BAK])
        ssh(["cp -p %s/tryon.html %s/tryon.html" % (D, BAK)])
        ssh(["cat > %s/tryon.html" % D], inp=new)
        back = ssh(["sha256sum %s/tryon.html" % D]).split()[0].decode()
        sz = int(ssh(["stat -c %%s %s/tryon.html" % D]).split()[0])
        print("  备份 -> %s/tryon.html" % BAK)
        print("  回读 %s %dB  %s" % (back[:8], sz,
                                     "MATCH" if back == h_new and sz == len(new) else "*** MISMATCH ***"))


if __name__ == "__main__":
    main()
