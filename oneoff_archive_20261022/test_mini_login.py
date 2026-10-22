# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, t=30):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    try: out = o.read().decode('utf-8','replace')
    except Exception: out='(timeout)'
    print('>>>',cmd); print(out.strip()[-900:]); print()

# 假 code 测试：应返回微信侧的 invalid code 错误而非"小程序未配置"
run("curl -s -X POST http://localhost:8081/api/v1/wechat/mini-login -H 'Content-Type: application/json' -d '{\"code\":\"test_fake_code_123\",\"storeId\":1}'; echo")
ssh.close()
print("OK")
