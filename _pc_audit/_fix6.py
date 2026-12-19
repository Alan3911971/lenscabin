import subprocess, re, hashlib
SSH=r'C:/Windows/System32/OpenSSH/ssh.exe'
BASE=['-i','C:/Users/Administrator/.ssh/lenscabin_5366_key','-o','HostKeyAlgorithms=+ssh-rsa',
      '-o','PubkeyAcceptedAlgorithms=+ssh-rsa','-o','KexAlgorithms=+diffie-hellman-group1-sha1',
      '-o','StrictHostKeyChecking=no','-p','5366']
def sshb(cmd, inp=None): return subprocess.run([SSH]+BASE+['root@121.229.160.2',cmd], input=inp, capture_output=True)
def ssh(cmd): return sshb(cmd).stdout.decode('utf-8','replace')

n='addresses'
raw=open('_fix/%s.html'%n,'rb').read()          # 基于已修版本再纠一次
OLD=b'(a.is_default ? " default\\"" : "\\"")'
NEW=b'(a.is_default ? " default" : "")'
print('命中:', raw.count(OLD)); assert raw.count(OLD)==1
nb=raw.replace(OLD,NEW)
open('_fix/%s.html'%n,'wb').write(nb)

t=nb.decode('utf-8','replace')
blocks=re.findall(r'<script(?![^>]*\ssrc=)[^>]*>(.*?)</script>', t, flags=re.S)
bad=[]
for b in blocks:
    open('_pc_audit/_v.js','w',encoding='utf-8').write(b)
    r=subprocess.run(['node','--check','_pc_audit/_v.js'],capture_output=True,text=True)
    if r.returncode!=0: bad.append(r.stderr[:150])
print('JS检测:', 'OK' if not bad else bad[0]); assert not bad

up=sshb('cat > /www/wwwroot/lenscabin.com/%s.html'%n, inp=nb)
loc=hashlib.sha256(nb).hexdigest(); rem=ssh('sha256sum /www/wwwroot/lenscabin.com/%s.html'%n).split()[0]
print('%d -> %d bytes  rc=%d  %s' % (len(raw),len(nb),up.returncode,'MATCH' if loc==rem else 'MISMATCH!!'))
