# -*- coding: utf-8 -*-
import paramiko, urllib.request, json
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, wait=30):
    i,o,e = ssh.exec_command(cmd, timeout=wait)
    try: return o.read().decode('utf-8','replace').strip()
    except Exception as ex: return str(ex)
print(run("ss -tlnp | grep 8081"))
print(run("grep -E 'Started SiteApiApplication|FAILED' /opt/lenscabin/logs/api.log | tail -4"))
ssh.close()
# 验证地址接口 user 34
req = urllib.request.Request('https://lenscabin.com/api/v1/addresses?userId=34', method='GET')
r = urllib.request.urlopen(req, timeout=20)
d = json.loads(r.read().decode())
print('addresses for user34:', json.dumps(d, ensure_ascii=False))
