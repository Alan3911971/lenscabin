import subprocess, hashlib
SSH=r'C:/Windows/System32/OpenSSH/ssh.exe'
BASE=['-i','C:/Users/Administrator/.ssh/lenscabin_5366_key','-o','HostKeyAlgorithms=+ssh-rsa',
      '-o','PubkeyAcceptedAlgorithms=+ssh-rsa','-o','KexAlgorithms=+diffie-hellman-group1-sha1',
      '-o','StrictHostKeyChecking=no','-p','5366']
def ssh(cmd): return subprocess.run([SSH]+BASE+['root@121.229.160.2',cmd],capture_output=True).stdout.decode('utf-8','replace')
print('=== 备份文件 ===')
print(ssh('ls -la /www/wwwroot/lenscabin.com/*.bak-20261022-115237 /www/wwwroot/lenscabin.com/js/*.bak-20261022-115237 2>/dev/null'))
print('=== 当前文件 sha256 ===')
print(ssh('cd /www/wwwroot/lenscabin.com && sha256sum login.html discover.html addresses.html brand-story.html new-launch.html'))
print('=== 本地期望 ===')
for n in ['login','discover']:
    try:
        print('%-10s %s'%(n, hashlib.sha256(open('_fix/%s.html'%n,'rb').read()).hexdigest()))
    except Exception as e: print(n,'（本地修复版不存在）')
