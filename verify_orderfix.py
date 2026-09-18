# -*- coding: utf-8 -*-
import paramiko, time, urllib.request, json
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, wait=30):
    i,o,e = ssh.exec_command(cmd, timeout=wait)
    try: return o.read().decode('utf-8','replace').strip()
    except Exception as ex: return str(ex)
print('== procs ==')
print(run("ps -ef | grep mod-site-api | grep -v grep"))
print('== 8081 ==')
print(run("ss -tlnp | grep 8081"))
print('== started? ==')
print(run("grep -E 'Started SiteApiApplication|FAILED' /opt/lenscabin/logs/api.log | tail -5"))
ssh.close()
# 本地验证接口
req = urllib.request.Request('https://lenscabin.com/api/v1/orders/create',
    data=json.dumps({'userId':'not_a_number_openid_xx','shippingAddress':'t','items':[],'totalAmount':0}).encode(),
    headers={'Content-Type':'application/json'}, method='POST')
try:
    r = urllib.request.urlopen(req, timeout=20)
    print('create http', r.status, r.read().decode())
except urllib.error.HTTPError as e:
    print('create http', e.code, e.read().decode())
except Exception as ex:
    print('create ERR', ex)
