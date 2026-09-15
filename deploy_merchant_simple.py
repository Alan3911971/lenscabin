#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
简单部署脚本 - 部署mod-merchant.jar到生产服务器
"""
import paramiko
import time
import os

# 生产服务器配置
HOST = "121.229.160.2"
PORT = 5366
USER = "root"
KEY_FILE = r"C:\Users\Administrator\.ssh\prod_deploy_key"

# 本地jar路径
LOCAL_JAR = r"D:\workspace-java\lenscabin-platform\mod-merchant\target\mod-merchant-1.0.0-SNAPSHOT.jar"

# 远程路径
REMOTE_JAR = "/opt/lenscabin/mod-merchant.jar"
REMOTE_BACKUP = f"/opt/lenscabin/mod-merchant.jar.bak-{time.strftime('%Y%m%d%H%M%S')}"
REMOTE_LOG = "/opt/lenscabin/logs/merchant.log"

def main():
    print("=" * 60)
    print("开始部署 mod-merchant.jar 到生产服务器")
    print("=" * 60)

    # 1. 检查本地jar文件
    print("\n1. 检查本地jar文件...")
    if not os.path.exists(LOCAL_JAR):
        print(f"错误：本地jar文件不存在: {LOCAL_JAR}")
        return
    file_size = os.path.getsize(LOCAL_JAR) / (1024 * 1024)
    print(f"   本地jar文件大小: {file_size:.2f} MB")

    # 2. 连接SSH
    print("\n2. 连接SSH...")
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    private_key = paramiko.RSAKey.from_private_key_file(KEY_FILE)
    ssh.connect(HOST, port=PORT, username=USER, pkey=private_key, timeout=30)
    print("   SSH连接成功")

    # 3. 备份当前jar
    print("\n3. 备份当前jar...")
    stdin, stdout, stderr = ssh.exec_command(f"cp {REMOTE_JAR} {REMOTE_BACKUP}")
    stdout.channel.recv_exit_status()
    print(f"   备份完成: {REMOTE_BACKUP}")

    # 4. 上传新jar
    print("\n4. 上传新jar...")
    sftp = ssh.open_sftp()
    sftp.put(LOCAL_JAR, REMOTE_JAR)
    sftp.close()
    print("   上传完成")

    # 5. 停止旧进程
    print("\n5. 停止旧进程...")
    stdin, stdout, stderr = ssh.exec_command("ps -ef | grep mod-merchant | grep -v grep | awk '{print $2}'")
    pids = stdout.read().decode().strip().split('\n')
    pids = [p for p in pids if p]
    if pids:
        for pid in pids:
            print(f"   停止进程: {pid}")
            ssh.exec_command(f"kill {pid}")
        time.sleep(5)
    else:
        print("   没有找到运行中的进程")

    # 6. 启动新进程
    print("\n6. 启动新进程...")
    start_cmd = (
        "cd /opt/lenscabin && setsid nohup java -jar mod-merchant.jar "
        "--spring.profiles.active=prod "
        "--spring.config.additional-location=file:/opt/lenscabin/config/application-factory-prod.yml "
        ">> logs/merchant.log 2>&1 < /dev/null & disown"
    )
    ssh.exec_command(start_cmd)
    print("   启动命令已执行")

    # 7. 等待服务启动
    print("\n7. 等待服务启动...")
    for i in range(30):
        time.sleep(3)
        stdin, stdout, stderr = ssh.exec_command("curl -s -o /dev/null -w '%{http_code}' http://localhost:8090/merchant/login")
        http_code = stdout.read().decode().strip()
        print(f"   尝试 {i+1}/30: HTTP状态码 = {http_code}")
        if http_code == "200":
            print("   服务启动成功!")
            break
    else:
        print("   警告：服务启动超时，请检查日志")

    # 8. 进程信息
    print("\n8. 进程信息:")
    stdin, stdout, stderr = ssh.exec_command("ps -ef | grep mod-merchant | grep -v grep")
    print(stdout.read().decode())

    # 关闭SSH
    ssh.close()

    print("\n" + "=" * 60)
    print("部署完成!")
    print("=" * 60)

if __name__ == "__main__":
    main()
