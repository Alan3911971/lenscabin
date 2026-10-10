# -*- coding: utf-8 -*-
"""部署 mod-merchant.jar（微信营销 Agent 团队绑定员工）"""
import os, sys, time, hashlib
import paramiko

HOST, PORT, USER = "121.229.160.2", 5366, "root"
KEYS = [
    r"C:\Users\Administrator\.ssh\prod_deploy_key",
    r"C:\Users\Administrator\.ssh\lenscabin_5366_key",
]
LOCAL_JAR = r"D:\workspace-java\lenscabin-platform\mod-merchant\target\mod-merchant-1.0.0-SNAPSHOT.jar"
REMOTE_JAR = "/opt/lenscabin/mod-merchant.jar"
REMOTE_NEW = REMOTE_JAR + ".new"
BACKUP = REMOTE_JAR + ".bak-20261004-wechatbind"


def md5(path):
    h = hashlib.md5()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def load_key():
    last = None
    for k in KEYS:
        if not os.path.exists(k):
            continue
        for loader in (paramiko.Ed25519Key, paramiko.RSAKey, paramiko.ECDSAKey):
            try:
                return loader.from_private_key_file(k)
            except Exception as e:
                last = e
    raise SystemExit("无法加载 SSH 私钥: %s" % last)


def run(ssh, cmd, show=True):
    _, out, err = ssh.exec_command(cmd, timeout=180)
    o = out.read().decode("utf-8", "ignore").strip()
    e = err.read().decode("utf-8", "ignore").strip()
    if show:
        if o:
            print("   " + o)
        if e:
            print("   [err] " + e)
    return o, e


def main():
    if not os.path.exists(LOCAL_JAR):
        raise SystemExit("本地 jar 不存在")
    size = os.path.getsize(LOCAL_JAR)
    print("1. 本地 jar: %d 字节 (%.1f MB)" % (size, size / 1048576))
    if size < 90 * 1024 * 1024:
        raise SystemExit("jar 体积异常，疑似编译失败，终止")
    local_md5 = md5(LOCAL_JAR)
    print("   md5=%s" % local_md5)

    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    ssh.connect(HOST, port=PORT, username=USER, pkey=load_key(), timeout=30)
    print("2. SSH 已连接")

    print("3. 备份线上 jar")
    run(ssh, "rm -f %s && cp %s %s" % (BACKUP, REMOTE_JAR, BACKUP))
    out, _ = run(ssh, "stat -c %%s %s; stat -c %%s %s" % (REMOTE_JAR, BACKUP), show=False)
    sizes = [x for x in out.split("\n") if x.strip().isdigit()]
    print("   jar=%s 备份=%s" % (sizes[0] if sizes else "?", sizes[1] if len(sizes) > 1 else "?"))
    if len(sizes) < 2 or sizes[0] != sizes[1]:
        raise SystemExit("备份字节数与线上不一致，终止（可能 cp 被截断）")

    print("4. 上传新 jar")
    sftp = ssh.open_sftp()
    sftp.put(LOCAL_JAR, REMOTE_NEW)
    sftp.close()
    out, _ = run(ssh, "md5sum %s" % REMOTE_NEW, show=False)
    remote_md5 = out.split()[0] if out else ""
    print("   远端 md5=%s" % remote_md5)
    if remote_md5 != local_md5:
        run(ssh, "rm -f %s" % REMOTE_NEW)
        raise SystemExit("md5 不一致，已删除 .new，终止")

    print("5. 替换并重启")
    run(ssh, "mv -f %s %s" % (REMOTE_NEW, REMOTE_JAR))
    run(ssh, "systemctl restart lenscabin-merchant")
    time.sleep(45)
    out, _ = run(ssh, "systemctl is-active lenscabin-merchant; ps -ef | grep -c '[m]od-merchant.jar'", show=False)
    print("   " + out.replace("\n", " | "))

    print("6. 健康检查")
    for i in range(6):
        out, _ = run(ssh, "curl -s -o /dev/null -w '%%{http_code}' http://127.0.0.1:8090/merchant/ai/pipeline", show=False)
        code = out.strip()
        print("   第%d次: %s" % (i + 1, code))
        if code == "200" or code == "302":
            break
        time.sleep(15)
    ssh.close()
    print("完成")


if __name__ == "__main__":
    main()
