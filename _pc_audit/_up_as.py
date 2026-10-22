import subprocess, hashlib
SSH=r'C:/Windows/System32/OpenSSH/ssh.exe'
BASE=['-i','C:/Users/Administrator/.ssh/lenscabin_5366_key','-o','HostKeyAlgorithms=+ssh-rsa',
      '-o','PubkeyAcceptedAlgorithms=+ssh-rsa','-o','KexAlgorithms=+diffie-hellman-group1-sha1',
      '-o','StrictHostKeyChecking=no','-p','5366']
def sshb(cmd, inp=None): return subprocess.run([SSH]+BASE+['root@121.229.160.2',cmd], input=inp, capture_output=True)
def ssh(cmd): return sshb(cmd).stdout.decode('utf-8','replace')

n='after-sale'; TS='20261022-115237'
nb=open('_fix/%s.html'%n,'rb').read()
print('本地: %d bytes CRLF=%d' % (len(nb), nb.count(b'\r\n')))
bk=ssh('ls /www/wwwroot/lenscabin.com/%s.html.bak-%s 2>/dev/null || echo NONE'%(n,TS)).strip()
print('备份:', bk.split('/')[-1] if bk!='NONE' else '不存在，需新建')
print(ssh('ls -la /www/wwwroot/lenscabin.com/%s.html'%n).strip())
up=sshb('cat > /www/wwwroot/lenscabin.com/%s.html'%n, inp=nb)
loc=hashlib.sha256(nb).hexdigest(); rem=ssh('sha256sum /www/wwwroot/lenscabin.com/%s.html'%n).split()[0]
print('上传rc=%d  %s'%(up.returncode,'MATCH' if loc==rem else 'MISMATCH!!'))
