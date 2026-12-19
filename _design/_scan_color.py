import os, re, collections
D='_design'
per = collections.OrderedDict()
allc = collections.Counter()
for fn in sorted(os.listdir(D)):
    if not fn.endswith('.html'): continue
    t=open(os.path.join(D,fn),'r',encoding='utf-8',errors='replace').read()
    cs=collections.Counter(c.lower() for c in re.findall(r'#[0-9a-fA-F]{3,8}\b', t))
    per[fn[:-5]]=cs
    allc.update(cs)
print('=== 全站色值出现次数 TOP（按页面数排序）===')
pagecount=collections.Counter()
for p,cs in per.items():
    for c in cs: pagecount[c]+=1
rows=sorted(pagecount.items(), key=lambda x:(-x[1], -allc[x[0]]))
print('%-10s %-6s %-8s %s'%('色值','页数','总次数','出现的页面'))
print('-'*100)
for c,n in rows[:34]:
    pages=[p for p,cs in per.items() if c in cs]
    tag = ''
    print('%-10s %-6d %-8d %s%s'%(c,n,allc[c],','.join(pages)[:70],tag))
