import subprocess, re, hashlib
SSH=r'C:/Windows/System32/OpenSSH/ssh.exe'
BASE=['-i','C:/Users/Administrator/.ssh/lenscabin_5366_key','-o','HostKeyAlgorithms=+ssh-rsa',
      '-o','PubkeyAcceptedAlgorithms=+ssh-rsa','-o','KexAlgorithms=+diffie-hellman-group1-sha1',
      '-o','StrictHostKeyChecking=no','-p','5366']
def sshb(cmd, inp=None): return subprocess.run([SSH]+BASE+['root@121.229.160.2',cmd], input=inp, capture_output=True)
def ssh(cmd): return sshb(cmd).stdout.decode('utf-8','replace')

# 先确认 member 自己没有定义 updateCartBadge
t=open('_pc_audit/member.html','r',encoding='utf-8',errors='replace').read()
print('member 自己定义?', 'function updateCartBadge' in t)

n='member'; ln=305; TS='20261022-115237'
raw=open('_pc_audit/%s.html'%n,'rb').read()
eol=b'\r\n' if b'\r\n' in raw else b'\n'
lines=raw.split(eol)
tgt=lines[ln-1]
print('L%d 原内容: %r' % (ln, tgt.decode('utf-8','replace')))
assert tgt.strip()==b'updateCartBadge();', tgt
nb=eol.join(lines[:ln-1]+lines[ln:])
open('_fix/%s.html'%n,'wb').write(nb)

tt=nb.decode('utf-8','replace')
blocks=re.findall(r'<script(?![^>]*\ssrc=)[^>]*>(.*?)</script>', tt, flags=re.S)
bad=[]
for b in blocks:
    open('_pc_audit/_v.js','w',encoding='utf-8').write(b)
    r=subprocess.run(['node','--check','_pc_audit/_v.js'],capture_output=True,text=True)
    if r.returncode!=0: bad.append(r.stderr[:150])
print('JS检测:', 'OK' if not bad else bad[0]); assert not bad

bk=ssh('ls /www/wwwroot/lenscabin.com/%s.html.bak-%s 2>/dev/null || echo NONE'%(n,TS)).strip()
if bk=='NONE':
    ssh('cp /www/wwwroot/lenscabin.com/%s.html /www/wwwroot/lenscabin.com/%s.html.bak-%s'%(n,n,TS))
    print('已备份'); 
else: print('备份已存在:', bk.split('/')[-1])

up=sshb('cat > /www/wwwroot/lenscabin.com/%s.html'%n, inp=nb)
loc=hashlib.sha256(nb).hexdigest(); rem=ssh('sha256sum /www/wwwroot/lenscabin.com/%s.html'%n).split()[0]
print('%d -> %d bytes  rc=%d  %s' % (len(raw),len(nb),up.returncode,'MATCH' if loc==rem else 'MISMATCH!!'))
