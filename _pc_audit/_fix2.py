import re, subprocess, os, hashlib

def read(n): return open('_pc_audit/%s.html'%n,'rb').read()
def write(n,b): open('_fix/%s.html'%n,'wb').write(b)

def js_ok(txt):
    t=txt.decode('utf-8',errors='replace')
    blocks=re.findall(r'<script(?![^>]*\ssrc=)[^>]*>(.*?)</script>', t, flags=re.S)
    bad=[]
    for i,b in enumerate(blocks):
        tp='_pc_audit/_v.js'; open(tp,'w',encoding='utf-8').write(b)
        p=subprocess.run(['node','--check',tp],capture_output=True,text=True); os.remove(tp)
        if p.returncode!=0: bad.append(i)
    return bad,len(blocks)

print('%-14s %-8s %s' % ('PAGE','ANCHOR','RESULT')); print('-'*74)

# srcdoc 换行：二进制处理，保留原 CRLF
for n in ['brand-story','new-launch']:
    raw=read(n)
    for eol in (b'\r\n', b'\n'):
        OLD = b'">'+eol+b'</head><body><div style="padding-top:72px">'
        NEW = b'"></head><body><div style="padding-top:72px">'
        if raw.count(OLD)==1:
            nb=raw.replace(OLD,NEW); write(n,nb)
            bad,bc=js_ok(nb)
            print('%-14s %-8s x1 (%s) %d->%d bytes, 剩余CRLF=%d, JS错误=%s'
                  % (n,'srcdoc','CRLF' if eol==b'\r\n' else 'LF', len(raw),len(nb),
                     nb.count(b'\r\n'), bad if bad else '无'))
            break

n='addresses'
raw=read(n)
OLD=b'(a.is_default ? " default\\" : "\\")'
NEW=b'(a.is_default ? " default\\"" : "\\"")'
assert raw.count(OLD)==1, (n,raw.count(OLD))
nb=raw.replace(OLD,NEW); write(n,nb)
bad,bc=js_ok(nb)
print('%-14s %-8s x1 %d->%d bytes, JS错误=%s' % (n,'引号',len(raw),len(nb), bad if bad else '无'))
