import re, subprocess, os

def load(n): return open('_pc_audit/%s.html'%n,'r',encoding='utf-8',errors='replace').read()
def save(n,t): open('_fix/%s.html'%n,'w',encoding='utf-8',newline='').write(t)
def js_bad(t):
    blocks=re.findall(r'<script(?![^>]*\ssrc=)[^>]*>(.*?)</script>', t, flags=re.S)
    bad=[]
    for i,b in enumerate(blocks):
        tp='_pc_audit/_v.js'; open(tp,'w',encoding='utf-8').write(b)
        p=subprocess.run(['node','--check',tp],capture_output=True,text=True); os.remove(tp)
        if p.returncode!=0: bad.append(i)
    return bad, len(blocks)

print('%-14s %-10s %s' % ('PAGE','ANCHOR','RESULT'))
print('-'*72)

OLD_SRCDOC = '">\n</head><body><div style="padding-top:72px">'
NEW_SRCDOC = '"></head><body><div style="padding-top:72px">'
for n in ['brand-story','new-launch']:
    t=load(n); cnt=t.count(OLD_SRCDOC)
    assert cnt==1, (n,cnt)
    t=t.replace(OLD_SRCDOC,NEW_SRCDOC); save(n,t)
    bad,nb=js_bad(t)
    print('%-14s %-10s %d 处替换 -> script块=%d 语法错误=%s' % (n,'srcdoc',cnt,nb,bad if bad else '无'))

OLD_ADDR = '(a.is_default ? " default\\" : "\\")'
NEW_ADDR = '(a.is_default ? " default\\"" : "\\"")'
n='addresses'
t=load(n); cnt=t.count(OLD_ADDR)
assert cnt==1, (n,cnt)
t=t.replace(OLD_ADDR,NEW_ADDR); save(n,t)
bad,nb=js_bad(t)
print('%-14s %-10s %d 处替换 -> script块=%d 语法错误=%s' % (n,'引号',cnt,nb,bad if bad else '无'))
print()
print('修复文件已生成到 _fix/ :', sorted(os.listdir('_fix')))
