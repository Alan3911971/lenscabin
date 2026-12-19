import subprocess, os
SSH=r'C:/Windows/System32/OpenSSH/ssh.exe'
BASE=['-i','C:/Users/Administrator/.ssh/lenscabin_5366_key','-o','HostKeyAlgorithms=+ssh-rsa',
      '-o','PubkeyAcceptedAlgorithms=+ssh-rsa','-o','KexAlgorithms=+diffie-hellman-group1-sha1',
      '-o','StrictHostKeyChecking=no','-p','5366']
def ssh(cmd, inp=None):
    return subprocess.run([SSH]+BASE+['root@121.229.160.2',cmd], input=inp, capture_output=True)

r=ssh('cd /www/wwwroot/lenscabin.com/js && cp cart-sync.js cart-sync.js.bak-20261022-115237 && sha256sum cart-sync.js.bak-20261022-115237')
print('备份:', r.stdout.decode().strip())

raw=open('_js/cart-sync.js','rb').read()
print('原始: size=%d BOM=%s CRLF=%d' % (len(raw), raw[:3]==b'\xef\xbb\xbf', raw.count(b'\r\n')))

lines=raw.split(b'\n')
hit=0
for i,l in enumerate(lines):
    if b'btn.innerHTML' in l and b'<svg' in l:
        first=l.index(b'"'); last=l.rindex(b'"')
        lines[i]=l[:first]+b"'"+l[first+1:last]+b"'"+l[last+1:]
        hit+=1
        print('  修复行 %d:' % (i+1))
        print('    - ', l.decode('utf-8','replace')[:110])
        print('    + ', lines[i].decode('utf-8','replace')[:110])
assert hit==1, ('命中行数',hit)
nb=b'\n'.join(lines)

open('_fix/cart-sync.js','wb').write(nb)
r=subprocess.run(['node','--check','_fix/cart-sync.js'],capture_output=True,text=True)
print('node --check:', 'OK' if r.returncode==0 else r.stderr[:300])
assert r.returncode==0

up=ssh('cat > /www/wwwroot/lenscabin.com/js/cart-sync.js', inp=nb)
print('上传 rc=', up.returncode, up.stderr.decode()[:150] if up.stderr else '')
v=ssh('cd /www/wwwroot/lenscabin.com/js && sha256sum cart-sync.js && ls -la cart-sync.js')
print('远端:', v.stdout.decode().strip())
print('本地:', subprocess.run(['certutil','-hashfile','_fix/cart-sync.js','SHA256'],capture_output=True,text=True).stdout.splitlines()[1] if os.name=='nt' else '')
