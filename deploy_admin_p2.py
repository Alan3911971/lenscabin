# -*- coding: utf-8 -*-
"""Phase2: 备份旧jar -> 替换新jar -> 重启 mod-admin -> 验证"""
import paramiko, time

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

def run(cmd, timeout=60):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode('utf-8', errors='ignore')
    err = stderr.read().decode('utf-8', errors='ignore')
    return out, err

# 1. 查 systemctl 服务
out, _ = run("systemctl list-units --type=service 2>/dev/null | grep -i lenscabin; echo ---; ps -ef | grep mod-admin.jar | grep -v grep")
print('[services]', out)

# 2. 备份 + 替换
out, err = run(
    "cd /opt/lenscabin && ts=$(date +%Y%m%d-%H%M%S) && "
    "cp mod-admin.jar backup/mod-admin.jar.bak-${ts} && "
    "cp /tmp/lenscabin-src/lenscabin-platform/mod-admin/target/mod-admin-1.0.0-SNAPSHOT.jar mod-admin.jar && "
    "echo BACKUP_AND_REPLACE_OK ts=${ts} && ls -la mod-admin.jar"
)
print('[deploy]', out, err)

# 3. 重启：优先 systemctl，否则 kill+nohup
out, _ = run("systemctl list-units --type=service 2>/dev/null | grep -iE 'lenscabin-admin|mod-admin'")
if 'lenscabin-admin' in out or 'mod-admin' in out.lower():
    print('[restart] using systemctl')
    out, err = run("systemctl restart lenscabin-admin; echo RC=$?; systemctl is-active lenscabin-admin", 60)
    print(out, err)
else:
    print('[restart] using kill+nohup')
    # 杀掉旧进程（先给正常终止机会）
    out, err = run("ps -ef | grep mod-admin.jar | grep -v grep | awk '{print $2}'")
    old_pid = out.strip()
    print('old_pid=', old_pid)
    if old_pid:
        run("kill " + old_pid)
        time.sleep(5)
        out, _ = run("ps -ef | grep mod-admin.jar | grep -v grep | awk '{print $2}'")
        if out.strip():
            run("kill -9 " + ' '.join(out.strip().split()))
            time.sleep(2)
    # 用与原进程一致的启动参数
    out, err = run(
        "cd /opt/lenscabin && nohup java -jar mod-admin.jar --spring.profiles.active=admin-prod >> logs/admin.log 2>&1 < /dev/null & "
        "echo STARTED_PID=$!"
    )
    print(out, err)

# 4. 等待 + 验证
time.sleep(35)
out, err = run("curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8089/admin/login")
print('[verify] HTTP', out, err)
out, _ = run("ps -ef | grep mod-admin.jar | grep -v grep | head -3")
print('[verify]', out)
ssh.close()
