import os, difflib, re
D='_design'; O='_base'
def stripc(s): return re.sub(r'#[0-9a-fA-F]{3,8}','@C@',s)
bad=0
print('%-18s %-9s %-8s %s'%('PAGE','行数','变更行','差异性质')); print('-'*68)
for fn in sorted(os.listdir(D)):
    if not fn.endswith('.html'): continue
    a=open(os.path.join(O,fn),'rb').read(); b=open(os.path.join(D,fn),'rb').read()
    if a==b: continue
    al=a.decode('utf-8','replace').splitlines(); bl=b.decode('utf-8','replace').splitlines()
    dl=[l for l in difflib.unified_diff(al,bl,lineterm='',n=0) if l[:1] in '+-' and l[:3] not in ('---','+++')]
    negs=[l[1:] for l in dl if l.startswith('-')]
    poss=[l[1:] for l in dl if l.startswith('+')]
    same_len = (len(al)==len(bl))
    ok = (len(negs)==len(poss) and same_len)
    if len(negs)==len(poss):
        for n,p in zip(negs,poss):
            if stripc(n)!=stripc(p):
                ok=False
                print('    ✗ -%s'%n.strip()[:95]); print('      +%s'%p.strip()[:95])
    else:
        ok=False; print('    行数不匹配 -%d/+%d'%(len(negs),len(poss)))
    mark='%d→%d'%(len(al),len(bl)) if not same_len else '%d 相同'%len(al)
    print('%-18s %-9s %-8d %s'%(fn[:-5], mark, len(negs), '仅色值 ✓' if ok else '★★ 含非色值改动'))
    if not ok: bad+=1
print('-'*68)
print('结论：','全部改动均为纯色值替换 ✓' if bad==0 else '%d 页含非色值改动'%bad)
