#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
简单的jar包上传和部署脚本
"""
import paramiko
import os
import time

# 配置
SSH_HOST = "121.229.160.2"
SSH_PORT = 5366
SSH_USER = "root"
SSH_KEY = r"C:\Users\Administrator\.ssh\prod_deploy_key"
LOCAL_JAR = r"D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar"
REMOTE_JAR = "/opt/lenscabin/mod-admin-new.jar"
REMOTE_CURRENT_JAR = "/opt/lenscabin/mod-admin.jar"
REMOTE_BACKUP_JAR = "/opt/lenscabin/mod-admin.jar.bak-manual"
REMOTE_LOG = "/opt/lenscabin/logs/admin.log"

def upload_jar():
    """上传jar包"""
    print("=== 上传jar包 ===")
    print(f"本地文件: {LOCAL_JAR}")
    print(f"远程文件: {REMOTE_JAR}")
    
    # 检查本地文件
    if not os.path.exists(LOCAL_JAR):
        print(f"错误: 本地文件不存在: {LOCAL_JAR}")
        return False
    
    local_size = os.path.getsize(LOCAL_JAR)
    print(f"本地文件大小: {local_size} 字节 ({local_size/1024/1024:.2f} MB)")
    
    # 创建SSH客户端
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    
    try:
        # 连接
        try:
            private_key = paramiko.Ed25519Key.from_private_key_file(SSH_KEY)
        except:
            try:
                private_key = paramiko.RSAKey.from_private_key_file(SSH_KEY)
            except:
                # 尝试使用通用密钥加载
                private_key = paramiko.PKey.from_private_key_file(SSH_KEY)
        ssh.connect(SSH_HOST, port=SSH_PORT, username=SSH_USER, pkey=private_key, timeout=30)
        print("SSH连接成功")
        
        # 创建SFTP客户端
        sftp = ssh.open_sftp()
        
        # 上传文件，显示进度
        print("开始上传...")
        start_time = time.time()
        
        def progress(transferred, total):
            percent = transferred / total * 100
            elapsed = time.time() - start_time
            speed = transferred / elapsed / 1024 if elapsed > 0 else 0
            print(f"\r上传进度: {percent:.1f}% ({transferred}/{total} 字节, 速度: {speed:.1f} KB/s)", end="")
        
        sftp.put(LOCAL_JAR, REMOTE_JAR, callback=progress)
        print("\n上传完成")
        
        # 验证远程文件大小
        remote_stat = sftp.stat(REMOTE_JAR)
        remote_size = remote_stat.st_size
        print(f"远程文件大小: {remote_size} 字节 ({remote_size/1024/1024:.2f} MB)")
        
        if remote_size != local_size:
            print(f"警告: 文件大小不匹配! 本地: {local_size}, 远程: {remote_size}")
            return False
        else:
            print("文件大小验证通过")
        
        sftp.close()
        ssh.close()
        return True
        
    except Exception as e:
        print(f"\n上传失败: {e}")
        return False

def deploy_jar():
    """部署jar包"""
    print("\n=== 部署jar包 ===")
    
    # 创建SSH客户端
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    
    try:
        # 连接
        try:
            private_key = paramiko.Ed25519Key.from_private_key_file(SSH_KEY)
        except:
            try:
                private_key = paramiko.RSAKey.from_private_key_file(SSH_KEY)
            except:
                # 尝试使用通用密钥加载
                private_key = paramiko.PKey.from_private_key_file(SSH_KEY)
        ssh.connect(SSH_HOST, port=SSH_PORT, username=SSH_USER, pkey=private_key, timeout=30)
        print("SSH连接成功")
        
        # 1. 备份当前jar包
        print("1. 备份当前jar包...")
        stdin, stdout, stderr = ssh.exec_command(f"cp {REMOTE_CURRENT_JAR} {REMOTE_BACKUP_JAR}")
        stdout.channel.recv_exit_status()
        print("   备份完成")
        
        # 2. 替换jar包
        print("2. 替换jar包...")
        stdin, stdout, stderr = ssh.exec_command(f"mv {REMOTE_JAR} {REMOTE_CURRENT_JAR}")
        stdout.channel.recv_exit_status()
        print("   替换完成")
        
        # 3. 杀掉旧进程
        print("3. 杀掉旧进程...")
        stdin, stdout, stderr = ssh.exec_command("ps -ef | grep mod-admin | grep -v grep | awk '{print $2}' | xargs -r kill -9")
        stdout.channel.recv_exit_status()
        time.sleep(3)
        print("   旧进程已杀掉")
        
        # 4. 启动新进程
        print("4. 启动新进程...")
        cmd = f"cd /opt/lenscabin && setsid nohup java -jar mod-admin.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml >> logs/admin.log 2>&1 < /dev/null & disown"
        stdin, stdout, stderr = ssh.exec_command(cmd)
        stdout.channel.recv_exit_status()
        print("   新进程已启动")
        
        # 5. 等待服务启动
        print("5. 等待服务启动...")
        for i in range(30):
            time.sleep(2)
            stdin, stdout, stderr = ssh.exec_command("curl -s -o /dev/null -w '%{http_code}' http://localhost:8089/admin/login")
            status = stdout.read().decode().strip()
            print(f"   尝试 {i+1}/30: HTTP状态码 = {status}")
            if status == "200":
                print("   服务启动成功!")
                break
        else:
            print("   警告: 服务可能未完全启动")
        
        # 6. 显示进程信息
        print("\n6. 进程信息:")
        stdin, stdout, stderr = ssh.exec_command("ps -ef | grep mod-admin | grep -v grep")
        print(stdout.read().decode())
        
        ssh.close()
        return True
        
    except Exception as e:
        print(f"部署失败: {e}")
        return False

if __name__ == "__main__":
    # 上传jar包
    if not upload_jar():
        print("上传失败，退出")
        exit(1)
    
    # 部署jar包
    if not deploy_jar():
        print("部署失败，退出")
        exit(1)
    
    print("\n=== 部署完成 ===")
