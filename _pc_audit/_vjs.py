import subprocess, hashlib
SSH=r'C:/Windows/System32/OpenSSH/ssh.exe'
BASE=['-i','C:/Users/Administrator/.ssh/lenscabin_5366_key','-o','HostKeyAlgorithms=+ssh-rsa',
      '-o','PubkeyAcceptedAlgorithms=+ssh-rsa','-o','KexAlgorithms=+diffie-hellman-group1-sha1',
      '-o','StrictHostKeyChecking=no','-p','5366']
def ssh(cmd): return subprocess.run([SSH]+BASE+['root@121.229.160.2',cmd],capture_output=True).stdout.decode('utf-8','replace')
loc=hashlib.sha256(open('_fix/cart-sync.js','rb').read()).hexdigest()
rem=ssh('sha256sum /www/wwwroot/lenscabin.com/js/cart-sync.js').split()[0]
print('local  ',loc)
print('remote ',rem)
print('MATCH' if loc==rem else 'MISMATCH!!')
# 线上拉回来再 check
o=subprocess.run(['curl','-s','https://lenscabin.com/js/cart-sync.js'],capture_output=True)
open('_js/_online_cart.js','wb').write(o.stdout)
r=subprocess.run(['node','--check','_js/_online_cart.js'],capture_output=True,text=True)
print('线上版本 node --check:', 'OK' if r.returncode==0 else r.stderr[:250])
print('线上大小:', len(o.stdout))
