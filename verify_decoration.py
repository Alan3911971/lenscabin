# -*- coding: utf-8 -*-
"""验证 8081 服务与新接口"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)

def run(cmd, wait=60):
    i,o,e = ssh.exec_command(cmd, timeout=wait)
    try:
        out = o.read().decode("utf-8","replace")
    except Exception as ex:
        out = str(ex)
    return out.strip()

print("== 8081 进程 ==")
print(run("ps -ef | grep mod-site-api | grep -v grep"))
print("== 新接口测试 ==")
print(run("curl -s 'http://localhost:8081/api/v1/store/decoration?storeId=1' | head -c 800"))
print()
print("== 老接口(商品)测试 ==")
print(run("curl -s 'http://localhost:8081/api/v1/glasses/frames?page=1&limit=1' | head -c 300"))
print()
print("== admin 8089 装修页 ==")
print(run("curl -s -o /dev/null -w '%{http_code}' 'http://localhost:8089/admin/store/decoration/edit/1'"))
print()
print("== api.log 最近10行 ==")
print(run("tail -10 /opt/lenscabin/logs/api.log"))
ssh.close()
