import subprocess, re, os, hashlib
SSH=r'C:/Windows/System32/OpenSSH/ssh.exe'
BASE=['-i','C:/Users/Administrator/.ssh/lenscabin_5366_key','-o','HostKeyAlgorithms=+ssh-rsa',
      '-o','PubkeyAcceptedAlgorithms=+ssh-rsa','-o','KexAlgorithms=+diffie-hellman-group1-sha1',
      '-o','StrictHostKeyChecking=no','-p','5366']
def ssh(cmd, inp=None):
    return subprocess.run([SSH]+BASE+['root@121.229.160.2',cmd], input=inp, capture_output=True)

TS='20261022-115237'
TARGETS={'login':231,'discover':147}
for n,ln in TARGETS.items():
    raw=open('_pc_audit/%s.html'%n,'rb').read()
    eol=b'\r\n' if b'\r\n' in raw else b'\n'
    lines=raw.split(eol)
    tgt=lines[ln-1]
    print('--- %s ---' % n)
    print('  L%d 原内容: %r' % (ln, tgt.decode('utf-8','replace')))
    assert tgt.strip()==b'updateCartBadge();', (n, tgt)
    newlines=lines[:ln-1]+lines[ln:]
    nb=eol.join(newlines)
    open('_fix/%s.html'%n,'wb').write(nb)

    # node --check 内联脚本
    t=nb.decode('utf-8','replace')
    blocks=re.findall(r'<script(?![^>]*\ssrc=)[^>]*>(.*?)</script>', t, flags=re.S)
    bad=[]
    for b in blocks:
        open('_pc_audit/_v.js','w',encoding='utf-8').write(b)
        r=subprocess.run(['node','--check','_pc_audit/_v.js'],capture_output=True,text=True)
        if r.returncode!=0: bad.append(r.stderr[:120])
    print('  JS检测: %s' % ('OK' if not bad else bad[0]))
    assert not bad

    ssh('cp /www/wwwroot/lenscabin.com/%s.html /www/wwwroot/lenscabin.com/%s.html.bak-%s' % (n,n,TS))
    up=ssh('cat > /www/wwwroot/lenscabin.com/%s.html' % n, inp=nb)
    loc=hashlib.sha256(nb).hexdigest()
    rem=ssh('sha256sum /www/wwwroot/lenscabin.com/%s.html'%n).split()[0]
    print('  %d -> %d bytes  上传rc=%d  sha256 %s' % (len(raw),len(nb),up.returncode,'MATCH' if loc==rem else 'MISMATCH!!'))
