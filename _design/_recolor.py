import os, re, sys, json
D='_design'
# 只收敛「品牌杂色」，语义/功能色一律不动
MAP = [
    # 品牌强调色 → 统一酒红 accent #b3322a
    ('#c0392b', '#b3322a'),
    ('#a93226', '#9a2b23'),      # 渐变暗端
    ('#e94560', '#b3322a'),      # 玫红 → 品牌红
    # 金色系 → 统一香槟金 #c8a95a / 暗金 #8a7540
    ('#e8c87a', '#c8a95a'),
    ('#d4af37', '#c8a95a'),
    ('#b8860b', '#8a7540'),
    ('#f5a623', '#c8a95a'),
]
DRY = '--apply' not in sys.argv
total={}
print('%-18s %s' % ('PAGE','替换明细')); print('-'*70)
for fn in sorted(os.listdir(D)):
    if not fn.endswith('.html'): continue
    p=os.path.join(D,fn)
    raw=open(p,'rb').read()
    nb=raw; hits=[]
    for old,new in MAP:
        pat=re.compile(re.escape(old.encode()), re.IGNORECASE)
        n=len(pat.findall(nb))
        if n:
            nb=pat.sub(new.encode(), nb)
            hits.append('%s→%s x%d'%(old,new,n))
    if hits:
        if not DRY: open(p,'wb').write(nb)
        total[fn[:-5]]=sum(int(h.split('x')[1]) for h in hits)
        print('%-18s %s' % (fn[:-5], '  '.join(hits)))
print('-'*70)
print('%s 共替换 %d 处，涉及 %d 个页面' % ('[DRY-RUN 未写入]' if DRY else '[已写入]', sum(total.values()), len(total)))
