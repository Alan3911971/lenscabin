import os, difflib, re
D='_design'; O='_base'
bad=0
print('%-18s %-10s %s'%('PAGE','行数','差异性质'))
print('-'*72)
for fn in sorted(os.listdir(D)):
    if not fn.endswith('.html'): continue
    a=open(os.path.join(O,fn),'rb').read(); b=open(os.path.join(D,fn),'rb').read()
    if a==b: continue
    al=a.decode('utf-8','replace').splitlines(); bl=b.decode('utf-8','replace').splitlines()
    dl=[l for l in difflib.unified_diff(al,bl,lineterm='',n=0) if l[:1] in '+-' and l[:3] not in ('---','+++')]
    only=True
    for i in range(0,len(dl),2):
        if i+1>=len(dl): only=False; break
        neg,pos=dl[i][1:],dl[i+1][1:]
        if re.sub(r'#[0-9a-fA-F]{6}','',neg)!=re.sub(r'#[0-9a-fA-F]{6}','',pos):
            only=False; print('    ✗ %s'%(neg.strip()[:100])); print('      %s'%(pos.strip()[:100]))
    n=len(dl)//2
    linemark = '%d→%d'%(len(al),len(bl)) if len(al)!=len(bl) else '%d 相同'%len(al)
    print('%-18s %-10s %d 处，%s'%(fn[:-5], linemark, n, '仅颜色 ✓' if only and len(al)==len(bl) else '★★ 有非颜色改动'))
    if not (only and len(al)==len(bl)): bad+=1
print('-'*72)
print('结论：', '全部为纯颜色替换' if bad==0 else ('%d 个页面含非颜色改动'%bad))
