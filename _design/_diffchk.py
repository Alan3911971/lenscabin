import os, difflib, re
D='_design'; O='_pc_post'
print('%-18s %-9s %-9s %s'%('PAGE','行数变化','仅颜色','结论'))
print('-'*66)
for fn in sorted(os.listdir(D)):
    if not fn.endswith('.html'): continue
    a=open(os.path.join(O,fn),'rb').read(); b=open(os.path.join(D,fn),'rb').read()
    al=a.decode('utf-8','replace').splitlines(); bl=b.decode('utf-8','replace').splitlines()
    if len(al)==0: continue
    dl=[l for l in difflib.unified_diff(al,bl,lineterm='',n=0) if l[:1] in '+-' and l[:3] not in ('---','+++')]
    # 判断每条差异是否仅为色值变化
    only=True
    for i in range(0,len(dl),2):
        pair=dl[i:i+2]
        if len(pair)!=2: only=False; break
        neg,pos=pair[0][1:],pair[1][1:]
        # 把色值挖掉后应完全一致
        if re.sub(r'#[0-9a-fA-F]{6}','',neg)!=re.sub(r'#[0-9a-fA-F]{6}','',pos):
            only=False; break
    chg = '%d→%d'%(len(al),len(bl)) if len(al)!=len(bl) else '    相同'
    n=len(dl)//2
    print('%-18s %-9s %-9s %s'%(fn[:-5], chg, '%d 处'%n if n else '无变化',
          'OK' if (only and len(al)==len(bl)) else ('需复核' if n else '')))
